package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaDrm
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.media3.common.C
import java.net.Inet4Address
import java.net.NetworkInterface

object DeviceInfoHelper {

    data class NetworkSummary(
        val type: NetworkType,
        val label: String
    )

    enum class NetworkType {
        ETHERNET,
        WIFI,
        CELLULAR,
        OFFLINE
    }

    fun getNetworkSummary(context: Context): NetworkSummary {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkSummary(NetworkType.OFFLINE, "Tidak Ada Jaringan")
        val ip = getLocalIpAddress()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val activeNetwork = cm.activeNetwork
            val caps = if (activeNetwork != null) cm.getNetworkCapabilities(activeNetwork) else null
            if (caps == null) {
                return NetworkSummary(NetworkType.OFFLINE, "Tidak Ada Jaringan")
            }
            return when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> {
                    val suffix = if (ip != null) " • $ip" else ""
                    NetworkSummary(NetworkType.ETHERNET, "Ethernet LAN$suffix")
                }
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                    val ssid = getWifiSsid(context)
                    val detail = listOfNotNull(ssid, ip).joinToString(" • ")
                    val text = if (detail.isNotBlank()) "Wi-Fi ($detail)" else "Wi-Fi Terhubung"
                    NetworkSummary(NetworkType.WIFI, text)
                }
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                    val suffix = if (ip != null) " • $ip" else ""
                    NetworkSummary(NetworkType.CELLULAR, "Seluler$suffix")
                }
                else -> NetworkSummary(NetworkType.OFFLINE, "Tidak Ada Jaringan")
            }
        } else {
            @Suppress("DEPRECATION")
            val info = cm.activeNetworkInfo
            @Suppress("DEPRECATION")
            if (info == null || !info.isConnected) {
                return NetworkSummary(NetworkType.OFFLINE, "Tidak Ada Jaringan")
            }
            @Suppress("DEPRECATION")
            return when (info.type) {
                ConnectivityManager.TYPE_ETHERNET -> {
                    val suffix = if (ip != null) " • $ip" else ""
                    NetworkSummary(NetworkType.ETHERNET, "Ethernet LAN$suffix")
                }
                ConnectivityManager.TYPE_WIFI -> {
                    val ssid = getWifiSsid(context)
                    val detail = listOfNotNull(ssid, ip).joinToString(" • ")
                    val text = if (detail.isNotBlank()) "Wi-Fi ($detail)" else "Wi-Fi Terhubung"
                    NetworkSummary(NetworkType.WIFI, text)
                }
                ConnectivityManager.TYPE_MOBILE -> {
                    val suffix = if (ip != null) " • $ip" else ""
                    NetworkSummary(NetworkType.CELLULAR, "Seluler$suffix")
                }
                else -> NetworkSummary(NetworkType.OFFLINE, "Tidak Ada Jaringan")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getWifiSsid(context: Context): String? {
        return try {
            val wifiManager =
                context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val info = wifiManager?.connectionInfo
            val raw = info?.ssid?.replace("\"", "")?.trim()
            if (raw.isNullOrBlank() || raw.equals("<unknown ssid>", ignoreCase = true)) {
                null
            } else {
                raw
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getLocalIpAddress(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val hostAddress = addr.hostAddress
                        if (!hostAddress.isNullOrBlank()) return hostAddress
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun getWidevineSecurityLevel(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR2) {
            return "Tidak Tersedia"
        }
        var mediaDrm: MediaDrm? = null
        return try {
            if (!MediaDrm.isCryptoSchemeSupported(C.WIDEVINE_UUID)) {
                return "Tidak Tersedia"
            }
            mediaDrm = MediaDrm(C.WIDEVINE_UUID)
            val level = mediaDrm.getPropertyString("securityLevel")
            when (level.uppercase()) {
                "L1" -> "Widevine L1 (Full HD / 4K)"
                "L2" -> "Widevine L2"
                "L3" -> "Widevine L3 (SD / HD)"
                else -> if (level.isNotBlank()) "Widevine $level" else "Tersedia"
            }
        } catch (_: Throwable) {
            "Tidak Tersedia"
        } finally {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    mediaDrm?.close()
                } else {
                    @Suppress("DEPRECATION")
                    mediaDrm?.release()
                }
            } catch (_: Throwable) {
            }
        }
    }

    @Suppress("DEPRECATION")
    fun getScreenResolutionInfo(context: Context): String {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            val densityDpi = context.resources.displayMetrics.densityDpi
            return "${bounds.width()} x ${bounds.height()} px • $densityDpi dpi"
        } else {
            wm.defaultDisplay?.getRealMetrics(metrics)
            return "${metrics.widthPixels} x ${metrics.heightPixels} px • ${metrics.densityDpi} dpi"
        }
    }

    fun getStbModel(): String {
        val manufacturer = Build.MANUFACTURER.trim()
        val model = Build.MODEL.trim()
        return if (model.startsWith(manufacturer, ignoreCase = true)) {
            model
        } else {
            "$manufacturer $model"
        }
    }

    fun getAndroidVersion(): String {
        return "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    }

    fun isDefaultHomeLauncher(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolveInfo = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolveInfo?.activityInfo?.packageName == context.packageName
    }
}
