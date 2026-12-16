package com.example

import android.Manifest
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.example.util.KuolaConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

object ApkUpdaterHelper {

    private const val UPDATE_CHANNEL_ID = "kuola_tv_updates"
    private const val UPDATE_NOTIFICATION_ID = 2026

    private val downloadClient by lazy {
        TlsHelper.createOkHttpClient(connectTimeoutSec = 15, readTimeoutSec = 60)
    }

    fun showMaintenanceDialog(
        activity: AppCompatActivity,
        config: AppConfig,
        onConfigRefreshed: (AppConfig?) -> Unit
    ): AlertDialog {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_maintenance, null)
        val tvTitle = view.findViewById<TextView>(R.id.tv_maintenance_title)
        val tvMessage = view.findViewById<TextView>(R.id.tv_maintenance_message)
        val tvEta = view.findViewById<TextView>(R.id.tv_maintenance_eta)
        val btnRetry = view.findViewById<Button>(R.id.btn_maintenance_retry)
        val btnSettings = view.findViewById<Button>(R.id.btn_maintenance_settings)

        tvTitle.text = config.maintenanceTitle
        tvMessage.text = config.maintenanceMessage
        if (config.maintenanceEta.isNotBlank()) {
            tvEta.visibility = View.VISIBLE
            tvEta.text = "Estimasi: ${config.maintenanceEta}"
        } else {
            tvEta.visibility = View.GONE
        }

        val dialog = AlertDialog.Builder(activity)
            .setView(view)
            .setCancelable(false)
            .create()

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setOnKeyListener { _, keyCode, _ ->
            keyCode == KeyEvent.KEYCODE_BACK
        }

