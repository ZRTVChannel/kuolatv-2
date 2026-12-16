package com.example.util

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object KuolaConfig {
    const val MANAGER_URL = "https://streamdreamtv.serv00.net/mans/index.php"
    const val API_BASE_URL = "https://meow.kuolatvapi.workers.dev/"
    const val USER_AGENT_SUFFIX = " KuolaTV-App/1.0"
    const val HEADER_APP_KEY = "X-Kuola-App"
    const val HEADER_APP_VALUE = "KUOLA-SECRET-2026"
    const val OTT_NAVIGATOR_PACKAGE = "studio.scillarium.ottnavigator"

    private const val PREFS_NAME = "kuola_tv_prefs"
    private const val KEY_FLAG_SECURE = "flag_secure_enabled"
    private const val KEY_PLAYER_MODE = "player_mode" // channel | exoplayer | ott
    private const val KEY_OVERSCAN_EXTRA = "overscan_extra_padding"
    private const val KEY_DEFAULT_ASPECT = "default_aspect_ratio" // fit | fill | 16_9 | zoom
    private const val KEY_HW_DECODER = "hw_decoder_enabled"
    private const val KEY_AUTO_LAUNCH_TV = "auto_launch_tv_channel"

    const val PLAYER_MODE_CHANNEL = "channel"
    const val PLAYER_MODE_EXOPLAYER = "exoplayer"
    const val PLAYER_MODE_OTT = "ott"

    const val ASPECT_FIT = "fit"
    const val ASPECT_FILL = "fill"
    const val ASPECT_16_9 = "16_9"
    const val ASPECT_ZOOM = "zoom"

    const val EXTRA_CHANNEL_JSON = "extra_channel_json"
    const val EXTRA_CHANNEL_DATA = "extra_channel_data"

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isFlagSecureEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FLAG_SECURE, false)

    fun setFlagSecureEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FLAG_SECURE, enabled).apply()
    }

    fun getPlayerMode(context: Context): String =
        prefs(context).getString(KEY_PLAYER_MODE, PLAYER_MODE_CHANNEL) ?: PLAYER_MODE_CHANNEL

    fun setPlayerMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_PLAYER_MODE, mode).apply()
    }

    fun getPlayerModeLabel(mode: String): String = when (mode) {
        PLAYER_MODE_EXOPLAYER -> "ExoPlayer (Media3 + DRM)"
        PLAYER_MODE_OTT -> "OTT Navigator"
        else -> "Ikuti Saluran"
    }

    fun isOverscanExtraEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_OVERSCAN_EXTRA, false)

    fun setOverscanExtraEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_OVERSCAN_EXTRA, enabled).apply()
    }

    fun getDefaultAspectRatio(context: Context): String =
        prefs(context).getString(KEY_DEFAULT_ASPECT, ASPECT_FIT) ?: ASPECT_FIT

    fun setDefaultAspectRatio(context: Context, aspect: String) {
        prefs(context).edit().putString(KEY_DEFAULT_ASPECT, aspect).apply()
    }

    fun getAspectRatioLabel(aspect: String): String = when (aspect) {
        ASPECT_FILL -> "Fill / Stretch"
        ASPECT_16_9 -> "16:9"
        ASPECT_ZOOM -> "Zoom"
        else -> "Fit Screen"
    }

    fun isHardwareDecoderEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HW_DECODER, true)

    fun setHardwareDecoderEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HW_DECODER, enabled).apply()
    }

    fun isAutoLaunchTvEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_LAUNCH_TV, false)

    fun setAutoLaunchTvEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_LAUNCH_TV, enabled).apply()
    }

    fun getCustomHeaders(): Map<String, String> =
        mapOf(HEADER_APP_KEY to HEADER_APP_VALUE)

    suspend fun checkBackendHealth(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(API_BASE_URL)
                .header(HEADER_APP_KEY, HEADER_APP_VALUE)
                .header("User-Agent", "Android" + USER_AGENT_SUFFIX)
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                if (code in 200..399) {
                    true to "Online (HTTP $code)"
                } else {
                    false to "HTTP $code"
                }
            }
        } catch (e: Exception) {
            false to "Offline (${e.javaClass.simpleName})"
        }
    }
}
