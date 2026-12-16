package com.example.model

import android.graphics.drawable.Drawable
import android.os.Parcelable
import org.json.JSONObject
import java.io.Serializable

data class ChannelData(
    val id: Int = 0,
    val number: Int = 0,
    val name: String = "Saluran TV",
    val category: String = "Live TV",
    val logo: String = "",
    val streamUrl: String = "",
    val streamType: String = "hls",
    val drmType: String = "none",
    val drmLicenseUrl: String = "",
    val headers: Map<String, String> = emptyMap(),
    val isVip: Boolean = false,
    val preferredPlayer: String = "exoplayer"
) : Serializable {

    companion object {
        fun fromJson(jsonString: String): ChannelData? {
            return try {
                val obj = JSONObject(jsonString)
                val headersMap = mutableMapOf<String, String>()
                val headersObj = obj.optJSONObject("headers")
                if (headersObj != null) {
                    val keys = headersObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = headersObj.optString(key, "")
                        if (key.isNotBlank() && value.isNotBlank()) {
                            headersMap[key] = value
                        }
                    }
                }
                ChannelData(
                    id = obj.optInt("id", 0),
                    number = obj.optInt("number", 0),
                    name = obj.optString("name", "Saluran TV").ifBlank { "Saluran TV" },
                    category = obj.optString("category", "Live TV").ifBlank { "Live TV" },
                    logo = obj.optString("logo", ""),
                    streamUrl = obj.optString("stream_url", ""),
                    streamType = obj.optString("stream_type", "hls").lowercase(),
                    drmType = obj.optString("drm_type", "none").lowercase(),
                    drmLicenseUrl = obj.optString("drm_license_url", ""),
                    headers = headersMap,
                    isVip = obj.optBoolean("is_vip", false),
                    preferredPlayer = obj.optString("preferred_player", "exoplayer").lowercase()
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val icon: Drawable,
    val isTvApp: Boolean
)