        btnRetry.setOnClickListener {
            btnRetry.isEnabled = false
            btnRetry.text = "Memeriksa..."
            activity.lifecycleScope.launch {
                val fresh = AppConfigHelper.fetchAppConfig()
                btnRetry.isEnabled = true
                btnRetry.text = "Periksa Ulang"
                if (fresh != null && !fresh.maintenanceMode) {
                    dialog.dismiss()
                    onConfigRefreshed(fresh)
                } else if (fresh != null) {
                    tvTitle.text = fresh.maintenanceTitle
                    tvMessage.text = fresh.maintenanceMessage
                    if (fresh.maintenanceEta.isNotBlank()) {
                        tvEta.visibility = View.VISIBLE
                        tvEta.text = "Estimasi: ${fresh.maintenanceEta}"
                    }
                    Toast.makeText(activity, "Server masih dalam pemeliharaan.", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(activity, "Gagal menghubungi server.", Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnSettings.setOnClickListener {
            activity.startActivity(Intent(activity, SettingsActivity::class.java))
        }

        dialog.show()
        applyTvDialogWidth(activity, dialog)
        btnRetry.post { btnRetry.requestFocus() }
        return dialog
    }

    fun showUpdateDialog(
        activity: AppCompatActivity,
        config: AppConfig,
        onConfigRefreshed: (AppConfig?) -> Unit
    ): AlertDialog {
        val isForced = config.hasForcedUpdate()
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_update_apk, null)
        val tvTitle = view.findViewById<TextView>(R.id.tv_update_title)
        val tvVersion = view.findViewById<TextView>(R.id.tv_update_version)
        val tvMessage = view.findViewById<TextView>(R.id.tv_update_message)
        val progressContainer = view.findViewById<View>(R.id.layout_update_progress)
        val progressBar = view.findViewById<ProgressBar>(R.id.progress_update_apk)
        val tvProgressText = view.findViewById<TextView>(R.id.tv_update_progress_text)
        val btnUpdateNow = view.findViewById<Button>(R.id.btn_update_now)
        val btnSecondary = view.findViewById<Button>(R.id.btn_update_secondary)

        tvTitle.text = config.updateTitle
        tvVersion.text = if (isForced) {
            "Versi Baru: v${config.latestVersionName} (Wajib)"
        } else {
            "Versi Baru: v${config.latestVersionName} (Opsional)"
        }
        tvMessage.text = config.updateMessage
        btnSecondary.text = if (isForced) "Cek Ulang" else "Nanti"

        val dialog = AlertDialog.Builder(activity)
            .setView(view)
            .setCancelable(!isForced)
            .create()

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        if (isForced) {
            dialog.setOnKeyListener { _, keyCode, _ ->
                keyCode == KeyEvent.KEYCODE_BACK
            }
        }

        var downloadJob: Job? = null

        btnUpdateNow.setOnClickListener {
            val apkUrl = config.updateApkUrl.trim()
            if (!apkUrl.startsWith("https://", ignoreCase = true) &&
                !apkUrl.startsWith("http://", ignoreCase = true)
            ) {
                Toast.makeText(activity, "URL unduhan APK tidak valid.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            btnUpdateNow.isEnabled = false
            btnUpdateNow.text = "Mengunduh..."
            progressContainer.visibility = View.VISIBLE
            progressBar.progress = 0
            tvProgressText.text = "Menghubungkan ke server..."
            notifyDownloadProgress(activity, 0, finished = false)

            downloadJob?.cancel()
            downloadJob = activity.lifecycleScope.launch {
                val downloadedFile = downloadApkWithProgress(activity, apkUrl) { percent ->
                    progressBar.progress = percent
                    tvProgressText.text = "Mengunduh APK... $percent%"
                    if (percent % 20 == 0 || percent == 100) {
                        notifyDownloadProgress(activity, percent, finished = percent == 100)
                    }
                }

                btnUpdateNow.isEnabled = true
                btnUpdateNow.text = "Update Sekarang"

                if (downloadedFile != null && downloadedFile.exists()) {
                    tvProgressText.text = "Unduhan selesai. Membuka installer..."
                    installApkOrFallback(activity, downloadedFile, apkUrl)
                } else {
                    tvProgressText.text = "Gagal mengunduh langsung. Membuka tautan..."
                    openUrlFallback(activity, apkUrl)
                }
            }
        }

        btnSecondary.setOnClickListener {
            if (isForced) {
                btnSecondary.isEnabled = false
                btnSecondary.text = "Memeriksa..."
                activity.lifecycleScope.launch {
                    val fresh = AppConfigHelper.fetchAppConfig()
                    btnSecondary.isEnabled = true
                    btnSecondary.text = "Cek Ulang"
                    if (fresh != null && !fresh.hasForcedUpdate() && !fresh.maintenanceMode) {
                        dialog.dismiss()
                        onConfigRefreshed(fresh)
                    } else {
                        Toast.makeText(
                            activity,
                            "Pembaruan wajib masih aktif.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } else {
                downloadJob?.cancel()
                dialog.dismiss()
            }
        }

        dialog.show()
        applyTvDialogWidth(activity, dialog)
        btnUpdateNow.post { btnUpdateNow.requestFocus() }
        return dialog
    }

    private fun ensureUpdateNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (nm.getNotificationChannel(UPDATE_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    UPDATE_CHANNEL_ID,
                    "Pembaruan KUOLA TV",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Progres unduhan pembaruan aplikasi KUOLA TV"
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun notifyDownloadProgress(context: Context, percent: Int, finished: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        try {
            ensureUpdateNotificationChannel(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_update_download)
                .setContentTitle(if (finished) "Pembaruan KUOLA TV Siap" else "Mengunduh Pembaruan")
                .setContentText(if (finished) "Membuka installer APK..." else "Progres $percent%")
                .setProgress(100, percent, percent == 0 && !finished)
                .setOngoing(!finished)
                .setAutoCancel(finished)
                .build()
            nm.notify(UPDATE_NOTIFICATION_ID, notification)
        } catch (_: Exception) {
        }
    }

    private suspend fun downloadApkWithProgress(
        activity: AppCompatActivity,
        apkUrl: String,
        onProgress: (Int) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        try {
            val baseDir = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                activity.externalCacheDir ?: activity.cacheDir
            } else {
                activity.cacheDir
            }
            val updatesDir = File(baseDir, "updates").apply { mkdirs() }
            val targetFile = File(updatesDir, "kuolatv_update.apk")
            if (targetFile.exists()) targetFile.delete()

            val request = Request.Builder()
                .url(apkUrl)
                .header(KuolaConfig.HEADER_APP_KEY, KuolaConfig.HEADER_APP_VALUE)
                .header("User-Agent", "Android" + KuolaConfig.USER_AGENT_SUFFIX)
                .get()
                .build()

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body() ?: return@withContext null
                val totalBytes = body.contentLength()
                var downloaded = 0L
                var lastPercent = -1

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val percent = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    withContext(Dispatchers.Main) {
                                        onProgress(percent)
                                    }
                                }
                            }
                        }
                        output.flush()
                    }
                }
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                    targetFile.setReadable(true, false)
                }
                withContext(Dispatchers.Main) { onProgress(100) }
                targetFile
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun installApkOrFallback(
        activity: AppCompatActivity,
        apkFile: File,
        fallbackUrl: String
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !activity.packageManager.canRequestPackageInstalls()
            ) {
                try {
                    val settingsIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    activity.startActivity(settingsIntent)
                    Toast.makeText(
                        activity,
                        "Izinkan instalasi aplikasi untuk KUOLA TV lalu tekan Update Sekarang lagi.",
                        Toast.LENGTH_LONG
                    ).show()
                    return
                } catch (_: Exception) {
                    openUrlFallback(activity, fallbackUrl)
                    return
                }
            }

            val installIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val uri = FileProvider.getUriForFile(
                    activity,
                    "${activity.packageName}.fileprovider",
                    apkFile
                )
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.fromFile(apkFile), "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            activity.startActivity(installIntent)
        } catch (_: Exception) {
            openUrlFallback(activity, fallbackUrl)
        }
    }

    private fun openUrlFallback(activity: AppCompatActivity, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(
                activity,
                "Perangkat STB tidak mengizinkan instalasi otomatis.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun applyTvDialogWidth(activity: AppCompatActivity, dialog: AlertDialog) {
        val width = (activity.resources.displayMetrics.widthPixels * 0.64).toInt()
            .coerceAtMost((620 * activity.resources.displayMetrics.density).toInt())
        dialog.window?.setLayout(width, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
