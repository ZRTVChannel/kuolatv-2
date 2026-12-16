package com.example

import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.model.InstalledAppInfo
import com.example.util.KuolaConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LauncherActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_COLD_START = "extra_cold_start"
        const val EXTRA_APP_CONFIG = "extra_app_config"
    }

    private lateinit var rootView: View
    private lateinit var tvAppVersion: TextView
    private lateinit var tvClockTime: TextView
    private lateinit var tvClockDate: TextView
    private lateinit var tvNetworkStatus: TextView
    private lateinit var ivNetworkIcon: ImageView
    private lateinit var tvChannelPortalBadge: TextView
    private lateinit var tvChannelSubtitle: TextView
    private lateinit var tvOttStatus: TextView
    private lateinit var tvUpdateShortcutStatus: TextView
    private lateinit var tvAppsCount: TextView
    private lateinit var btnTvChannel: View
    private lateinit var btnOttNavigator: View
    private lateinit var btnCheckUpdate: View
    private lateinit var btnRefreshApps: View
    private lateinit var btnShortcutSettings: View
    private lateinit var btnSettingsHeader: ImageButton
    private lateinit var rvInstalledApps: RecyclerView
    private lateinit var appListAdapter: AppListAdapter

    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0
    private var autoLaunchHandled = false
    private var currentAppConfig: AppConfig? = null
    private var activeBlockingDialog: AlertDialog? = null

    private val clockHandler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEE, dd MMM", Locale("id", "ID"))

    private val clockRunnable = object : Runnable {
        override fun run() {
            updateClock()
            clockHandler.postDelayed(this, 1000L)
        }
    }

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var connectivityReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_launcher)
        hideSystemBars()

        rootView = findViewById(R.id.launcher_root)
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            insetLeft = bars.left
            insetTop = bars.top
            insetRight = bars.right
            insetBottom = bars.bottom
            applyOverscanPadding()
            insets
        }

        tvAppVersion = findViewById(R.id.tv_app_version)
        tvClockTime = findViewById(R.id.tv_clock_time)
        tvClockDate = findViewById(R.id.tv_clock_date)
        tvNetworkStatus = findViewById(R.id.tv_network_status)
        ivNetworkIcon = findViewById(R.id.iv_network_icon)
        tvChannelPortalBadge = findViewById(R.id.tv_channel_portal_badge)
        tvChannelSubtitle = findViewById(R.id.tv_channel_subtitle)
        tvOttStatus = findViewById(R.id.tv_ott_status)
        tvUpdateShortcutStatus = findViewById(R.id.tv_update_shortcut_status)
        tvAppsCount = findViewById(R.id.tv_apps_count)
        btnTvChannel = findViewById(R.id.btn_tv_channel)
        btnOttNavigator = findViewById(R.id.btn_ott_navigator)
        btnCheckUpdate = findViewById(R.id.btn_check_update)
        btnRefreshApps = findViewById(R.id.btn_refresh_apps)
        btnShortcutSettings = findViewById(R.id.btn_shortcut_settings)
        btnSettingsHeader = findViewById(R.id.btn_settings_header)
        rvInstalledApps = findViewById(R.id.rv_installed_apps)

        tvAppVersion.text = "v${BuildConfig.VERSION_NAME}"
        currentAppConfig = extractAppConfig()

        applyOverscanPadding()
        setupButtons()
        setupInstalledAppsRow()
        setupNetworkObserver()
        setupBackHandling()

        updateClock()
        updateOttShortcutStatus()
        loadInstalledApps(showToast = false)

        // Fokus default langsung diarahkan ke tombol utama TV Channel
        btnTvChannel.post { btnTvChannel.requestFocus() }

        handleAppConfig(currentAppConfig, isStartup = true)
    }

    private fun extractAppConfig(): AppConfig? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra(EXTRA_APP_CONFIG, AppConfig::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getSerializableExtra(EXTRA_APP_CONFIG) as? AppConfig
        }
    }

    private fun handleAppConfig(config: AppConfig?, isStartup: Boolean) {
        currentAppConfig = config
        activeBlockingDialog?.dismiss()
        activeBlockingDialog = null

        val isBlocked = config?.maintenanceMode == true || config?.hasForcedUpdate() == true
        updateTvChannelLockState(config)

        if (config?.maintenanceMode == true) {
            tvUpdateShortcutStatus.text = "Maintenance"
            activeBlockingDialog = ApkUpdaterHelper.showMaintenanceDialog(this, config) { fresh ->
                handleAppConfig(fresh, isStartup = false)
            }
            return
        }

        if (config?.hasForcedUpdate() == true) {
            tvUpdateShortcutStatus.text = "Update Wajib"
            activeBlockingDialog = ApkUpdaterHelper.showUpdateDialog(this, config) { fresh ->
                handleAppConfig(fresh, isStartup = false)
            }
            return
        }

        if (config?.hasOptionalUpdate() == true) {
            tvUpdateShortcutStatus.text = "v${config.latestVersionName}"
            activeBlockingDialog = ApkUpdaterHelper.showUpdateDialog(this, config) { fresh ->
                handleAppConfig(fresh, isStartup = false)
            }
        } else {
            tvUpdateShortcutStatus.text = "v${BuildConfig.VERSION_NAME}"
        }

        if (isStartup &&
            !isBlocked &&
            intent.getBooleanExtra(EXTRA_COLD_START, false) &&
            !autoLaunchHandled
        ) {
            autoLaunchHandled = true
            openWebViewManager()
        }
    }

    private fun updateTvChannelLockState(config: AppConfig?) {
        when {
            config?.maintenanceMode == true -> {
                btnTvChannel.alpha = 0.55f
                tvChannelPortalBadge.text = "SERVER MAINTENANCE"
                tvChannelSubtitle.text = config.maintenanceMessage
            }
            config?.hasForcedUpdate() == true -> {
                btnTvChannel.alpha = 0.55f
                tvChannelPortalBadge.text = "UPDATE WAJIB"
                tvChannelSubtitle.text = "Perbarui ke v${config.latestVersionName} untuk melanjutkan."
            }
            else -> {
                btnTvChannel.alpha = 1.0f
                tvChannelPortalBadge.text = "LIVE IPTV STB PORTAL"
                tvChannelSubtitle.text = getString(R.string.btn_tv_channel_sub)
            }
        }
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

    private fun setupButtons() {
        btnTvChannel.setOnClickListener {
            val cfg = currentAppConfig
            if (cfg?.maintenanceMode == true) {
                activeBlockingDialog = ApkUpdaterHelper.showMaintenanceDialog(this, cfg) { fresh ->
                    handleAppConfig(fresh, isStartup = false)
                }
            } else if (cfg?.hasForcedUpdate() == true) {
                activeBlockingDialog = ApkUpdaterHelper.showUpdateDialog(this, cfg) { fresh ->
                    handleAppConfig(fresh, isStartup = false)
                }
            } else {
                openWebViewManager()
            }
        }

        btnOttNavigator.setOnClickListener {
            if (!OttNavigatorHelper.launchOttApp(this)) {
                Toast.makeText(
                    this,
                    "OTT Navigator belum terinstal di STB ini.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        btnCheckUpdate.setOnClickListener {
            checkServerConfigManually()
        }

        btnRefreshApps.setOnClickListener {
            loadInstalledApps(showToast = true)
        }

        btnShortcutSettings.setOnClickListener {
            openSettingsActivity()
        }

        btnSettingsHeader.setOnClickListener {
            openSettingsActivity()
        }
    }

    private fun checkServerConfigManually() {
        tvUpdateShortcutStatus.text = "Mengecek..."
        lifecycleScope.launch {
            val cfg = AppConfigHelper.fetchAppConfig()
            if (cfg == null) {
                tvUpdateShortcutStatus.text = "Offline"
                Toast.makeText(
                    this@LauncherActivity,
                    "Tidak dapat menghubungi server update.",
                    Toast.LENGTH_SHORT
                ).show()
            } else if (!cfg.maintenanceMode && cfg.effectiveUpdateMode == "false") {
                currentAppConfig = cfg
                updateTvChannelLockState(cfg)
                tvUpdateShortcutStatus.text = "Terbaru"
                Toast.makeText(
                    this@LauncherActivity,
                    "KUOLA TV sudah versi terbaru (v${BuildConfig.VERSION_NAME}).",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                handleAppConfig(cfg, isStartup = false)
            }
        }
    }

    private fun setupInstalledAppsRow() {
        appListAdapter = AppListAdapter { app ->
            launchInstalledApp(app)
        }
        rvInstalledApps.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvInstalledApps.adapter = appListAdapter
    }

    private fun openWebViewManager() {
        startActivity(Intent(this, WebViewManagerActivity::class.java))
    }

    private fun openSettingsActivity() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun updateClock() {
        val now = Date()
        tvClockTime.text = timeFormat.format(now)
        tvClockDate.text = dateFormat.format(now)
    }

    private fun updateOttShortcutStatus() {
        val installed = OttNavigatorHelper.isOttInstalled(this)
        tvOttStatus.text = if (installed) "Terinstal" else "Belum Ada"
    }

    private fun loadInstalledApps(showToast: Boolean) {
        lifecycleScope.launch {
            val apps = withContext(Dispatchers.IO) {
                queryInstalledApps()
            }
            appListAdapter.submitList(apps)
            tvAppsCount.text = "${apps.size} APK"
            if (showToast) {
                Toast.makeText(
                    this@LauncherActivity,
                    "Daftar aplikasi STB diperbarui (${apps.size} APK)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun queryInstalledApps(): List<InstalledAppInfo> {
        val pm = packageManager
        val appMap = linkedMapOf<String, InstalledAppInfo>()

        val leanbackIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        }
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PackageManager.MATCH_ALL
        } else {
            0
        }

        for (info in pm.queryIntentActivities(leanbackIntent, flags)) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == packageName) continue
            if (!appMap.containsKey(pkg)) {
                appMap[pkg] = InstalledAppInfo(
                    packageName = pkg,
                    label = info.loadLabel(pm).toString(),
                    icon = info.loadIcon(pm),
                    isTvApp = true
                )
            }
        }

        for (info in pm.queryIntentActivities(launcherIntent, flags)) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == packageName) continue
            if (!appMap.containsKey(pkg)) {
                appMap[pkg] = InstalledAppInfo(
                    packageName = pkg,
                    label = info.loadLabel(pm).toString(),
                    icon = info.loadIcon(pm),
                    isTvApp = false
                )
            }
        }

        return appMap.values.sortedWith(
            compareByDescending<InstalledAppInfo> { it.packageName == KuolaConfig.OTT_NAVIGATOR_PACKAGE }
                .thenByDescending { it.isTvApp }
                .thenBy { it.label.lowercase() }
        )
    }

    private fun launchInstalledApp(app: InstalledAppInfo) {
        val pm = packageManager
        val launchIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            pm.getLeanbackLaunchIntentForPackage(app.packageName)
                ?: pm.getLaunchIntentForPackage(app.packageName)
        } else {
            pm.getLaunchIntentForPackage(app.packageName)
        }
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
        } else {
            Toast.makeText(this, "Tidak dapat membuka ${app.label}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupNetworkObserver() {
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        updateNetworkUi()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    runOnUiThread { updateNetworkUi() }
                }

                override fun onLost(network: Network) {
                    runOnUiThread { updateNetworkUi() }
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    runOnUiThread { updateNetworkUi() }
                }
            }
            networkCallback = callback
            try {
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                connectivityManager?.registerNetworkCallback(request, callback)
            } catch (_: Exception) {
            }
        } else {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    updateNetworkUi()
                }
            }
            connectivityReceiver = receiver
            try {
                @Suppress("DEPRECATION")
                val filter = IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION)
                ContextCompat.registerReceiver(
                    this,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun updateNetworkUi() {
        val summary = DeviceInfoHelper.getNetworkSummary(this)
        tvNetworkStatus.text = summary.label
        val iconRes = when (summary.type) {
            DeviceInfoHelper.NetworkType.ETHERNET -> R.drawable.ic_ethernet
            DeviceInfoHelper.NetworkType.WIFI,
            DeviceInfoHelper.NetworkType.CELLULAR -> R.drawable.ic_wifi
            DeviceInfoHelper.NetworkType.OFFLINE -> R.drawable.ic_offline
        }
        ivNetworkIcon.setImageResource(iconRes)
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (DeviceInfoHelper.isDefaultHomeLauncher(this@LauncherActivity)) {
                    btnTvChannel.requestFocus()
                } else {
                    AlertDialog.Builder(this@LauncherActivity)
                        .setTitle("Keluar dari KUOLA TV?")
                        .setMessage("Tekan OK untuk menutup aplikasi KUOLA TV.")
                        .setPositiveButton("Keluar") { _, _ -> finish() }
                        .setNegativeButton("Batal") { dialog, _ ->
                            dialog.dismiss()
                            btnTvChannel.requestFocus()
                        }
                        .show()
                }
            }
        })
    }

    private fun hideSystemBars() {
        SystemUiCompat.hideSystemBars(window)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MENU -> {
                openSettingsActivity()
                true
            }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                btnTvChannel.performClick()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        applyOverscanPadding()
        clockHandler.post(clockRunnable)
        updateNetworkUi()
        updateOttShortcutStatus()
        loadInstalledApps(showToast = false)
    }

    override fun onPause() {
        clockHandler.removeCallbacks(clockRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        activeBlockingDialog?.dismiss()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            networkCallback?.let {
                try {
                    connectivityManager?.unregisterNetworkCallback(it)
                } catch (_: Exception) {
                }
            }
        }
        connectivityReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        super.onDestroy()
    }
}
