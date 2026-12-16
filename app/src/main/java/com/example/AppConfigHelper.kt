package com.example

import com.example.util.KuolaConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.Serializable
import java.util.concurrent.TimeUnit

data class AppConfig(
    val ok: Boolean = false,
    val maintenanceMode: Boolean = false,
    val maintenanceTitle: String = "Pemeliharaan Server",
    val maintenanceMessage: String = "Server KUOLA TV sedang dalam pemeliharaan. Silakan coba beberapa saat lagi.",
    val maintenanceEta: String = "",
    val updateMode: String = "false",
    val effectiveUpdateMode: String = "false",
    val latestVersionCode: Int = BuildConfig.VERSION_CODE,
    val latestVersionName: String = BuildConfig.VERSION_NAME,
    val updateTitle: String = "Pembaruan KUOLA TV Tersedia",
    val updateMessage: String = "Versi terbaru KUOLA TV telah tersedia untuk meningkatkan performa STB.",
    val updateApkUrl: String = ""
) : Serializable {

    fun hasOptionalUpdate(): Boolean =
        effectiveUpdateMode.equals("true", ignoreCase = true) && updateApkUrl.isNotBlank()

    fun hasForcedUpdate(): Boolean =
        effectiveUpdateMode.equals("force", ignoreCase = true)
}

object AppConfigHelper {

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchAppConfig(): AppConfig? = withContext(Dispatchers.IO) {
        val url = "${KuolaConfig.API_BASE_URL}?action=app_config&version_code=${BuildConfig.VERSION_CODE}"
        try {
            val request = Request.Builder()
                .url(url)
                .header(KuolaConfig.HEADER_APP_KEY, KuolaConfig.HEADER_APP_VALUE)
                .header("User-Agent", "Android" + KuolaConfig.USER_AGENT_SUFFIX)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                parseConfigJson(body)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun parseConfigJson(rawJson: String): AppConfig? {
        return try {
            val root = JSONObject(rawJson)
            val ok = root.optBoolean("ok", false)
            val cfg = root.optJSONObject("config") ?: return null
            val updateMode = cfg.optString("update_mode", "false").lowercase()
            val effectiveMode = cfg.optString("effective_update_mode", updateMode).lowercase()

            AppConfig(
                ok = ok,
                maintenanceMode = cfg.optBoolean("maintenance_mode", false),
                maintenanceTitle = cfg.optString("maintenance_title", "Pemeliharaan Server")
                    .ifBlank { "Pemeliharaan Server" },
                maintenanceMessage = cfg.optString(
                    "maintenance_message",
                    "Server KUOLA TV sedang dalam pemeliharaan. Silakan coba lagi nanti."
                ).ifBlank { "Server KUOLA TV sedang dalam pemeliharaan. Silakan coba lagi nanti." },
                maintenanceEta = cfg.optString("maintenance_eta", ""),
                updateMode = updateMode,
                effectiveUpdateMode = effectiveMode,
                latestVersionCode = cfg.optInt("latest_version_code", BuildConfig.VERSION_CODE),
                latestVersionName = cfg.optString("latest_version_name", BuildConfig.VERSION_NAME),
                updateTitle = cfg.optString("update_title", "Pembaruan KUOLA TV Tersedia")
                    .ifBlank { "Pembaruan KUOLA TV Tersedia" },
                updateMessage = cfg.optString(
                    "update_message",
                    "Silakan perbarui aplikasi untuk fitur dan stabilitas terbaru."
                ).ifBlank { "Silakan perbarui aplikasi untuk fitur dan stabilitas terbaru." },
                updateApkUrl = cfg.optString("update_apk_url", "")
            )
        } catch (_: Exception) {
            null
        }
    }
}
