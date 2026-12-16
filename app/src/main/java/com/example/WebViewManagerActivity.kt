package com.example

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.CookieSyncManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.model.ChannelData
import com.example.util.KuolaConfig

class WebViewManagerActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var progressWebViewTop: ProgressBar
    private lateinit var loadingOverlay: View
    private lateinit var errorOverlay: View
    private lateinit var tvErrorDetail: TextView
    private lateinit var btnRetry: Button
    private lateinit var btnBackLauncher: Button

    private var hasMainFrameError = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_webview_manager)
        hideSystemBars()

        val root = findViewById<View>(R.id.webview_root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }

        webView = findViewById(R.id.webview_iptv_manager)
        progressWebViewTop = findViewById(R.id.progress_webview_top)
        loadingOverlay = findViewById(R.id.layout_webview_loading)
        errorOverlay = findViewById(R.id.layout_webview_error)
        tvErrorDetail = findViewById(R.id.tv_webview_error_detail)
        btnRetry = findViewById(R.id.btn_webview_retry)
        btnBackLauncher = findViewById(R.id.btn_webview_back_launcher)

        btnRetry.setOnClickListener {
            loadManagerUrl()
        }
        btnBackLauncher.setOnClickListener {
            returnToLauncher()
        }

        configureWebViewSecurityAndSettings()
        setupBackNavigation()
        loadManagerUrl()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebViewSecurityAndSettings() {
        // Matikan Chrome USB inspect / debugging demi keamanan anti-inspect & anti-sniff
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            WebView.setWebContentsDebuggingEnabled(false)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            @Suppress("DEPRECATION")
            CookieSyncManager.createInstance(applicationContext)
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookieManager.setAcceptThirdPartyCookies(webView, true)
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                mediaPlaybackRequiresUserGesture = false
            }
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false

            // Nonaktifkan akses file & content provider yang tidak diperlukan
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false

            // Wajib lolos proteksi anti-viewer di index.php
            userAgentString = (userAgentString ?: "") + KuolaConfig.USER_AGENT_SUFFIX
        }

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                if (newProgress in 1..99) {
                    progressWebViewTop.visibility = View.VISIBLE
                    progressWebViewTop.progress = newProgress
                } else {
                    progressWebViewTop.visibility = View.GONE
                }
            }
        }
        webView.webViewClient = object : WebViewClient() {

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                hasMainFrameError = false
                errorOverlay.visibility = View.GONE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                flushCookies()
                if (!hasMainFrameError) {
                    loadingOverlay.visibility = View.GONE
                    errorOverlay.visibility = View.GONE
                    webView.requestFocus()
                }
            }

            @RequiresApi(Build.VERSION_CODES.M)
            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    showMainFrameError(error?.description?.toString())
                }
            }

            @Suppress("DEPRECATION")
            override fun onReceivedError(
                view: WebView?,
                errorCode: Int,
                description: String?,
                failingUrl: String?
            ) {
                super.onReceivedError(view, errorCode, description, failingUrl)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                    showMainFrameError(description)
                }
            }

            @RequiresApi(Build.VERSION_CODES.N)
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val hasHeader = request.requestHeaders?.containsKey(KuolaConfig.HEADER_APP_KEY) == true
                return handleUrlNavigation(view, uri, hasHeader, request.isRedirect)
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                if (url.isNullOrBlank()) return false
                return handleUrlNavigation(view, Uri.parse(url), hasHeader = false, isRedirect = false)
            }
        }
    }

    private fun showMainFrameError(description: String?) {
        hasMainFrameError = true
        loadingOverlay.visibility = View.GONE
        errorOverlay.visibility = View.VISIBLE
        tvErrorDetail.text = description?.takeIf { it.isNotBlank() }
            ?: "Periksa koneksi internet Anda lalu coba lagi."
        btnRetry.requestFocus()
    }

    private fun handleUrlNavigation(
        view: WebView?,
        uri: Uri,
        hasHeader: Boolean,
        isRedirect: Boolean
    ): Boolean {
        val urlString = uri.toString()
        val scheme = uri.scheme?.lowercase() ?: ""
        val host = uri.host?.lowercase() ?: ""

        // Izinkan link Telegram (tg:// atau t.me) membuka aplikasi Telegram jika terpasang
        if (scheme == "tg" || host == "t.me" || host == "telegram.me") {
            val opened = openTelegramApp(uri)
            if (opened) return true
            if (scheme == "tg") {
                Toast.makeText(
                    this@WebViewManagerActivity,
                    "Aplikasi Telegram tidak terpasang di perangkat ini.",
                    Toast.LENGTH_SHORT
                ).show()
                return true
            }
            return false
        }

        // Pertahankan semua navigasi HTTP/HTTPS di dalam WebView internal (tanpa Chrome).
        if (scheme == "http" || scheme == "https") {
            val isKuolaHost = host == "streamdreamtv.serv00.net" ||
                host == "meow.kuolatvapi.workers.dev"
            if (isKuolaHost && !hasHeader && !isRedirect) {
                view?.loadUrl(urlString, KuolaConfig.getCustomHeaders())
                return true
            }
            return false
        }

        return true
    }

    private fun flushCookies() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                CookieManager.getInstance().flush()
            } else {
                @Suppress("DEPRECATION")
                CookieSyncManager.getInstance().sync()
            }
        } catch (_: Exception) {
        }
    }

    private fun openTelegramApp(uri: Uri): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            // Pastikan tidak membuka browser umum untuk link t.me — cek paket Telegram terlebih dahulu
            val telegramPackages = listOf(
                "org.telegram.messenger",
                "org.telegram.messenger.web",
                "org.thunderdog.challegram"
            )
            val matchedPkg = telegramPackages.firstOrNull { pkg ->
                try {
                    packageManager.getPackageInfo(pkg, 0)
                    true
                } catch (_: Exception) {
                    false
                }
            }
            if (matchedPkg != null) {
                intent.setPackage(matchedPkg)
                startActivity(intent)
                true
            } else if (uri.scheme == "tg") {
                startActivity(intent)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun loadManagerUrl() {
        hasMainFrameError = false
        loadingOverlay.visibility = View.VISIBLE
        errorOverlay.visibility = View.GONE
        webView.loadUrl(KuolaConfig.MANAGER_URL, KuolaConfig.getCustomHeaders())
    }

    private fun returnToLauncher() {
        val intent = Intent(this, LauncherActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (errorOverlay.visibility == View.VISIBLE) {
                    returnToLauncher()
                } else if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    returnToLauncher()
                }
            }
        })
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (errorOverlay.visibility != View.VISIBLE) {
            // Teruskan tombol D-Pad, OK/Enter, dan remote control langsung ke WebView
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (!webView.hasFocus()) {
                        webView.requestFocus()
                    }
                    return webView.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)
                }
                KeyEvent.KEYCODE_MENU -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        loadManagerUrl()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun hideSystemBars() {
        SystemUiCompat.hideSystemBars(window)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        webView.onResume()
        webView.requestFocus()
    }

    override fun onPause() {
        flushCookies()
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        webView.removeJavascriptInterface("AndroidBridge")
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun openLauncher() {
            runOnUiThread {
                returnToLauncher()
            }
        }

        @JavascriptInterface
        fun playChannel(channelJson: String) {
            runOnUiThread {
                val channel = ChannelData.fromJson(channelJson)
                if (channel == null || channel.streamUrl.isBlank()) {
                    Toast.makeText(
                        this@WebViewManagerActivity,
                        "Data saluran tidak valid.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@runOnUiThread
                }

                val scheme = Uri.parse(channel.streamUrl).scheme?.lowercase() ?: ""
                if (scheme !in setOf("http", "https", "rtsp", "rtmp", "udp")) {
                    Toast.makeText(
                        this@WebViewManagerActivity,
                        "URL stream tidak didukung.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@runOnUiThread
                }

                val configuredMode = KuolaConfig.getPlayerMode(this@WebViewManagerActivity)
                val targetPlayer = when (configuredMode) {
                    KuolaConfig.PLAYER_MODE_EXOPLAYER -> "exoplayer"
                    KuolaConfig.PLAYER_MODE_OTT -> "ott"
                    else -> channel.preferredPlayer.ifBlank { "exoplayer" }
                }

                if (targetPlayer == "ott") {
                    val launched = OttNavigatorHelper.playInOttNavigator(
                        this@WebViewManagerActivity,
                        channel
                    )
                    if (!launched) {
                        Toast.makeText(
                            this@WebViewManagerActivity,
                            getString(R.string.ott_not_installed),
                            Toast.LENGTH_SHORT
                        ).show()
                        openInternalPlayer(channel, channelJson)
                    }
                } else {
                    openInternalPlayer(channel, channelJson)
                }
            }
        }
    }

    private fun openInternalPlayer(channel: ChannelData, rawJson: String) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(KuolaConfig.EXTRA_CHANNEL_DATA, channel)
            putExtra(KuolaConfig.EXTRA_CHANNEL_JSON, rawJson)
        }
        startActivity(intent)
    }
}
