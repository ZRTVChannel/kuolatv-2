package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import com.example.model.ChannelData
import com.example.util.KuolaConfig

object OttNavigatorHelper {

    fun isOttInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(KuolaConfig.OTT_NAVIGATOR_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun launchOttApp(context: Context): Boolean {
        val pm = context.packageManager
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            pm.getLeanbackLaunchIntentForPackage(KuolaConfig.OTT_NAVIGATOR_PACKAGE)
                ?: pm.getLaunchIntentForPackage(KuolaConfig.OTT_NAVIGATOR_PACKAGE)
        } else {
            pm.getLaunchIntentForPackage(KuolaConfig.OTT_NAVIGATOR_PACKAGE)
        } ?: return false

        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun playInOttNavigator(context: Context, channel: ChannelData): Boolean {
        if (!isOttInstalled(context) || channel.streamUrl.isBlank()) {
            return false
        }

        val mimeType = when (channel.streamType.lowercase()) {
            "hls" -> "application/x-mpegURL"
            "dash" -> "application/dash+xml"
            "smooth" -> "application/vnd.ms-sstr+xml"
            "mp4" -> "video/mp4"
            else -> "video/*"
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setPackage(KuolaConfig.OTT_NAVIGATOR_PACKAGE)
            setDataAndType(Uri.parse(channel.streamUrl), mimeType)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("title", channel.name)

            if (channel.headers.isNotEmpty()) {
                val flatHeaders = ArrayList<String>()
                val headersBundle = Bundle()
                for ((key, value) in channel.headers) {
                    flatHeaders.add(key)
                    flatHeaders.add(value)
                    headersBundle.putString(key, value)
                }
                putExtra("headers", flatHeaders.toTypedArray())
                putExtra("android.media.intent.extra.HTTP_HEADERS", headersBundle)

                channel.headers["User-Agent"]?.let { putExtra("user_agent", it) }
                channel.headers["Referer"]?.let { putExtra("referer", it) }
            }

            if (channel.drmType != "none" && channel.drmLicenseUrl.isNotBlank()) {
                putExtra("drm_scheme", channel.drmType)
                putExtra("drm_license_url", channel.drmLicenseUrl)
            }
        }

        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
