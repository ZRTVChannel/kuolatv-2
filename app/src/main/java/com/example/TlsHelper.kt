package com.example

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import com.example.util.KuolaConfig
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.TlsVersion
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Helper TLS 1.2 fallback untuk Android 4.4 KitKat (API 19) - Android 5.0 (API 21)
 * agar koneksi HTTPS ke Cloudflare Workers & portal IPTV tetap aman dan berhasil.
 */
object TlsHelper {

    private val logoCache = object : LruCache<String, Bitmap>(24) {}

    val imageClient: OkHttpClient by lazy {
        createOkHttpClient(connectTimeoutSec = 6, readTimeoutSec = 8, callTimeoutSec = 10)
    }

    fun createOkHttpClient(
        connectTimeoutSec: Long = 6,
        readTimeoutSec: Long = 6,
        callTimeoutSec: Long = 0
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)

        if (callTimeoutSec > 0) {
            builder.callTimeout(callTimeoutSec, TimeUnit.SECONDS)
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP_MR1) {
            enableTls12OnPreLollipop(builder)
        }

        return builder.build()
    }

    private fun enableTls12OnPreLollipop(builder: OkHttpClient.Builder) {
        try {
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            tmf.init(null as KeyStore?)
            val trustManager = tmf.trustManagers
                ?.filterIsInstance<X509TrustManager>()
                ?.firstOrNull() ?: return

            val sslContext = try {
                SSLContext.getInstance("TLSv1.2")
            } catch (_: Exception) {
                SSLContext.getInstance("TLS")
            }
            sslContext.init(null, arrayOf(trustManager), null)

            val tls12Spec = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                .tlsVersions(TlsVersion.TLS_1_2)
                .build()

            builder.sslSocketFactory(Tls12SocketFactory(sslContext.socketFactory), trustManager)
            builder.connectionSpecs(
                listOf(tls12Spec, ConnectionSpec.COMPATIBLE_TLS, ConnectionSpec.CLEARTEXT)
            )
        } catch (_: Exception) {
        }
    }

    fun fetchLogoBitmap(url: String): Bitmap? {
        if (url.isBlank()) return null
        logoCache.get(url)?.let { return it }

        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Android" + KuolaConfig.USER_AGENT_SUFFIX)
                .get()
                .build()
            imageClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bytes = response.body()?.bytes() ?: return null
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                logoCache.put(url, bitmap)
                bitmap
            }
        } catch (_: Exception) {
            null
        }
    }

    private class Tls12SocketFactory(
        private val delegate: SSLSocketFactory
    ) : SSLSocketFactory() {

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        @Throws(IOException::class)
        override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
            patch(delegate.createSocket(s, host, port, autoClose))

        @Throws(IOException::class)
        override fun createSocket(host: String, port: Int): Socket =
            patch(delegate.createSocket(host, port))

        @Throws(IOException::class)
        override fun createSocket(
            host: String,
            port: Int,
            localHost: InetAddress,
            localPort: Int
        ): Socket = patch(delegate.createSocket(host, port, localHost, localPort))

        @Throws(IOException::class)
        override fun createSocket(host: InetAddress, port: Int): Socket =
            patch(delegate.createSocket(host, port))

        @Throws(IOException::class)
        override fun createSocket(
            address: InetAddress,
            port: Int,
            localAddress: InetAddress,
            localPort: Int
        ): Socket = patch(delegate.createSocket(address, port, localAddress, localPort))

        private fun patch(socket: Socket): Socket {
            if (socket is SSLSocket) {
                val supported = socket.supportedProtocols?.toSet().orEmpty()
                val preferred = mutableListOf<String>()
                if ("TLSv1.3" in supported) preferred.add("TLSv1.3")
                if ("TLSv1.2" in supported) preferred.add("TLSv1.2")
                if ("TLSv1.1" in supported) preferred.add("TLSv1.1")
                if (preferred.isNotEmpty()) {
                    socket.enabledProtocols = preferred.toTypedArray()
                }
            }
            return socket
        }
    }
}
