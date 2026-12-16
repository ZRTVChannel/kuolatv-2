package com.example

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.CookieSyncManager
import android.webkit.WebStorage
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.util.KuolaConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : AppCompatActivity() {

    private lateinit var rootView: View
    private lateinit var tvHomeStatus: TextView
    private lateinit var tvPlayerModeValue: TextView
    private lateinit var tvOverscanValue: TextView
    private lateinit var tvAspectValue: TextView
    private lateinit var tvHwDecoderValue: TextView
    private lateinit var tvAutoLaunchValue: TextView
    private lateinit var tvFlagSecureValue: TextView
    private lateinit var tvDeviceInfoDetail: TextView
    private lateinit var tvApiServerStatus: TextView

    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_settings)
        hideSystemBars()

        rootView = findViewById(R.id.settings_root)
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            insetLeft = bars.left
            insetTop = bars.top
            insetRight = bars.right
            insetBottom = bars.bottom
            applyOverscanPadding()
            insets
        }

        tvHomeStatus = findViewById(R.id.tv_setting_home_status)
        tvPlayerModeValue = findViewById(R.id.tv_setting_player_mode_value)
        tvOverscanValue = findViewById(R.id.tv_setting_overscan_value)
        tvAspectValue = findViewById(R.id.tv_setting_aspect_value)
        tvHwDecoderValue = findViewById(R.id.tv_setting_hw_decoder_value)
        tvAutoLaunchValue = findViewById(R.id.tv_setting_auto_launch_value)
        tvFlagSecureValue = findViewById(R.id.tv_setting_flag_secure_value)
        tvDeviceInfoDetail = findViewById(R.id.tv_device_info_detail)
        tvApiServerStatus = findViewById(R.id.tv_api_server_status)

        val btnBack = findViewById<ImageButton>(R.id.btn_settings_back)
        val rowHome = findViewById<View>(R.id.row_setting_home)
        val rowPlayerMode = findViewById<View>(R.id.row_setting_player_mode)
        val rowOverscan = findViewById<View>(R.id.row_setting_overscan)
        val rowAspectRatio = findViewById<View>(R.id.row_setting_aspect_ratio)
        val btnClearCache = findViewById<Button>(R.id.btn_setting_clear_cache)
        val btnResetSession = findViewById<Button>(R.id.btn_setting_reset_session)
        val btnCheckUpdate = findViewById<Button>(R.id.btn_setting_check_update)
        val rowHwDecoder = findViewById<View>(R.id.row_setting_hw_decoder)
        val rowAutoLaunch = findViewById<View>(R.id.row_setting_auto_launch)
        val rowFlagSecure = findViewById<View>(R.id.row_setting_flag_secure)
        val cardDeviceInfo = findViewById<View>(R.id.card_device_info)

        btnBack.setOnClickListener { finish() }

        rowHome.setOnClickListener { openHomeLauncherSettings() }

        rowPlayerMode.setOnClickListener {
            val modes = listOf(
                KuolaConfig.PLAYER_MODE_CHANNEL,
                KuolaConfig.PLAYER_MODE_EXOPLAYER,
                KuolaConfig.PLAYER_MODE_OTT
            )
            val current = KuolaConfig.getPlayerMode(this)
            val next = modes[(modes.indexOf(current) + 1) % modes.size]
            KuolaConfig.setPlayerMode(this, next)
            refreshSettingLabels()
        }

        rowOverscan.setOnClickListener {
            val next = !KuolaConfig.isOverscanExtraEnabled(this)
            KuolaConfig.setOverscanExtraEnabled(this, next)
            applyOverscanPadding()
            refreshSettingLabels()
        }

        rowAspectRatio.setOnClickListener {
            val aspects = listOf(
                KuolaConfig.ASPECT_FIT,
                KuolaConfig.ASPECT_FILL,
                KuolaConfig.ASPECT_16_9,
                KuolaConfig.ASPECT_ZOOM
            )
            val current = KuolaConfig.getDefaultAspectRatio(this)
            val next = aspects[(aspects.indexOf(current) + 1) % aspects.size]
            KuolaConfig.setDefaultAspectRatio(this, next)
            refreshSettingLabels()
        }

        rowHwDecoder.setOnClickListener {
            val next = !KuolaConfig.isHardwareDecoderEnabled(this)
            KuolaConfig.setHardwareDecoderEnabled(this, next)
            refreshSettingLabels()
        }

        rowAutoLaunch.setOnClickListener {
            val next = !KuolaConfig.isAutoLaunchTvEnabled(this)
            KuolaConfig.setAutoLaunchTvEnabled(this, next)
            refreshSettingLabels()
        }

        rowFlagSecure.setOnClickListener {
            val next = !KuolaConfig.isFlagSecureEnabled(this)
            KuolaConfig.setFlagSecureEnabled(this, next)
            refreshSettingLabels()
        }

        btnClearCache.setOnClickListener {
            clearWebViewCacheOnly()
        }

        btnResetSession.setOnClickListener {
            resetLoginSession()
        }

        btnCheckUpdate.setOnClickListener {
            checkManualUpdate(btnCheckUpdate)
        }

        cardDeviceInfo.setOnClickListener {
            loadDeviceInfoAndApi()
        }

        applyOverscanPadding()
        refreshSettingLabels()
        loadDeviceInfoAndApi()

        rowHome.post { rowHome.requestFocus() }
    }

    private fun applyOverscanPadding() {
        val density = resources.displayMetrics.density
        val extraOverscan = KuolaConfig.isOverscanExtraEnabled(this)
        val horizPx = ((if (extraOverscan) 48f else 28f) * density).toInt()
        val vertPx = ((if (extraOverscan) 36f else 24f) * density).toInt()
        rootView.updatePadding(
            left = horizPx + insetLeft,
            top = vertPx + insetTop,
            right = horizPx + insetRight,
            bottom = vertPx + insetBottom
        )
    }

    private fun refreshSettingLabels() {
        val isHome = DeviceInfoHelper.isDefaultHomeLauncher(this)
        tvHomeStatus.text = if (isHome) {
            "Status: KUOLA TV aktif sebagai Launcher Utama STB"
        } else {
            getString(R.string.settings_set_home_desc)
        }

        tvPlayerModeValue.text = KuolaConfig.getPlayerModeLabel(KuolaConfig.getPlayerMode(this))

        tvOverscanValue.text = if (KuolaConfig.isOverscanExtraEnabled(this)) {
            "Overscan TV Lama (+Padding 48dp)"
        } else {
            "Normal (Safe Padding 28dp)"
        }

        tvAspectValue.text = KuolaConfig.getAspectRatioLabel(KuolaConfig.getDefaultAspectRatio(this))

        tvHwDecoderValue.text = if (KuolaConfig.isHardwareDecoderEnabled(this)) {
            "Aktif (Hardware Decoder + Fallback)"
        } else {
            "Mode Kompatibilitas (Software/Standard)"
        }

        tvAutoLaunchValue.text = if (KuolaConfig.isAutoLaunchTvEnabled(this)) {
            "Aktif (Otomatis buka TV Channel saat mulai)"
        } else {
            "Nonaktif"
        }

        tvFlagSecureValue.text = if (KuolaConfig.isFlagSecureEnabled(this)) {
            "Aktif (Blokir Screenshot & Screen Record)"
        } else {
            "Nonaktif"
        }
    }

    private fun loadDeviceInfoAndApi() {
        tvDeviceInfoDetail.text = "Memuat info STB & Widevine DRM..."
        tvApiServerStatus.text = "API Backend: Memeriksa..."

        lifecycleScope.launch {
            val infoText = withContext(Dispatchers.IO) {
                val model = DeviceInfoHelper.getStbModel()
                val resolution = DeviceInfoHelper.getScreenResolutionInfo(this@SettingsActivity)
                val androidVer = DeviceInfoHelper.getAndroidVersion()
                val widevine = DeviceInfoHelper.getWidevineSecurityLevel()
                val ip = DeviceInfoHelper.getLocalIpAddress() ?: "Tidak terhubung"
                "Model STB    : $model\nResolusi TV  : $resolution\nOS / SDK     : $androidVer\nWidevine DRM : $widevine\nIP Lokal STB : $ip"
            }
            tvDeviceInfoDetail.text = infoText

            val (ok, msg) = KuolaConfig.checkBackendHealth()
            tvApiServerStatus.text = "API Backend (${KuolaConfig.API_BASE_URL}): $msg"
            tvApiServerStatus.setTextColor(
                ContextCompat.getColor(
                    this@SettingsActivity,
                    if (ok) R.color.kuola_green else R.color.kuola_orange
                )
            )
        }
    }

    private fun openHomeLauncherSettings() {
        try {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (_: Exception) {
            try {
                val chooser = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                startActivity(Intent.createChooser(chooser, "Pilih Launcher Utama STB"))
            } catch (_: Exception) {
                Toast.makeText(
                    this,
                    "STB membatasi pengaturan otomatis. Buka Pengaturan > Aplikasi > Aplikasi Utama secara manual.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun clearWebViewCacheOnly() {
        try {
            cacheDir?.deleteRecursively()
            Toast.makeText(this, "Cache WebView berhasil dibersihkan.", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Gagal membersihkan cache.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resetLoginSession() {
        try {
            WebStorage.getInstance().deleteAllData()
            val cm = CookieManager.getInstance()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                cm.removeAllCookies {
                    cm.flush()
                }
            } else {
                @Suppress("DEPRECATION")
                cm.removeAllCookie()
                @Suppress("DEPRECATION")
                CookieSyncManager.getInstance().sync()
            }
            cacheDir?.deleteRecursively()
            Toast.makeText(
                this,
                "Sesi login & cookie Telegram berhasil direset.",
                Toast.LENGTH_SHORT
            ).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Gagal mereset sesi login.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun checkManualUpdate(btnCheckUpdate: Button) {
        btnCheckUpdate.isEnabled = false
        btnCheckUpdate.text = "Memeriksa pembaruan..."
        lifecycleScope.launch {
            val cfg = AppConfigHelper.fetchAppConfig()
            btnCheckUpdate.isEnabled = true
            btnCheckUpdate.text = getString(R.string.settings_check_update)

            if (cfg == null) {
                Toast.makeText(
                    this@SettingsActivity,
                    "Gagal menghubungi server pembaruan.",
                    Toast.LENGTH_SHORT
                ).show()
            } else if (cfg.maintenanceMode) {
                ApkUpdaterHelper.showMaintenanceDialog(this@SettingsActivity, cfg) {}
            } else if (cfg.hasForcedUpdate() || cfg.hasOptionalUpdate()) {
                ApkUpdaterHelper.showUpdateDialog(this@SettingsActivity, cfg) {}
            } else {
                Toast.makeText(
                    this@SettingsActivity,
                    "KUOLA TV sudah versi terbaru (v${BuildConfig.VERSION_NAME}).",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun hideSystemBars() {
        SystemUiCompat.hideSystemBars(window)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        refreshSettingLabels()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
