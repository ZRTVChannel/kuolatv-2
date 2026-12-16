package com.example

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.example.util.KuolaConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SuppressLint("CustomSplashScreen")
class SplashActivity : AppCompatActivity() {

    private var hasNavigated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_splash)
        hideSystemBars()

        val splashContainer = findViewById<View>(R.id.splash_container)
        val progressSplash = findViewById<ProgressBar>(R.id.progress_splash)
        val tvSplashStatus = findViewById<TextView>(R.id.tv_splash_status)

        // Fade-in halus maks 240ms agar ringan di STB RAM 1GB/2GB
        splashContainer.alpha = 0f
        splashContainer.animate()
            .alpha(1f)
            .setDuration(240L)
            .start()

        lifecycleScope.launch {
            tvSplashStatus.text = "Memeriksa jaringan..."
            progressSplash.progress = 25

            val configDeferred = async { AppConfigHelper.fetchAppConfig() }
            val networkDeferred = async(Dispatchers.IO) {
                try {
                    CookieManager.getInstance().setAcceptCookie(true)
                } catch (_: Exception) {
                }
                DeviceInfoHelper.getNetworkSummary(this@SplashActivity)
            }

            delay(450L)
            val networkSummary = networkDeferred.await()
            tvSplashStatus.text = if (networkSummary.type == DeviceInfoHelper.NetworkType.OFFLINE) {
                "Mode Offline • Menyiapkan STB Launcher..."
            } else {
                "Memeriksa pembaruan & server..."
            }
            progressSplash.progress = 68

            val appConfig = configDeferred.await()
            delay(450L)
            tvSplashStatus.text = "Siap!"
            progressSplash.progress = 100

            delay(300L)
            navigateToLauncher(appConfig)
        }
    }

    private fun navigateToLauncher(appConfig: AppConfig?) {
        if (!hasNavigated && !isFinishing) {
            hasNavigated = true
            val intent = Intent(this, LauncherActivity::class.java).apply {
                putExtra(
                    LauncherActivity.EXTRA_COLD_START,
                    KuolaConfig.isAutoLaunchTvEnabled(this@SplashActivity)
                )
                if (appConfig != null) {
                    putExtra(LauncherActivity.EXTRA_APP_CONFIG, appConfig)
                }
            }
            startActivity(intent)
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
