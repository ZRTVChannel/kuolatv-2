package com.example

import android.content.Context
import android.os.Build
import android.webkit.CookieManager
import android.webkit.CookieSyncManager
import androidx.multidex.MultiDex
import androidx.multidex.MultiDexApplication

class KuolaApplication : MultiDexApplication() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        MultiDex.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            try {
                @Suppress("DEPRECATION")
                CookieSyncManager.createInstance(this)
            } catch (_: Exception) {
            }
        }
        try {
            CookieManager.getInstance().setAcceptCookie(true)
        } catch (_: Exception) {
        }
    }
}
