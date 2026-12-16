package com.example

import android.os.Build
import android.util.Base64
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import com.example.model.ChannelData
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

@OptIn(UnstableApi::class)
object DrmHelper {

    fun getDrmUuid(drmType: String): UUID? {
        return when (drmType.lowercase().trim()) {
            "widevine" -> C.WIDEVINE_UUID
            "clearkey" -> C.CLEARKEY_UUID
            "playready" -> C.PLAYREADY_UUID
            else -> null
        }
    }

    fun getMimeType(streamType: String): String? {
        return when (streamType.lowercase().trim()) {
            "hls" -> MimeTypes.APPLICATION_M3U8
            "dash" -> MimeTypes.APPLICATION_MPD
            "smooth", "smoothstreaming", "ism" -> MimeTypes.APPLICATION_SS
            "mp4" -> MimeTypes.VIDEO_MP4
            else -> null
        }
    }

    fun buildHttpDataSourceFactory(headers: Map<String, String>): DefaultHttpDataSource.Factory {
        val userAgent = headers["User-Agent"]
            ?: headers["user-agent"]
            ?: "Mozilla/5.0 (Linux; Android TV) KuolaTV-App/1.0"

        val cleanHeaders = headers.filterKeys {
            !it.equals("User-Agent", ignoreCase = true)
        }

        return DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
            .apply {
                if (cleanHeaders.isNotEmpty()) {
                    setDefaultRequestProperties(cleanHeaders)
                }
            }
    }

    fun isInlineClearKey(channel: ChannelData): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        if (channel.drmType.lowercase() != "clearkey") return false
        val license = channel.drmLicenseUrl.trim()
        if (license.isEmpty()) return false
        return !license.startsWith("http://", ignoreCase = true) &&
            !license.startsWith("https://", ignoreCase = true)
    }

    fun buildInlineClearKeySessionManagerProvider(licenseSpec: String): DrmSessionManagerProvider? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val jwkBytes = parseClearKeyToJwk(licenseSpec) ?: return null
        return DrmSessionManagerProvider {
            DefaultDrmSessionManager.Builder()
                .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                .setMultiSession(false)
                .build(LocalMediaDrmCallback(jwkBytes))
        }
    }

    fun buildMediaItem(channel: ChannelData): MediaItem {
        val builder = MediaItem.Builder()
            .setUri(channel.streamUrl)

        getMimeType(channel.streamType)?.let { mimeType ->
            builder.setMimeType(mimeType)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
            val drmUuid = getDrmUuid(channel.drmType)
            if (drmUuid != null && !isInlineClearKey(channel)) {
                val drmBuilder = MediaItem.DrmConfiguration.Builder(drmUuid)
                    .setMultiSession(true)

                if (channel.drmLicenseUrl.isNotBlank()) {
                    drmBuilder.setLicenseUri(channel.drmLicenseUrl)
                }
                if (channel.headers.isNotEmpty()) {
                    drmBuilder.setLicenseRequestHeaders(channel.headers)
                }
                builder.setDrmConfiguration(drmBuilder.build())
            }
        }

        return builder.build()
    }

    private fun parseClearKeyToJwk(raw: String): ByteArray? {
        val trimmed = raw.trim()
        return try {
            if (trimmed.startsWith("{")) {
                trimmed.toByteArray(Charsets.UTF_8)
            } else {
                // Format umum IPTV: "kidHex:keyHex" atau "kid1:key1,kid2:key2"
                val keysArray = JSONArray()
                val pairs = trimmed.split(",", ";")
                for (pair in pairs) {
                    val parts = pair.trim().split(":")
                    if (parts.size == 2) {
                        val kidBytes = hexToBytes(parts[0].trim())
                        val keyBytes = hexToBytes(parts[1].trim())
                        if (kidBytes != null && keyBytes != null) {
                            val keyObj = JSONObject().apply {
                                put("kty", "oct")
                                put("kid", base64UrlNoPad(kidBytes))
                                put("k", base64UrlNoPad(keyBytes))
                            }
                            keysArray.put(keyObj)
                        }
                    }
                }
                if (keysArray.length() == 0) return null
                JSONObject().apply {
                    put("keys", keysArray)
                    put("type", "temporary")
                }.toString().toByteArray(Charsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.replace("-", "")
        if (clean.length % 2 != 0 || clean.isEmpty()) return null
        return try {
            ByteArray(clean.length / 2) { idx ->
                clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun base64UrlNoPad(bytes: ByteArray): String {
        return Base64.encodeToString(
            bytes,
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        )
    }
}
