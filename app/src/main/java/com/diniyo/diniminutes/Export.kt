package com.diniyo.diniminutes

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Makes a PDF or Word file of the minutes and opens the phone's share sheet. */
object Export {
    private fun safeName(title: String): String {
        val n = title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().replace(' ', '_')
        return n.ifEmpty { "minutes" }.take(40)
    }

    private fun isHeading(line: String): Boolean {
        val t = line.trim()
        if (t.length < 3 || t.length > 70) return false
        val letters = t.filter { it.isLetter() }
        return letters.isNotEmpty() && letters == letters.uppercase() && !t.startsWith("-")
    }

    private fun metaLine(m: Meeting): String =
        fmtDate(m.createdAt) + "  |  " + fmtTime(m.totalMs) + "  |  " + langName(m.language)

    private fun shareFile(ctx: Context, f: File, mime: String, title: String) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share minutes").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun outFile(ctx: Context, m: Meeting, ext: String): File {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, safeName(m.title) + "." + ext)
    }

    // ---------------- PDF

    fun sharePdf(ctx: Context, m: Meeting) {
        val f = outFile(ctx, m, "pdf")
        writePdf(m, f)
        shareFile(ctx, f, "application/pdf", m.title)
    }

    private fun writePdf(m: Meeting, out: File) {
        val pageW = 595
        val pageH = 842
        val margin = 48
        val width = pageW - 2 * margin
        val contentH = pageH - 2 * margin

        val sb = SpannableStringBuilder()
        fun add(text: String, bold: Boolean, scale: Float) {
            val start = sb.length
            sb.append(text).append('\n')
            if (bold) sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (scale != 1f) sb.setSpan(RelativeSizeSpan(scale), start, sb.length - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        add(m.title, true, 1.6f)
        add(metaLine(m), false, 0.85f)
        sb.append('\n')
        for (line in m.minutes.lines()) {
            if (isHeading(line)) {
                sb.append('\n')
                add(line.trim(), true, 1.1f)
            } else {
                add(line, false, 1f)
            }
        }

        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = 0xFF111111.toInt() }
        val layout = StaticLayout.Builder.obtain(sb, 0, sb.length, paint, width)
            .setLineSpacing(3f, 1f)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()

        val doc = PdfDocument()
        var offset = 0
        var pageNo = 1
        while (true) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            val limit = offset + contentH
            var bottom = layout.height
            if (limit < layout.height) {
                val line = layout.getLineForVertical(limit)
                bottom = if (layout.getLineBottom(line) > limit) layout.getLineTop(line) else layout.getLineBottom(line)
                if (bottom <= offset) bottom = limit
            }
            val c = page.canvas
            c.save()
            c.translate(margin.toFloat(), (margin - offset).toFloat())
            c.clipRect(0, offset, width, bottom)
            layout.draw(c)
            c.restore()
            doc.finishPage(page)
            if (bottom >= layout.height) break
            offset = bottom
            pageNo++
        }
        out.outputStream().use { doc.writeTo(it) }
        doc.close()
    }

    // ---------------- Word (.docx)

    fun shareWord(ctx: Context, m: Meeting) {
        val f = outFile(ctx, m, "docx")
        writeDocx(m, f)
        shareFile(ctx, f, "application/vnd.openxmlformats-officedocument.wordprocessingml.document", m.title)
    }

    private fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun para(text: String, bold: Boolean, sizeHalfPoints: Int): String {
        val rpr = "<w:rPr>" + (if (bold) "<w:b/>" else "") + "<w:sz w:val=\"$sizeHalfPoints\"/></w:rPr>"
        return "<w:p><w:r>$rpr<w:t xml:space=\"preserve\">${esc(text)}</w:t></w:r></w:p>"
    }

    private fun writeDocx(m: Meeting, out: File) {
        val body = StringBuilder()
        body.append(para(m.title, true, 36))
        body.append(para(metaLine(m), false, 20))
        body.append(para("", false, 22))
        for (line in m.minutes.lines()) {
            if (isHeading(line)) {
                body.append(para("", false, 22))
                body.append(para(line.trim(), true, 26))
            } else {
                body.append(para(line, false, 22))
            }
        }
        val document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" +
            body + "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
            "<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\"/></w:sectPr>" +
            "</w:body></w:document>"
        val types = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/word/document.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
            "</Types>"
        val rels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" " +
            "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" " +
            "Target=\"word/document.xml\"/></Relationships>"
        ZipOutputStream(out.outputStream()).use { z ->
            fun put(name: String, text: String) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
            put("[Content_Types].xml", types)
            put("_rels/.rels", rels)
            put("word/document.xml", document)
        }
    }
}
