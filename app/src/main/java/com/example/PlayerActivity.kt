package com.example

import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.load
import com.example.model.ChannelData
import com.example.util.KuolaConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    private data class EpgProgramItem(
        val title: String,
        val startMs: Long,
        val stopMs: Long
    )

    private data class ChannelEpgState(
        val hasEpg: Boolean,
        val current: EpgProgramItem? = null,
        val next: EpgProgramItem? = null
    )

    private lateinit var playerView: PlayerView
    private lateinit var bufferingLayout: View
    private lateinit var osdLayout: View
    private lateinit var osdInfoProgramBox: View
    private lateinit var tvOsdClock: TextView
    private lateinit var ivOsdLogo: ImageView
    private lateinit var tvOsdChannelTitle: TextView
    private lateinit var tvOsdVipBadge: TextView
    private lateinit var tvOsdTechBadge: TextView
    private lateinit var tvOsdActiveProgram: TextView
    private lateinit var progressOsdEpg: ProgressBar
    private lateinit var tvOsdNextProgram: TextView
    private lateinit var btnOsdPlayPause: View
    private lateinit var ivOsdPlayPause: ImageView
    private lateinit var tvOsdPlayPause: TextView
    private lateinit var btnOsdAudio: View
    private lateinit var btnOsdSubtitle: View
    private lateinit var btnOsdAspect: View
    private lateinit var tvOsdAspect: TextView
    private lateinit var btnOsdSecure: View
    private lateinit var ivOsdSecure: ImageView
    private lateinit var tvOsdSecure: TextView
    private lateinit var btnOsdBack: View

    private var player: ExoPlayer? = null
    private var channel: ChannelData = ChannelData()
    private var videoWidth = 0
    private var videoHeight = 0
    private var widevineSecurityLevel = ""

    private var epgState: ChannelEpgState? = null
    private var epgFetchJob: Job? = null
    private var lastEpgFetchMs = 0L

    private val epgClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private var currentResizeModeIndex = 0
    private val aspectOptions = listOf(
        KuolaConfig.ASPECT_FIT to "FIT",
        KuolaConfig.ASPECT_FILL to "PENUH",
        KuolaConfig.ASPECT_ZOOM to "ZOOM"
    )

    private val handler = Handler(Looper.getMainLooper())
    private val clockFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private val hideOsdRunnable = Runnable {
        if (player?.isPlaying == true) {
            osdLayout.visibility = View.GONE
        }
    }

    private val progressUpdater = object : Runnable {
        override fun run() {
            updateClockAndEpgProgress()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyFlagSecure(KuolaConfig.isFlagSecureEnabled(this))
        setContentView(R.layout.activity_player)
        hideSystemBars()

        channel = extractChannelData() ?: run {
            Toast.makeText(this, "Saluran tidak ditemukan.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        bindViews()
        applyOsdSafeMargins()

        val savedAspect = KuolaConfig.getDefaultAspectRatio(this)
        currentResizeModeIndex = when (savedAspect) {
            KuolaConfig.ASPECT_FILL,
            KuolaConfig.ASPECT_16_9 -> 1
            KuolaConfig.ASPECT_ZOOM -> 2
            else -> 0
        }

        applyCurrentAspectRatio()
        updateAspectLabel()
        populateChannelOsd()
        loadWidevineLevelIfNeeded()
        fetchChannelEpg()
        setupOsdControls()
        setupBackNavigation()

        // Muncul otomatis 4 detik saat saluran mulai diputar
        showOsdTemporarily()
    }

    private fun extractChannelData(): ChannelData? {
        val serializable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra(KuolaConfig.EXTRA_CHANNEL_DATA, ChannelData::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getSerializableExtra(KuolaConfig.EXTRA_CHANNEL_DATA) as? ChannelData
        }
        if (serializable != null) return serializable

        val rawJson = intent.getStringExtra(KuolaConfig.EXTRA_CHANNEL_JSON) ?: return null
        return ChannelData.fromJson(rawJson)
    }

    private fun resolveEpgChannelId(): String {
        val rawJson = intent.getStringExtra(KuolaConfig.EXTRA_CHANNEL_JSON)
        if (!rawJson.isNullOrBlank()) {
            try {
                val obj = JSONObject(rawJson)
                val jsonId = obj.optString("epg_id", "")
                    .ifBlank { obj.optString("channel_id", "") }
                    .ifBlank { obj.optString("id", "") }
                if (jsonId.isNotBlank() && jsonId != "0") {
                    return jsonId
                }
            } catch (_: Exception) {
            }
        }
        return when {
            channel.id > 0 -> channel.id.toString()
            channel.number > 0 -> channel.number.toString()
            else -> ""
        }
    }

    private fun bindViews() {
        playerView = findViewById(R.id.player_view)
        bufferingLayout = findViewById(R.id.layout_player_buffering)
        osdLayout = findViewById(R.id.layout_player_osd)
        osdInfoProgramBox = findViewById(R.id.osd_info_program_box)
        tvOsdClock = findViewById(R.id.tv_osd_clock)
        ivOsdLogo = findViewById(R.id.iv_osd_channel_logo)
        tvOsdChannelTitle = findViewById(R.id.tv_osd_channel_title)
        tvOsdVipBadge = findViewById(R.id.tv_osd_vip_badge)
        tvOsdTechBadge = findViewById(R.id.tv_osd_tech_badge)
        tvOsdActiveProgram = findViewById(R.id.tv_osd_active_program)
        progressOsdEpg = findViewById(R.id.progress_osd_epg)
        tvOsdNextProgram = findViewById(R.id.tv_osd_next_program)
        btnOsdPlayPause = findViewById(R.id.btn_osd_play_pause)
        ivOsdPlayPause = findViewById(R.id.iv_osd_play_pause)
        tvOsdPlayPause = findViewById(R.id.tv_osd_play_pause)
        btnOsdAudio = findViewById(R.id.btn_osd_audio)
        btnOsdSubtitle = findViewById(R.id.btn_osd_subtitle)
        btnOsdAspect = findViewById(R.id.btn_osd_aspect)
        tvOsdAspect = findViewById(R.id.tv_osd_aspect)
        btnOsdSecure = findViewById(R.id.btn_osd_secure)
        ivOsdSecure = findViewById(R.id.iv_osd_secure)
        tvOsdSecure = findViewById(R.id.tv_osd_secure)
        btnOsdBack = findViewById(R.id.btn_osd_back)
    }

    private fun applyOsdSafeMargins() {
        val density = resources.displayMetrics.density
        val extraOverscan = KuolaConfig.isOverscanExtraEnabled(this)
        val baseHoriz = ((if (extraOverscan) 36f else 24f) * density).toInt()
        val baseBottom = ((if (extraOverscan) 24f else 16f) * density).toInt()

        fun updateBoxMargins(cutLeft: Int, cutRight: Int, cutBottom: Int) {
            val lp = osdInfoProgramBox.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            lp.leftMargin = baseHoriz + cutLeft
            lp.rightMargin = baseHoriz + cutRight
            lp.bottomMargin = baseBottom + cutBottom
            osdInfoProgramBox.layoutParams = lp
        }

        updateBoxMargins(0, 0, 0)
        ViewCompat.setOnApplyWindowInsetsListener(osdLayout) { _, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            updateBoxMargins(cutout.left, cutout.right, cutout.bottom)
            insets
        }
    }

    private fun populateChannelOsd() {
        val chNum = if (channel.number > 0) channel.number else channel.id
        val chFormatted = if (chNum > 0) String.format(Locale.US, "ch.%02d", chNum) else ""
        tvOsdChannelTitle.text = if (chFormatted.isNotEmpty()) {
            "${channel.name} | $chFormatted"
        } else {
            channel.name
        }
        tvOsdVipBadge.visibility = if (channel.isVip) View.VISIBLE else View.GONE

        tvOsdClock.text = clockFormat.format(Date())
        updateTechBadgeText()
        renderEpgLoadingState()

        if (channel.logo.isNotBlank()) {
            ivOsdLogo.load(channel.logo) {
                crossfade(true)
                placeholder(R.drawable.kuola_logo_emblem)
                error(R.drawable.kuola_logo_emblem)
            }
        } else {
            ivOsdLogo.setImageResource(R.drawable.kuola_logo_emblem)
        }

        updateSecureToggleLabel()
        updateAspectLabel()
    }

    private fun loadWidevineLevelIfNeeded() {
        if (!channel.drmType.equals("widevine", ignoreCase = true)) {
            widevineSecurityLevel = ""
            updateTechBadgeText()
            return
        }
        lifecycleScope.launch {
            val level = withContext(Dispatchers.IO) {
                DeviceInfoHelper.getWidevineSecurityLevel()
            }
            widevineSecurityLevel = when {
                level.contains("L1", ignoreCase = true) -> "L1"
                level.contains("L3", ignoreCase = true) -> "L3"
                else -> ""
            }
            updateTechBadgeText()
        }
    }

    private fun updateTechBadgeText() {
        val resolutionLabel = when {
            videoHeight > 0 -> "${videoHeight}p"
            videoWidth > 0 -> "${videoWidth}w"
            else -> "AUTO"
        }
        val streamLabel = channel.streamType.ifBlank { "HLS" }.uppercase(Locale.US)
        val drmLabel = when (channel.drmType.lowercase(Locale.US).trim()) {
            "clearkey" -> "CLEARKEY"
            "widevine" -> if (widevineSecurityLevel.isNotEmpty()) {
                "WIDEVINE $widevineSecurityLevel"
            } else {
                "WIDEVINE"
            }
            "playready" -> "PLAYREADY"
            "none", "" -> "FTA"
            else -> channel.drmType.uppercase(Locale.US)
        }
        tvOsdTechBadge.text = "$resolutionLabel • $streamLabel • $drmLabel"
    }

    private fun fetchChannelEpg() {
        val channelId = resolveEpgChannelId()
        if (channelId.isBlank()) {
            epgState = ChannelEpgState(hasEpg = false)
            renderEpgUnavailable()
            return
        }

        lastEpgFetchMs = System.currentTimeMillis()
        epgFetchJob?.cancel()
        epgFetchJob = lifecycleScope.launch {
            val fetched = withContext(Dispatchers.IO) {
                requestEpgFromWorker(channelId)
            }
            epgState = fetched ?: ChannelEpgState(hasEpg = false)
            updateClockAndEpgProgress()
        }
    }

    private fun requestEpgFromWorker(channelId: String): ChannelEpgState? {
        val url = "${KuolaConfig.API_BASE_URL}?action=get_epg&channel_id=${Uri.encode(channelId)}"
        return try {
            val request = Request.Builder()
                .url(url)
                .header(KuolaConfig.HEADER_APP_KEY, KuolaConfig.HEADER_APP_VALUE)
                .header("User-Agent", "Android" + KuolaConfig.USER_AGENT_SUFFIX)
                .get()
                .build()

            epgClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                parseEpgResponse(body)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseEpgResponse(rawJson: String): ChannelEpgState? {
        return try {
            val root = JSONObject(rawJson)
            val container = when {
                root.has("has_epg") -> root
                root.optJSONObject("data")?.has("has_epg") == true -> root.getJSONObject("data")
                root.optJSONObject("epg")?.has("has_epg") == true -> root.getJSONObject("epg")
                else -> root
            }

            val hasEpg = container.optBoolean("has_epg", false)
            if (!hasEpg) {
                return ChannelEpgState(hasEpg = false)
            }

            val currentObj = container.optJSONObject("current")
            val currentItem = parseProgramItem(currentObj)
            if (currentItem == null) {
                return ChannelEpgState(hasEpg = false)
            }

            val nextItem = parseProgramItem(container.optJSONObject("next"))
            ChannelEpgState(
                hasEpg = true,
                current = currentItem,
                next = nextItem
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parseProgramItem(obj: JSONObject?): EpgProgramItem? {
        if (obj == null) return null
        val title = obj.optString("title", "").trim()
        if (title.isBlank()) return null

        val startMs = normalizeEpochMs(parseTimestampValue(obj, "start_ts"))
        val stopMs = normalizeEpochMs(parseTimestampValue(obj, "stop_ts"))
        return EpgProgramItem(
            title = title,
            startMs = startMs,
            stopMs = stopMs
        )
    }

    private fun parseTimestampValue(obj: JSONObject, key: String): Long {
        if (!obj.has(key) || obj.isNull(key)) return 0L
        val raw = obj.opt(key)
        return when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull() ?: 0L
            else -> 0L
        }
    }

    private fun normalizeEpochMs(ts: Long): Long {
        if (ts <= 0L) return 0L
        return if (ts < 100_000_000_000L) ts * 1000L else ts
    }

    private fun renderEpgLoadingState() {
        tvOsdActiveProgram.text = "Memuat jadwal EPG..."
        applyProgramRowBackground(isActiveEpg = false)
        progressOsdEpg.visibility = View.GONE
        tvOsdNextProgram.visibility = View.GONE
    }

    private fun renderEpgUnavailable() {
        tvOsdActiveProgram.text = "Jadwal EPG tidak tersedia untuk saluran ini"
        applyProgramRowBackground(isActiveEpg = false)
        progressOsdEpg.visibility = View.GONE
        tvOsdNextProgram.visibility = View.GONE
    }

    private fun applyProgramRowBackground(isActiveEpg: Boolean) {
        val density = resources.displayMetrics.density
        val bgColor = if (isActiveEpg) 0xFF0284C7.toInt() else 0xFF1E293B.toInt()
        tvOsdActiveProgram.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 6f * density
            setColor(bgColor)
        }
    }

    private fun setupOsdControls() {
        playerView.setOnClickListener {
            toggleOsd()
        }

        btnOsdBack.setOnClickListener {
            finish()
        }

        btnOsdPlayPause.setOnClickListener {
            togglePlayPause()
            showOsdTemporarily()
        }

        btnOsdAudio.setOnClickListener {
            showTrackSelectorDialog(C.TRACK_TYPE_AUDIO, "Pilih Trek Audio")
            showOsdTemporarily()
        }

        btnOsdSubtitle.setOnClickListener {
            showTrackSelectorDialog(C.TRACK_TYPE_TEXT, "Pilih Subtitle")
            showOsdTemporarily()
        }

        btnOsdAspect.setOnClickListener {
            currentResizeModeIndex = (currentResizeModeIndex + 1) % aspectOptions.size
            val selectedMode = aspectOptions[currentResizeModeIndex]
            KuolaConfig.setDefaultAspectRatio(this, selectedMode.first)
            applyCurrentAspectRatio()
            updateAspectLabel()
            Toast.makeText(this, "Layar: ${selectedMode.second}", Toast.LENGTH_SHORT).show()
            showOsdTemporarily()
        }

        btnOsdSecure.setOnClickListener {
            val next = !KuolaConfig.isFlagSecureEnabled(this)
            KuolaConfig.setFlagSecureEnabled(this, next)
            applyFlagSecure(next)
            updateSecureToggleLabel()
            Toast.makeText(
                this,
                if (next) "Anti-Rekam (FLAG_SECURE) AKTIF" else "Anti-Rekam NONAKTIF",
                Toast.LENGTH_SHORT
            ).show()
            showOsdTemporarily()
        }
    }

    private fun initializePlayer() {
        if (player != null) return

        val dataSourceFactory = DrmHelper.buildHttpDataSourceFactory(channel.headers)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        if (DrmHelper.isInlineClearKey(channel)) {
            DrmHelper.buildInlineClearKeySessionManagerProvider(channel.drmLicenseUrl)?.let {
                mediaSourceFactory.setDrmSessionManagerProvider(it)
            }
        }

        val hwEnabled = KuolaConfig.isHardwareDecoderEnabled(this)
        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(
                if (hwEnabled) {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                } else {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                }
            )

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()

        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                bufferingLayout.visibility =
                    if (playbackState == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
                updatePlayPauseUi(exoPlayer.isPlaying)
                updateClockAndEpgProgress()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayPauseUi(isPlaying)
                if (isPlaying) {
                    scheduleOsdHide()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                    updateTechBadgeText()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                bufferingLayout.visibility = View.GONE
                showOsdTemporarily()
                Toast.makeText(
                    this@PlayerActivity,
                    "Gagal memutar stream: ${error.errorCodeName}",
                    Toast.LENGTH_LONG
                ).show()
            }
        })

        playerView.player = exoPlayer
        applyCurrentAspectRatio()
        exoPlayer.setMediaItem(DrmHelper.buildMediaItem(channel))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        player = exoPlayer
    }

    private fun releasePlayer() {
        player?.let {
            it.release()
            player = null
        }
        playerView.player = null
    }

    private fun togglePlayPause() {
        val p = player ?: return
        if (p.isPlaying) {
            p.pause()
        } else {
            p.play()
        }
    }

    private fun updatePlayPauseUi(isPlaying: Boolean) {
        ivOsdPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        tvOsdPlayPause.text = if (isPlaying) "Jeda" else "Putar"
    }

    private fun applyCurrentAspectRatio() {
        val resizeMode = when (aspectOptions[currentResizeModeIndex].first) {
            KuolaConfig.ASPECT_FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            KuolaConfig.ASPECT_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        playerView.resizeMode = resizeMode
        playerView.requestLayout()
    }

    private fun updateAspectLabel() {
        tvOsdAspect.text = aspectOptions[currentResizeModeIndex].second
    }

    private fun updateSecureToggleLabel() {
        val active = KuolaConfig.isFlagSecureEnabled(this)
        tvOsdSecure.text = if (active) "Aman: ON" else "Aman"
        ivOsdSecure.setColorFilter(
            getColor(if (active) R.color.kuola_cyan else R.color.white)
        )
    }

    private fun applyFlagSecure(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun showTrackSelectorDialog(trackType: @C.TrackType Int, title: String) {
        val p = player ?: return
        val tracks = p.currentTracks
        val trackGroups = mutableListOf<Tracks.Group>()
        val labels = mutableListOf<String>()
        val trackIndices = mutableListOf<Int>()
        var checkedIndex = -1

        if (trackType == C.TRACK_TYPE_TEXT) {
            labels.add("Matikan Subtitle")
            trackIndices.add(-1)
            val textDisabled =
                p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            if (textDisabled) checkedIndex = 0
        }

        for (group in tracks.groups) {
            if (group.type == trackType) {
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    val format = group.getTrackFormat(i)
                    val lang = format.language?.uppercase() ?: "UND"
                    val label = format.label ?: when (trackType) {
                        C.TRACK_TYPE_AUDIO -> "Audio $lang (${format.channelCount}ch)"
                        else -> "Subtitle $lang"
                    }
                    if (group.isTrackSelected(i) && checkedIndex == -1) {
                        checkedIndex = labels.size
                    }
                    labels.add("$label [$lang]")
                    trackGroups.add(group)
                    trackIndices.add(i)
                }
            }
        }

        if (labels.isEmpty() || (trackType == C.TRACK_TYPE_TEXT && labels.size == 1)) {
            Toast.makeText(this, "Tidak ada pilihan trek tersedia.", Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), checkedIndex) { dialog, which ->
                val paramsBuilder = p.trackSelectionParameters.buildUpon()
                if (trackType == C.TRACK_TYPE_TEXT && trackIndices[which] == -1) {
                    paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                } else {
                    val groupOffset = if (trackType == C.TRACK_TYPE_TEXT) which - 1 else which
                    val selectedGroup = trackGroups[groupOffset]
                    val selectedTrackIndex = trackIndices[which]
                    paramsBuilder.setTrackTypeDisabled(trackType, false)
                    paramsBuilder.setOverrideForType(
                        TrackSelectionOverride(selectedGroup.mediaTrackGroup, selectedTrackIndex)
                    )
                }
                p.trackSelectionParameters = paramsBuilder.build()
                dialog.dismiss()
                hideSystemBars()
            }
            .setNegativeButton("Batal") { dialog, _ ->
                dialog.dismiss()
                hideSystemBars()
            }
            .show()
    }

    private fun updateClockAndEpgProgress() {
        val nowMs = System.currentTimeMillis()
        tvOsdClock.text = clockFormat.format(Date(nowMs))

        val state = epgState ?: return
        if (!state.hasEpg || state.current == null) {
            renderEpgUnavailable()
            return
        }

        val current = state.current
        if (current.stopMs > 0L && nowMs >= current.stopMs && nowMs - lastEpgFetchMs > 30_000L) {
            fetchChannelEpg()
        }

        val timeWindow = if (current.startMs > 0L && current.stopMs > current.startMs) {
            "${clockFormat.format(Date(current.startMs))} - ${clockFormat.format(Date(current.stopMs))}"
        } else {
            ""
        }

        tvOsdActiveProgram.text = if (timeWindow.isNotEmpty()) {
            "$timeWindow • ${current.title}"
        } else {
            current.title
        }
        applyProgramRowBackground(isActiveEpg = true)

        if (current.startMs > 0L && current.stopMs > current.startMs) {
            val total = (current.stopMs - current.startMs).toDouble()
            val elapsed = (nowMs - current.startMs).toDouble()
            val ratio = (elapsed / total).coerceIn(0.0, 1.0)
            progressOsdEpg.visibility = View.VISIBLE
            progressOsdEpg.progress = (ratio * 1000.0).toInt()
        } else {
            progressOsdEpg.visibility = View.GONE
        }

        val next = state.next
        if (next != null && next.title.isNotBlank()) {
            val nextTime = if (next.startMs > 0L && next.stopMs > next.startMs) {
                " (${clockFormat.format(Date(next.startMs))} - ${clockFormat.format(Date(next.stopMs))})"
            } else {
                ""
            }
            tvOsdNextProgram.visibility = View.VISIBLE
            tvOsdNextProgram.text = "Berikutnya$nextTime: ${next.title}"
        } else {
            tvOsdNextProgram.visibility = View.GONE
        }
    }

    private fun toggleOsd() {
        if (osdLayout.visibility == View.VISIBLE) {
            osdLayout.visibility = View.GONE
            handler.removeCallbacks(hideOsdRunnable)
        } else {
            showOsdTemporarily()
        }
    }

    private fun showOsdTemporarily() {
        updateClockAndEpgProgress()
        osdLayout.visibility = View.VISIBLE
        if (!btnOsdPlayPause.hasFocus() &&
            !btnOsdAudio.hasFocus() &&
            !btnOsdSubtitle.hasFocus() &&
            !btnOsdAspect.hasFocus() &&
            !btnOsdSecure.hasFocus() &&
            !btnOsdBack.hasFocus()
        ) {
            btnOsdPlayPause.requestFocus()
        }
        scheduleOsdHide()
    }

    private fun scheduleOsdHide() {
        handler.removeCallbacks(hideOsdRunnable)
        handler.postDelayed(hideOsdRunnable, 4000L)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (osdLayout.visibility == View.VISIBLE) {
                    osdLayout.visibility = View.GONE
                    handler.removeCallbacks(hideOsdRunnable)
                } else {
                    finish()
                }
            }
        })
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_INFO -> {
                    toggleOsd()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (osdLayout.visibility != View.VISIBLE) {
                        showOsdTemporarily()
                        return true
                    } else {
                        scheduleOsdHide()
                    }
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    togglePlayPause()
                    showOsdTemporarily()
                    return true
                }
                KeyEvent.KEYCODE_CHANNEL_UP,
                KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    showOsdTemporarily()
                    Toast.makeText(
                        this,
                        "Tekan BACK untuk memilih saluran lain di IPTV Manager",
                        Toast.LENGTH_SHORT
                    ).show()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (osdLayout.visibility != View.VISIBLE) {
                        showOsdTemporarily()
                        return true
                    } else {
                        scheduleOsdHide()
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        initializePlayer()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        handler.post(progressUpdater)
    }

    override fun onPause() {
        handler.removeCallbacks(progressUpdater)
        handler.removeCallbacks(hideOsdRunnable)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        epgFetchJob?.cancel()
        releasePlayer()
    }
}
