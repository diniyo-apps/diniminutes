package com.diniyo.diniminutes

import android.app.Application

class DiniApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Catalog.init(this)
    }
}
