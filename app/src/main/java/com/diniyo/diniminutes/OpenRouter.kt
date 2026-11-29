package com.diniyo.diniminutes

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class ApiResult(val text: String, val cost: Double)

object OpenRouter {
    class ApiException(message: String, val code: Int) : Exception(message)

    private const val BASE = "https://openrouter.ai/api/v1"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(240, TimeUnit.SECONDS)
        .build()

    /** Speech to text for one audio chunk (m4a). */
    suspend fun transcribe(
        key: String,
        model: String,
        file: File,
        language: String,
        prompt: String,
    ): ApiResult = withContext(Dispatchers.IO) {
        val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        val audio = JSONObject().put("data", b64).put("format", "m4a")
        val body = JSONObject()
            .put("model", model)
            .put("input_audio", audio)
        // "auto" = mixed languages: let the model detect the language itself.
        if (language != "auto") body.put("language", language)
        if (prompt.isNotBlank()) body.put("prompt", prompt)
        val json = post("$BASE/audio/transcriptions", key, body)
        ApiResult(json.optString("text"), costOf(json))
    }

    /** One chat completion (used for the minutes). */
    suspend fun chat(key: String, model: String, system: String, user: String): ApiResult =
        withContext(Dispatchers.IO) {
            val messages = JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user))
            val body = JSONObject()
                .put("model", model)
                .put("messages", messages)
                .put("temperature", 0.2)
            val json = post("$BASE/chat/completions", key, body)
            val choices = json.optJSONArray("choices")
            val text = choices?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
            if (text.isBlank()) throw ApiException("The model returned an empty answer.", 0)
            ApiResult(text, costOf(json))
        }

    private fun costOf(json: JSONObject): Double =
        json.optJSONObject("usage")?.optDouble("cost", 0.0)?.takeIf { !it.isNaN() } ?: 0.0

    private fun post(url: String, key: String, body: JSONObject): JSONObject {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $key")
            .header("X-Title", "DiniMinutes")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(errorMessage(resp.code, text), resp.code)
            return try {
                JSONObject(text)
            } catch (e: Exception) {
                throw ApiException("Unexpected reply from OpenRouter.", resp.code)
            }
        }
    }

    private fun errorMessage(code: Int, text: String): String {
        var detail = ""
        try {
            detail = JSONObject(text).optJSONObject("error")?.optString("message").orEmpty()
        } catch (e: Exception) {
            // not JSON, use the raw text below
        }
        if (detail.isBlank()) detail = text.take(200)
        return when (code) {
            401 -> "OpenRouter rejected the API key. Check it in Settings."
            402 -> "Not enough OpenRouter credit. Add credit and try again."
            404 -> "Model not found, or blocked by your OpenRouter privacy settings (free models need data sharing allowed). $detail"
            429 -> "Too many requests (free models have strict limits). Wait a minute and try again."
            else -> "OpenRouter error $code: $detail"
        }
    }
}
