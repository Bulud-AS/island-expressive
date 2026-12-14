package jp.bulud.island

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.*
import android.media.audiofx.Visualizer
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

internal const val HideOnLockScreenPreference = "hide_on_lock_screen"

class IslandService : Service() {
    companion object {
        private const val OverlayRequested = "overlay_requested"
        internal fun overlayRequested(context: Context): Boolean =
            context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean(OverlayRequested, false)
        internal fun restoreIfRequested(context: Context) {
            if (!overlayRequested(context) || IslandBus.state.value.overlay || !Settings.canDrawOverlays(context)) return
            runCatching { context.startForegroundService(Intent(context, IslandService::class.java)) }
                .onFailure { Log.w("IslandService", "Could not restore overlay", it) }
        }
        internal var current: IslandService? = null
            private set
        const val START = "island.START"
        const val STOP = "island.STOP"
        const val PLAY = "island.PLAY"
        const val DEMO = "island.DEMO"
        const val TEST = "island.TEST"
        const val TOGGLE = "island.TOGGLE"
        const val PREVIOUS = "island.PREVIOUS"
        const val NEXT = "island.NEXT"
        const val CAPTURE = "island.CAPTURE"
        const val STOP_CAPTURE = "island.STOP_CAPTURE"
        const val EXTERNAL = "island.EXTERNAL"
        const val POSITION = "island.POSITION"
        const val SEEK = "island.SEEK"
        const val BACK_TEN = "island.BACK_TEN"
        const val FORWARD_TEN = "island.FORWARD_TEN"
        const val RESUME_PAYMENT = "island.RESUME_PAYMENT"
        fun send(context: Context, action: String) { context.startForegroundService(Intent(context, IslandService::class.java).setAction(action)) }
    }
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mediaCommands = Mutex()
    private var externalSeek: Job? = null
    private var lastMediaControl = "none"
    private var overlay: IslandOverlay? = null
    private var applyingDisplay = false
    private val applyLatestDisplay = Runnable { refreshDisplay(IslandBus.state.value) }
    private lateinit var statusBar: StatusBarControl
    private var player: MediaPlayer? = null
    private val visualizerLock = Any()
    private var visualizer: Visualizer? = null
    private var fftJob: Job? = null
    @Volatile private var visualizerUsesRms = false
    @Volatile private var visualizerVolumeDb = 0f
    @Volatile private var visualizerSoftwareVolume = true
    @Volatile private var visualizerEstimatedSpeakerCurve = false
    @Volatile private var visualizerRmsMb: Int? = null
    @Volatile private var visualizerRmsStatus = Visualizer.SUCCESS
    @Volatile private var visualizerFallbackReason = "none"
    @Volatile private var spectrumAnalysisAllowed = true
    @Volatile private var screenInteractive = true
    private val captureLock = Any()
    private var projection: MediaProjection? = null
    private var activeProjectionCallback: MediaProjection.Callback? = null
    private var record: AudioRecord? = null
    private var recordReleased = AtomicBoolean(true)
    private val capturing = AtomicBoolean(false)
    private var captureThread: Thread? = null
    @Volatile private var captureGeneration = 0L
    private var focus: AudioFocusRequest? = null
    private var localSession: android.media.session.MediaSession? = null
    private var lastGlobalAttempt = 0L
    private var visualizerRevision = -1L
    @Volatile private var visualizerGeneration = 0L
    private val refreshAudioRoute = Runnable {
        val state = IslandBus.state.value
        if (state.playing && !capturing.get() && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            if (state.local) player?.let { attachVisualizer(it.audioSessionId) }
            else { visualizerRevision = state.mediaRevision; lastGlobalAttempt = SystemClock.elapsedRealtime(); attachVisualizer(0) }
        }
    }
    private val bluetoothConnections = BluetoothConnections(this, scope) {
        isScreenReady() && DisplayPolicy.enabled(IslandBus.state.value)
    }
    private val audioDevices = object : AudioDeviceCallback() {
        private fun changed(devices: Array<out AudioDeviceInfo>) {
            if (devices.any { it.isSink }) {
                scope.launch(Dispatchers.IO) { refreshSpectrumVolume() }
                main.removeCallbacks(refreshAudioRoute); main.postDelayed(refreshAudioRoute, 250)
            }
        }
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            bluetoothConnections.audioAdded(addedDevices, reportConnections = true)
            changed(addedDevices)
        }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            bluetoothConnections.audioRemoved(removedDevices)
            changed(removedDevices)
        }
    }
    private val noisy = object : BroadcastReceiver() { override fun onReceive(context: Context?, intent: Intent?) { if (player?.isPlaying == true) toggle() } }
    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) == AudioManager.STREAM_MUSIC) {
                scope.launch(Dispatchers.IO) { refreshSpectrumVolume() }
            }
        }
    }
    private var batteryInitialized = false
    private var lastCharging = false
    private var batteryVoltageMillivolts = 0
    @Volatile private var maxChargingWatts: Double? = null
    private var chargingBannerJob: Job? = null
    private var callScreenReady = false
    private var hideOnLockScreen = false
    private var languageTags = ""
    private fun localizedText(id: Int, vararg args: Any) = IslandLanguage.text(this, id, *args)
    private fun isScreenReady(): Boolean =
        getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun updateCallScreenReady() {
        screenInteractive = getSystemService(PowerManager::class.java).isInteractive
        callScreenReady = isScreenReady()
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action
            screenInteractive = action != Intent.ACTION_SCREEN_OFF &&
                getSystemService(PowerManager::class.java).isInteractive
            callScreenReady = action != Intent.ACTION_SCREEN_OFF && isScreenReady()
            val state = IslandBus.state.value
            if (!callScreenReady && state.bluetoothNotice != null) {
                IslandBus.update { it.copy(bluetoothNotice = null) }
            } else if (callScreenReady) {
                bluetoothConnections.onScreenReady()
            }
            if ((action == Intent.ACTION_SCREEN_OFF || !callScreenReady) &&
                state.nfc?.isWalletPurchase == true
            ) {
                IslandBus.update { if (it.nfc?.isWalletPurchase == true) it.copy(nfc = null) else it }
            }
            if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                MusicListener.ensureConnected(this@IslandService)
                if (action == Intent.ACTION_USER_PRESENT && !StatusBarControl.hasMediaBridge &&
                    state.sourcePackage == MusicListener.AppleMusicPackage) LocalAdb.autoConnect(this@IslandService)
            }
            refreshDisplay(IslandBus.state.value)
        }
    }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            if (intent.action == Intent.ACTION_POWER_DISCONNECTED) {
                lastCharging = false
                maxChargingWatts = null
                chargingBannerJob?.cancel()
                IslandBus.update { it.copy(charging = false, chargingBanner = null) }
                return
            }
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            batteryVoltageMillivolts = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
            val negotiatedWatts = batteryMaxChargingWatts(
                intent.getIntExtra("max_charging_current", -1),
                intent.getIntExtra("max_charging_voltage", -1),
            )
            val isCharging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || (status == BatteryManager.BATTERY_STATUS_FULL && plugged != 0)
            maxChargingWatts = if (isCharging) negotiatedWatts else null
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val percent = if (level >= 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else IslandBus.state.value.batteryLevel
            if (!batteryInitialized) {
                batteryInitialized = true
                lastCharging = isCharging
                IslandBus.update { it.copy(charging = isCharging, batteryLevel = percent) }
                return
            }
            val startedCharging = !lastCharging && isCharging
            lastCharging = isCharging
            if (!isCharging) {
                chargingBannerJob?.cancel()
                IslandBus.update { it.copy(charging = false, chargingBanner = null, batteryLevel = percent) }
            } else if (startedCharging) {
                startChargingBanner(percent)
            } else {
                IslandBus.update { state ->
                    val updatedBanner = if (negotiatedWatts != null && negotiatedWatts > 0.0) {
                        state.chargingBanner?.copy(watts = negotiatedWatts)
                    } else {
                        state.chargingBanner
                    }
                    state.copy(charging = true, batteryLevel = percent, chargingBanner = updatedBanner)
                }
            }
        }
    }

    private fun startChargingBanner(percent: Int) {
        chargingBannerJob?.cancel()
        val banner = ChargingBanner()
        IslandBus.update { state ->
            state.copy(
                charging = true,
                batteryLevel = percent,
                chargingBanner = banner.takeUnless { state.call?.phase == CallPhase.Ringing },
            )
        }
        if (IslandBus.state.value.chargingBanner != banner) return
        chargingBannerJob = scope.launch {
            runChargingSequence(sampleBattery = true) { change ->
                IslandBus.update { state ->
                    val active = state.chargingBanner
                    if (active?.startedAtNanos == banner.startedAtNanos) state.copy(chargingBanner = change(active))
                    else state
                }
            }
        }
    }

    private suspend fun runChargingSequence(
        sampleBattery: Boolean = false,
        update: ((ChargingBanner) -> ChargingBanner?) -> Unit,
    ) = coroutineScope {
        val sampling = if (sampleBattery) launch {
            // Wait 1.5s for USB PD negotiation and fuel gauge to settle before displaying max wattage.
            delay(ChargingPercentMillis)
            while (isActive) {
                val maxWatts = maxChargingWatts
                val watts = if (maxWatts != null && maxWatts > 0.0) {
                    maxWatts
                } else {
                    val voltage = batteryVoltageMillivolts
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val current = getSystemService(BatteryManager::class.java)
                                .getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                            batteryChargingWatts(current, voltage)
                        }.getOrNull()
                    }
                }
                if (watts != null && watts > 0.0) {
                    update { it.copy(watts = watts) }
                }
                delay(450L)
            }
        } else null
        delay(ChargingPercentMillis)
        update { it.copy(showWatts = true) }
        delay(ChargingPowerMillis)
        sampling?.cancel()
        update { null }
    }

    private val liveTools by lazy { LiveTools(this) }
    override fun onCreate() {
        super.onCreate()
        liveTools.start()
        current = this
        SpectrumPreferences.bind(this)
        AlbumFramePreferences.bind(this)
        PaymentBackgroundPreferences.bind(this)
        FontStylePreferences.bind(this)
        IslandMotionPreferences.bind(this)
        PerformancePreferences.bind(this)
        LyricsPreferences.bind(this)
        LyricsRepository.bind(this)
        IslandPanelPreferences.bind(this)
        MusicListener.ensureConnected(this)
        val audio = getSystemService(AudioManager::class.java)
        bluetoothConnections.audioAdded(audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS), reportConnections = false)
        audio.registerAudioDeviceCallback(audioDevices, main)
        bluetoothConnections.register()
        statusBar = StatusBarControl(this)
        updateCallScreenReady()
        hideOnLockScreen = getSharedPreferences("island", MODE_PRIVATE).getBoolean(HideOnLockScreenPreference, false)
        languageTags = resources.configuration.locales.toLanguageTags()
        LocalAdb.autoConnect(this)
        updateNotificationChannel()
        foreground()
        val batteryFilter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
            registerReceiver(volumeReceiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), RECEIVER_EXPORTED)
            registerReceiver(batteryReceiver, batteryFilter, RECEIVER_EXPORTED)
            registerReceiver(screenReceiver, screenFilter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            registerReceiver(volumeReceiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"))
            registerReceiver(batteryReceiver, batteryFilter)
            registerReceiver(screenReceiver, screenFilter)
        }
        scope.launch {
            IslandBus.state.collect { state ->
                refreshDisplay(state)
            }
        }
        scope.launch {
            var lyricLoad: Job? = null
            combine(
                IslandBus.state.map { it.lyricsRequest() }.distinctUntilChanged(),
                LyricsPreferences.enabled,
            ) { track, enabled ->
                if (enabled) track else null
            }.distinctUntilChanged().collect { track ->
                // Do not wait for a blocking HTTP read for the previous song to unwind.
                lyricLoad?.cancel()
                if (track == null) {
                    LyricsRepository.clearCurrent()
                } else {
                    lyricLoad = launch {
                        LyricsRepository.loadForTrack(track)
                    }
                }
            }
        }
        scope.launch { IslandBus.collapseRequests.collect { overlay?.collapse(it.reason, it.time) } }
        scope.launch {
            IslandBus.state.map { it.nfc }.distinctUntilChanged().collectLatest { notice ->
                if (notice != null) {
                    delay((notice.expiresAtMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                    IslandBus.update { if (it.nfc == notice) it.copy(nfc = null) else it }
                }
            }
        }
        scope.launch {
            IslandBus.state.map { it.bluetoothNotice }.distinctUntilChanged().collectLatest { notice ->
                if (notice == null) return@collectLatest
                delay((notice.expiresAtMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                IslandBus.update { if (it.bluetoothNotice == notice) it.copy(bluetoothNotice = null) else it }
            }
        }
        scope.launch {
            IslandBus.state.collect { state ->
                if (state.bluetoothNotice != null && (state.nfc != null ||
                        state.call?.phase == CallPhase.Ringing ||
                        state.preview?.call?.phase == CallPhase.Ringing)
                ) {
                    IslandBus.update { if (it.bluetoothNotice == state.bluetoothNotice) it.copy(bluetoothNotice = null) else it }
                }
            }
        }
        scope.launch {
            IslandBus.state.map { it.call?.visibleUntilMs to it.preview?.call?.visibleUntilMs }
                .distinctUntilChanged().collectLatest { (liveEnd, demoEnd) ->
                    for (expiry in listOfNotNull(liveEnd, demoEnd).distinct().sorted()) {
                        delay((expiry - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                        IslandBus.update { state ->
                            val live = state.call?.takeUnless { it.visibleUntilMs == expiry }
                            val demo = state.preview?.let { preview ->
                                preview.copy(call = preview.call?.takeUnless { it.visibleUntilMs == expiry }).activeOrNull()
                            }
                            state.copy(call = live, preview = demo)
                        }
                    }
                }
        }
        scope.launch {
            IslandBus.state.map { it.preview?.charging?.startedAtNanos }.distinctUntilChanged().collectLatest { charge ->
                if (charge != null) {
                    runChargingSequence { change ->
                        IslandBus.update { state ->
                            val preview = state.preview ?: return@update state
                            val active = preview.charging
                            if (active?.startedAtNanos == charge) {
                                state.copy(preview = preview.copy(charging = change(active)).activeOrNull())
                            } else state
                        }
                    }
                }
            }
        }
        scope.launch {
            IslandBus.state.map { it.preview?.music?.playing == true }.distinctUntilChanged().collectLatest { musicPlaying ->
                if (musicPlaying) {
                    var previous = SystemClock.elapsedRealtime()
                    while (isActive) {
                        delay(50L)
                        val now = SystemClock.elapsedRealtime()
                        IslandBus.update { state ->
                            val preview = state.preview ?: return@update state
                            val sample = preview.music
                            if (sample?.playing == true) state.copy(preview = preview.copy(music = sample.advance(now - previous))) else state
                        }
                        previous = now
                    }
                }
            }
        }
        scope.launch {
            IslandBus.state.map { it.preview?.navigationSimulation?.running == true && it.preview?.navigation != null }
                .distinctUntilChanged().collectLatest { navSimRunning ->
                    if (navSimRunning) {
                        var previous = SystemClock.elapsedRealtime()
                        while (isActive) {
                            delay(NavigationSimulation.TickIntervalMs)
                            val now = SystemClock.elapsedRealtime()
                            val delta = now - previous
                            previous = now
                            IslandBus.update { state ->
                                val preview = state.preview ?: return@update state
                                val sim = preview.navigationSimulation ?: return@update state
                                if (!sim.running || preview.navigation == null) return@update state
                                val nextSim = sim.advance(delta)
                                val nextNav = NavigationSimulationEngine.buildState(
                                    variant = nextSim.variant,
                                    progress = nextSim.progress,
                                    context = this@IslandService,
                                )
                                state.copy(
                                    preview = preview.copy(
                                        navigation = nextNav,
                                        navigationSimulation = nextSim,
                                    ),
                                )
                            }
                        }
                    }
                }
        }
        scope.launch {
            while (isActive) {
                if (visualizer != null && spectrumAnalysisAllowed) withContext(Dispatchers.IO) { refreshSpectrumVolume() }
                val playback = IslandBus.state.value
                MusicListener.ensureConnected(this@IslandService)
                if (hideOnLockScreen && playback.overlay) {
                    // USER_PRESENT can arrive before KeyguardManager reports that the lock screen is gone.
                    val screenReady = isScreenReady()
                    if (callScreenReady != screenReady) {
                        callScreenReady = screenReady
                        if (screenReady) bluetoothConnections.onScreenReady()
                        refreshDisplay(IslandBus.state.value)
                    }
                }
                if (spectrumAnalysisAllowed && playback.overlay && playback.playing && !playback.local && !capturing.get() && (visualizerRevision != playback.mediaRevision || (visualizer == null && SystemClock.elapsedRealtime() - lastGlobalAttempt > 10000)) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    visualizerRevision = playback.mediaRevision
                    lastGlobalAttempt = SystemClock.elapsedRealtime(); IslandBus.silence(); attachVisualizer(0)
                }
                if (IslandBus.state.value.statusBarConnected && SystemClock.elapsedRealtime() - StatusBarControl.heartbeat > 3500) IslandBus.update { it.copy(statusBarConnected = false) }
                if (AccessibilityControl.isSuspendedForPayPay(this@IslandService)) {
                    val suspendedAt = AccessibilityControl.suspendedAtWallMs(this@IslandService)
                    val exited = withContext(Dispatchers.IO) {
                        ForegroundMonitor.detectExitFromPayPay(this@IslandService, suspendedAt)
                    }
                    if (exited != null) {
                        IslandBus.foreground(exited.packageName, exited.uptimeMs)
                        AccessibilityControl.resumeAfterPayPay(this@IslandService)
                        if (!AccessibilityControl.isSuspendedForPayPay(this@IslandService)) foreground()
                    }
                } else if (IslandAccessibilityService.current == null && IslandBus.state.value.overlay) {
                    val transition = withContext(Dispatchers.IO) {
                        ForegroundMonitor.pollForeground(this@IslandService)
                    }
                    if (transition != null) {
                        IslandBus.foreground(transition.packageName, transition.uptimeMs)
                    }
                }
                player?.let { p ->
                    if (IslandBus.state.value.local) runCatching { IslandBus.update { it.copy(position = p.currentPosition.toLong(), duration = p.duration.toLong()) } }
                }
                delay(500)
            }
        }
    }

    private var lastSuspendedNotification = false
    private fun foreground() {
        val suspended = AccessibilityControl.isSuspendedForPayPay(this)
        lastSuspendedNotification = suspended
        var type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        if (player != null) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        if (projection != null) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, javaClass).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, "island").setSmallIcon(jp.bulud.island.R.drawable.ic_notification_island)
            .setContentTitle("Island Expressive")
            .setContentText(if (suspended) localizedText(R.string.paused_for_paypay) else localizedText(R.string.showing_music_tap_settings))
            .setContentIntent(open).setOngoing(true)
        if (suspended) {
            val resume = PendingIntent.getService(this, 2, Intent(this, javaClass).setAction(RESUME_PAYMENT), PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(Notification.Action.Builder(null, localizedText(R.string.resume), resume).build())
        }
        builder.addAction(Notification.Action.Builder(null, localizedText(R.string.end), stop).build())
        startForeground(1, builder.build(), type)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            when (intent?.action) {
                null -> if (overlayRequested(this) && Settings.canDrawOverlays(this)) showOverlay() else stopSelf()
                STOP -> {
                    getSharedPreferences("island", MODE_PRIVATE).edit().putBoolean(OverlayRequested, false).apply()
                    stopSelf()
                    return START_NOT_STICKY
                }
                START -> {
                    if (Settings.canDrawOverlays(this)) {
                        getSharedPreferences("island", MODE_PRIVATE).edit().putBoolean(OverlayRequested, true).apply()
                    }
                    showOverlay()
                }
                POSITION -> { if (IslandBus.state.value.overlay) showOverlay(); overlay?.reposition(); refreshDisplay(IslandBus.state.value) }
                PLAY -> intent.data?.let { play(it) }
                DEMO -> playAsset("orbit.wav", "Orbit", localizedText(R.string.island_studio_original))
                TEST -> playAsset("frequency-check.wav", localizedText(R.string.test_audio_bands), localizedText(R.string.test_audio_frequencies))
                TOGGLE, SEEK, BACK_TEN, FORWARD_TEN, PREVIOUS, NEXT ->
                    controlMedia(intent.action.orEmpty(), intent.getLongExtra("position", 0L))
                EXTERNAL -> { releasePlayer(); IslandBus.update { it.copy(local = false, playing = false, title = localizedText(R.string.waiting_for_music), localizedTrackTitle = "", artist = localizedText(R.string.play_music_in_an_app), artwork = null, duration = 0, position = 0, canSeek = false, canSkipPrevious = false, canSkipNext = false) } }
                RESUME_PAYMENT -> {
                    IslandBus.foreground(packageName)
                    AccessibilityControl.resumeAfterPayPay(this)
                    foreground()
                }
                STOP_CAPTURE -> stopCapture()
                CAPTURE -> {
                    @Suppress("DEPRECATION") val data = intent.getParcelableExtra<Intent>("projection")
                    if (data != null) startCapture(intent.getIntExtra("code", Activity.RESULT_CANCELED), data)
                }
            }
        } catch (e: Exception) {
            if (intent?.action == CAPTURE) stopCapture()
            IslandBus.update { it.copy(message = localizedText(R.string.operation_failed, e.localizedMessage ?: localizedText(R.string.check_settings))) }
        }
        return if (IslandBus.state.value.overlay && overlayRequested(this)) START_STICKY else START_NOT_STICKY
    }

    private fun showOverlay() {
        if (!Settings.canDrawOverlays(this)) { IslandBus.update { it.copy(message = localizedText(R.string.grant_draw_over_other_apps)) }; return }
        IslandBus.update { it.copy(overlay = true, message = "") }
        refreshDisplay(IslandBus.state.value)
    }
    private fun ensureOverlay() {
        val accessibility = IslandAccessibilityService.current
        val type = if (accessibility != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        if (overlay?.windowType != type) removeOverlay()
        if (overlay != null) return
        if (accessibility != null) {
            try {
                overlay = IslandOverlay(accessibility, type)
                return
            } catch (_: WindowManager.BadTokenException) {
                // The accessibility connection may be rotating while this state is rendered.
            }
        }
        if (!Settings.canDrawOverlays(this)) return
        try {
            overlay = IslandOverlay(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        } catch (_: WindowManager.BadTokenException) {
            // Permission or the display can change between checking and adding the window.
        }
    }
    private fun refreshDisplay(state: IslandState) {
        if (applyingDisplay) {
            main.removeCallbacks(applyLatestDisplay)
            main.post(applyLatestDisplay)
            return
        }
        applyingDisplay = true
        try {
            renderDisplay(state)
        } finally {
            applyingDisplay = false
        }
    }

    private fun removeOverlay() {
        val previous = overlay
        overlay = null
        previous?.remove()
    }

    private fun renderDisplay(state: IslandState) {
        if (AccessibilityControl.isSuspendedForPayPay(this) != lastSuspendedNotification) {
            foreground()
        }
        if (!DisplayPolicy.enabled(state) || (hideOnLockScreen && !callScreenReady)) {
            syncAudioAnalysisActive(state, displayState = null, overlayVisible = false)
            removeOverlay()
            statusBar.sync(false)
            return
        }
        val prepared = if (!callScreenReady) state.copy(call = null, live = emptyList(), tools = emptyList()) else state
        val display = prepared.forDisplay()
        val displayState = if (display.nfc != null || display.call?.phase == CallPhase.Ringing) {
            display.copy(bluetoothNotice = null)
        } else display
        val visible = DisplayPolicy.show(displayState)
        syncAudioAnalysisActive(state, displayState = displayState, overlayVisible = visible)
        if (visible) ensureOverlay()
        overlay?.render(displayState, visible)
        syncStatusBar(displayState, visible)
    }

    private fun syncAudioAnalysisActive(state: IslandState, displayState: IslandState?, overlayVisible: Boolean) {
        val musicVisible = displayState != null &&
            displayState.preview?.music == null &&
            IslandFeature.Music in displayState.activeFeatures().regular
        val shouldAnalyze = overlayVisible &&
            screenInteractive &&
            (!hideOnLockScreen || callScreenReady) &&
            (state.playing || state.capture) &&
            musicVisible
        if (shouldAnalyze == spectrumAnalysisAllowed) return
        spectrumAnalysisAllowed = shouldAnalyze
        if (!shouldAnalyze) {
            fftJob?.cancel()
            synchronized(visualizerLock) {
                visualizer?.let { v ->
                    runCatching { if (v.enabled) v.enabled = false }
                }
            }
            IslandBus.silence()
        } else if (state.playing && !capturing.get()) {
            val resumed = synchronized(visualizerLock) {
                val v = visualizer
                if (v != null) {
                    runCatching {
                        if (!v.enabled) v.enabled = true
                        v.enabled
                    }.getOrDefault(false)
                } else false
            }
            if (!resumed && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                main.removeCallbacks(refreshAudioRoute)
                main.post(refreshAudioRoute)
            }
        }
    }
    private fun syncStatusBar(displayState: IslandState, visible: Boolean) {
        val hideAll = displayState.nfc == null &&
            displayState.bluetoothNotice == null &&
            IslandBus.state.value.expanded &&
            overlay?.hasCompanion() != true
        val overlapFlags = if (visible && !hideAll) overlay?.statusBarOverlapFlags() ?: 0 else 0
        statusBar.sync(visible && overlay != null, hideAll = hideAll, overlapFlags = overlapFlags)
    }
    internal fun syncStatusBarForOverlay() {
        val state = IslandBus.state.value
        if (!DisplayPolicy.enabled(state) || (hideOnLockScreen && !callScreenReady)) return
        val prepared = if (!callScreenReady) state.copy(call = null, live = emptyList(), tools = emptyList()) else state
        val display = prepared.forDisplay()
        val displayState = if (display.nfc != null || display.call?.phase == CallPhase.Ringing) {
            display.copy(bluetoothNotice = null)
        } else display
        syncStatusBar(displayState, DisplayPolicy.show(displayState))
    }
    internal fun onTopOverlayConnectionChanged() {
        refreshDisplay(IslandBus.state.value)
    }
    internal fun onLockScreenPreferenceChanged() {
        hideOnLockScreen = getSharedPreferences("island", MODE_PRIVATE).getBoolean(HideOnLockScreenPreference, false)
        updateCallScreenReady()
        refreshDisplay(IslandBus.state.value)
    }

    internal fun onLanguageChanged() {
        FontStylePreferences.refreshLanguage(this)
        IslandBus.update { old ->
            val preview = old.preview ?: return@update old
            val navDemo = preview.navigation?.takeIf { it.demo }
            val sim = preview.navigationSimulation
            if (navDemo != null) {
                val rebuilt = if (sim != null) {
                    NavigationSimulationEngine.buildState(sim.variant, sim.progress, this)
                } else {
                    NavigationParser.demoState(navDemo.demoVariant, this)
                }
                old.copy(preview = preview.copy(navigation = rebuilt))
            } else old
        }
        removeOverlay()
        updateNotificationChannel()
        foreground()
        refreshDisplay(IslandBus.state.value)
    }

    private fun updateNotificationChannel() {
        val channel = NotificationChannel("island", localizedText(R.string.running_notification_channel), NotificationManager.IMPORTANCE_LOW)
        channel.setSound(null, null)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
    internal fun onBluetoothPermissionGranted() {
        bluetoothConnections.showAlreadyConnectedAudio()
    }
    internal fun onAudioPermissionGranted() {
        main.removeCallbacks(refreshAudioRoute)
        main.post(refreshAudioRoute)
    }
    internal fun onHostActivityTransition() {
        overlay?.cancelInputGesture()
        overlay?.collapse("hostActivity", SystemClock.uptimeMillis())
    }

    private fun playAsset(name: String, title: String, artist: String) {
        releasePlayer(); stopCapture()
        val p = MediaPlayer(); player = p
        assets.openFd(name).use { p.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        prepare(p, title, artist)
    }

    private fun play(uri: Uri) {
        releasePlayer(); stopCapture()
        val p = MediaPlayer(); player = p
        p.setDataSource(this, uri)
        val metadata = MediaMetadataRetriever()
        var title = localizedText(R.string.selected_music); var artist = localizedText(R.string.local_file); var composer = ""; var art: android.graphics.Bitmap? = null
        runCatching {
            metadata.setDataSource(this, uri)
            title = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: title
            artist = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: artist
            composer = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER) ?: artist
            metadata.embeddedPicture?.let {
                art = scaleArtworkIfNeeded(
                    android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size),
                    PerformancePreferences.mode.value.maxArtworkPx,
                )
            }
        }
        metadata.release()
        IslandBus.update { it.copy(artwork = art) }
        prepare(p, title, artist, composer)
    }

    private fun prepare(
        p: MediaPlayer, title: String, artist: String, composer: String = artist,
    ) {
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        IslandBus.update { it.copy(title = title, artist = artist, composer = composer,
            albumTitle = "",
            lyricClock = null, local = true, playing = false, canSeek = false, canSkipPrevious = false, canSkipNext = false, sourcePackage = packageName, message = "", source = localizedText(R.string.preparing_audio), artwork = if (artist.startsWith("Island Studio") || title == localizedText(R.string.test_audio_bands)) null else it.artwork) }
        p.setOnPreparedListener {
            if (player !== p) return@setOnPreparedListener
            IslandBus.update { it.copy(canSeek = true, canSkipPrevious = true, duration = p.duration.toLong(), position = 0L) }
            if (requestFocus()) { p.start(); attachVisualizer(p.audioSessionId); updatePlayback(true); foreground() }
            else IslandBus.update { it.copy(message = localizedText(R.string.audio_busy)) }
        }
        p.setOnCompletionListener { updatePlayback(false); IslandBus.silence() }
        p.setOnErrorListener { _, _, _ ->
            releasePlayer(); IslandBus.update { it.copy(playing = false, local = false, source = localizedText(R.string.cannot_play_audio), message = localizedText(R.string.unsupported_audio_format)) }; true
        }
        localSession = android.media.session.MediaSession(this, "Island playback").apply {
            setCallback(object : android.media.session.MediaSession.Callback() {
                override fun onPlay() { if (player?.isPlaying == false) toggle() }
                override fun onPause() { if (player?.isPlaying == true) toggle() }
                override fun onSeekTo(pos: Long) { seekTo(pos) }
                override fun onSkipToPrevious() { seekTo(0) }
            }, main)
            setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist).build())
            isActive = true
        }
        p.prepareAsync()
    }

    private fun requestFocus(): Boolean {
        val audio = getSystemService(AudioManager::class.java)
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener({ change ->
                if (change <= AudioManager.AUDIOFOCUS_LOSS && player?.isPlaying == true) { player?.pause(); updatePlayback(false); IslandBus.silence() }
            }, main).build()
        return audio.requestAudioFocus(focus!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun updatePlayback(playing: Boolean) {
        IslandBus.update { it.copy(playing = playing) }
        localSession?.setPlaybackState(android.media.session.PlaybackState.Builder()
            .setActions(android.media.session.PlaybackState.ACTION_PLAY or android.media.session.PlaybackState.ACTION_PAUSE or android.media.session.PlaybackState.ACTION_PLAY_PAUSE or android.media.session.PlaybackState.ACTION_SEEK_TO or android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(if (playing) android.media.session.PlaybackState.STATE_PLAYING else android.media.session.PlaybackState.STATE_PAUSED, player?.currentPosition?.toLong() ?: 0, if (playing) 1f else 0f).build())
    }

    private fun toggle() {
        val p = player
        if (p != null && IslandBus.state.value.local) {
            runCatching {
                if (p.isPlaying) { p.pause(); updatePlayback(false); IslandBus.silence() }
                else if (requestFocus()) { p.start(); updatePlayback(true) }
            }.onFailure { IslandBus.update { it.copy(message = localizedText(R.string.wait_until_ready)) } }
        } else {
            val controller = MusicListener.current ?: return
            sendExternalCommand(controller, "toggle")
        }
    }
    private fun seekTo(position: Long) {
        val state = IslandBus.state.value
        if (!state.canSeek || state.duration <= 0) return
        val pos = position.coerceIn(0, state.duration)
        if (state.local) {
            val local = player ?: return
            local.seekTo(pos.toInt())
        } else {
            val controller = MusicListener.current ?: return
            externalSeek?.cancel()
            MusicListener.expectSeek(controller, pos)
            externalSeek = scope.launch { seekExternal(controller, state, pos) }
        }
        IslandBus.update { it.copy(position = pos) }
    }
    private fun seekBy(delta: Long) {
        val state = IslandBus.state.value
        val current = if (state.local) player?.currentPosition?.toLong() ?: state.position
            else MusicListener.position(MusicListener.current, state.duration, state.position)
        seekTo(PlaybackMath.seekBy(current, delta, state.duration))
    }

    internal fun controlMedia(action: String, position: Long = 0L) {
        lastMediaControl = "$action at ${SystemClock.elapsedRealtime()}"
        runCatching<Unit> {
            when (action) {
                TOGGLE -> toggle()
                SEEK -> seekTo(position)
                BACK_TEN -> seekBy(-10_000L)
                FORWARD_TEN -> seekBy(10_000L)
                PREVIOUS -> if (IslandBus.state.value.local) seekTo(0) else skipExternal(previous = true)
                NEXT -> if (!IslandBus.state.value.local) skipExternal(previous = false)
                else -> Unit
            }
        }.onFailure {
            Log.w("IslandService", "Could not handle $action", it)
            IslandBus.update { state -> state.copy(message = localizedText(R.string.media_control_failed)) }
        }
    }

    private suspend fun verifyExternalSeek(
        controller: MediaController,
        targetPosition: Long,
        beforeUpdatedAt: Long,
        timeoutMs: Long = 450L,
    ): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            delay(50L)
            val pb = controller.playbackState ?: continue
            // MusicListener.position may still contain the optimistic slider target.
            if (pb.position < 0) continue
            val currentPos = SessionSelection.position(pb.position, pb.lastPositionUpdateTime,
                SystemClock.elapsedRealtime(), pb.playbackSpeed, SessionSelection.playing(pb.state),
                IslandBus.state.value.duration)
            if (PlaybackMath.seekConfirmed(currentPos, targetPosition, pb.lastPositionUpdateTime, beforeUpdatedAt)) {
                return true
            }
        }
        return false
    }

    private suspend fun seekExternal(controller: MediaController, target: IslandState, position: Long) {
        val itemId = controller.playbackState?.activeQueueItemId
        fun stillSelected(): Boolean {
            val live = IslandBus.state.value
            return !live.local && MusicListener.current?.sessionToken == controller.sessionToken &&
                live.mediaRevision == target.mediaRevision && live.title == target.title &&
                live.artist == target.artist && live.duration == target.duration &&
                controller.playbackState?.activeQueueItemId == itemId
        }

        val appleMusic = controller.packageName == MusicListener.AppleMusicPackage
        val beforeUpdatedAt = controller.playbackState?.lastPositionUpdateTime ?: 0L
        suspend fun seekViaBridge(): Boolean = mediaCommands.withLock {
            if (!stillSelected()) return@withLock false
            val sent = withContext(Dispatchers.IO) {
                StatusBarControl.controlAppleMusic(controller.sessionToken, "seek", position)
            }
            sent && verifyExternalSeek(controller, position, beforeUpdatedAt)
        }
        val startedWithBridge = appleMusic && StatusBarControl.hasMediaBridge
        if (startedWithBridge && seekViaBridge()) return
        if (appleMusic && !startedWithBridge && stillSelected()) LocalAdb.autoConnect(this)
        val sent = mediaCommands.withLock {
            if (!stillSelected()) return
            runCatching { controller.transportControls.seekTo(position) }.isSuccess
        }
        if (sent && (!appleMusic || verifyExternalSeek(controller, position, beforeUpdatedAt, 1_250L))) return
        if (appleMusic && !startedWithBridge && StatusBarControl.hasMediaBridge && seekViaBridge()) return
        if (stillSelected()) {
            MusicListener.clearExpectedSeek()
            val actual = MusicListener.position(controller, target.duration, target.position)
            IslandBus.update { it.copy(position = actual, message = localizedText(R.string.seek_send_failed)) }
        }
    }

    private fun skipExternal(previous: Boolean) {
        val state = IslandBus.state.value
        if (previous && !state.canSkipPrevious || !previous && !state.canSkipNext) return
        val controller = MusicListener.current ?: return
        externalSeek?.cancel()
        MusicListener.clearExpectedSeek()
        sendExternalCommand(controller, if (previous) "previous" else "next")
    }

    private fun isPlaybackCommandSatisfied(
        controller: MediaController,
        command: String,
        beforeState: PlaybackState?,
        beforeTitle: String?,
    ): Boolean {
        val nowState = controller.playbackState ?: return false
        val nowPlaying = SessionSelection.playing(nowState.state)
        return when (command) {
            "play" -> nowPlaying
            "pause" -> !nowPlaying
            "next", "previous" -> {
                val nowTitle = controller.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)
                val queueChanged = beforeState != null &&
                    nowState.activeQueueItemId != PlaybackState.PLAYBACK_POSITION_UNKNOWN &&
                    nowState.activeQueueItemId != beforeState.activeQueueItemId
                val titleChanged = !nowTitle.isNullOrBlank() && nowTitle != beforeTitle
                val restartedPrevious = command == "previous" &&
                    (beforeState?.position ?: 0L) >= 3_000L &&
                    nowState.position in 0L..2_500L &&
                    nowState.lastPositionUpdateTime > (beforeState?.lastPositionUpdateTime ?: 0L)
                queueChanged || titleChanged || restartedPrevious
            }
            else -> true
        }
    }

    private suspend fun verifyPlaybackCommand(
        controller: MediaController,
        command: String,
        beforeState: PlaybackState?,
        beforeTitle: String?,
        timeoutMs: Long = 450L,
    ): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isPlaybackCommandSatisfied(controller, command, beforeState, beforeTitle)) return true
            delay(50L)
        }
        return isPlaybackCommandSatisfied(controller, command, beforeState, beforeTitle)
    }

    private fun sendExternalCommand(controller: MediaController, requested: String) {
        scope.launch {
            mediaCommands.withLock {
                if (IslandBus.state.value.local || MusicListener.current?.sessionToken != controller.sessionToken) return@withLock
                val beforeState = controller.playbackState
                val beforeTitle = controller.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)
                val command = if (requested != "toggle") requested
                    else if (SessionSelection.playing(beforeState?.state ?: 0)) "pause"
                    else "play"
                if ((command == "play" || command == "pause") &&
                    isPlaybackCommandSatisfied(controller, command, beforeState, beforeTitle)
                ) return@withLock
                val appleMusic = controller.packageName == MusicListener.AppleMusicPackage
                if (appleMusic && StatusBarControl.hasMediaBridge) {
                    val sentByBridge = withContext(Dispatchers.IO) {
                        StatusBarControl.controlAppleMusic(controller.sessionToken, command, 0L)
                    }
                    if (sentByBridge && verifyPlaybackCommand(controller, command, beforeState, beforeTitle)) {
                        return@withLock
                    }
                    if (MusicListener.current?.sessionToken != controller.sessionToken) return@withLock
                    if (isPlaybackCommandSatisfied(controller, command, beforeState, beforeTitle)) return@withLock
                }
                val key = if (appleMusic) when (command) {
                    "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                    "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    else -> null
                } else null
                if (key != null) {
                    val dispatched = runCatching {
                        val down = controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                        if (down) controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, key))
                        down
                    }.getOrDefault(false)
                    if (dispatched && verifyPlaybackCommand(controller, command, beforeState, beforeTitle)) {
                        return@withLock
                    }
                    if (MusicListener.current?.sessionToken != controller.sessionToken) return@withLock
                    if (isPlaybackCommandSatisfied(controller, command, beforeState, beforeTitle)) return@withLock
                }
                runCatching {
                    when (command) {
                        "play" -> controller.transportControls.play()
                        "pause" -> controller.transportControls.pause()
                        "previous" -> controller.transportControls.skipToPrevious()
                        "next" -> controller.transportControls.skipToNext()
                        else -> Unit
                    }
                }.onFailure {
                    IslandBus.update { it.copy(message = localizedText(R.string.send_media_control_failed)) }
                }
            }
        }
    }

    private fun refreshSpectrumVolume() {
        val audio = getSystemService(AudioManager::class.java)
        val result = runCatching {
            val index = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val minIndex = audio.getStreamMinVolume(AudioManager.STREAM_MUSIC)
            val maxIndex = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (index <= minIndex || audio.isStreamMute(AudioManager.STREAM_MUSIC)) Triple(Float.NEGATIVE_INFINITY, true, false)
            else if (Build.VERSION.SDK_INT >= 33) {
                val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                val device = audio.getAudioDevicesForAttributes(attributes).firstOrNull()
                if (device == null) Triple(0f, true, false)
                else {
                    val isBluetooth = device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    val reportedDb = audio.getStreamVolumeDb(AudioManager.STREAM_MUSIC, index, device.type)
                    val reportedMaxDb = audio.getStreamVolumeDb(AudioManager.STREAM_MUSIC, maxIndex, device.type)
                    val minPositiveIndex = (minIndex + 1).coerceAtMost(maxIndex)
                    val reportedMinPositiveDb = audio.getStreamVolumeDb(AudioManager.STREAM_MUSIC, minPositiveIndex, device.type)
                    val brokenCurve = hasBrokenOemVolumeCurve(reportedDb, reportedMaxDb)
                    val db = resolveSpectrumVolumeDb(index, minIndex, maxIndex, reportedDb, reportedMaxDb, reportedMinPositiveDb)
                    Triple(db, !isBluetooth, brokenCurve)
                }
            } else Triple(0f, true, false)
        }.getOrDefault(Triple(0f, true, false))
        visualizerVolumeDb = result.first
        visualizerSoftwareVolume = result.second
        visualizerEstimatedSpeakerCurve = result.third
    }

    private fun releaseVisualizer() {
        val old: Visualizer?
        synchronized(visualizerLock) {
            visualizerGeneration++
            fftJob?.cancel()
            fftJob = null
            old = visualizer
            visualizer = null
        }
        old?.let { v ->
            runCatching { v.setDataCaptureListener(null, 0, false, false) }
            runCatching { if (v.enabled) v.enabled = false }
            runCatching { v.release() }
        }
    }

    private fun attachVisualizer(session: Int) {
        releaseVisualizer()
        val generation = synchronized(visualizerLock) { ++visualizerGeneration }
        val revision = IslandBus.state.value.mediaRevision
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            IslandBus.update { it.copy(source = localizedText(R.string.visualizer_permission_needed), message = localizedText(R.string.allow_audio_to_show_spectrum)) }; return
        }
        var created: Visualizer? = null
        try {
            scope.launch(Dispatchers.IO) { refreshSpectrumVolume() }
            visualizerRmsMb = null
            visualizerFallbackReason = "none"
            val analyzer = SpectrumAnalyzer(range = { SpectrumPreferences.options.value.range })
            val measurement = Visualizer.MeasurementPeakRms()
            var frames = 0; var lastRate = SystemClock.elapsedRealtime()
            var lastEmitMs = 0L
            var consecutiveRmsErrors = 0
            var consecutiveSilentRmsWithFft = 0
            val sizeRange = Visualizer.getCaptureSizeRange()
            val desiredSize = PerformancePreferences.mode.value.targetCaptureSize
                .coerceIn(sizeRange[0], sizeRange[1])
            val v = Visualizer(session)
            created = v
            check(v.setCaptureSize(desiredSize) == Visualizer.SUCCESS) { "setCaptureSize failed" }
            // Both routes use the same FFT + absolute RMS path. RMS is measured
            // before normalization; normalized FFT alone loses source dynamics.
            val rmsSupported = v.setMeasurementMode(Visualizer.MEASUREMENT_MODE_PEAK_RMS) == Visualizer.SUCCESS
            visualizerUsesRms = rmsSupported &&
                v.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED) == Visualizer.SUCCESS &&
                v.scalingMode == Visualizer.SCALING_MODE_NORMALIZED
            if (!visualizerUsesRms) {
                check(v.setScalingMode(Visualizer.SCALING_MODE_AS_PLAYED) == Visualizer.SUCCESS &&
                    v.scalingMode == Visualizer.SCALING_MODE_AS_PLAYED) { "setScalingMode failed" }
                visualizerFallbackReason = if (rmsSupported) "scaling_setup" else "rms_unsupported"
            }
            var lastRmsProbeMs = 0L
            var settleUntilMs = 0L
            val rmsRecovery = SpectrumRmsRecovery()
            fun switchScaling(mode: Int): Boolean = synchronized(visualizerLock) {
                if (generation != visualizerGeneration || visualizer !== v) return@synchronized false
                runCatching {
                    val previousMode = v.scalingMode
                    v.enabled = false
                    try {
                        val applied = v.setScalingMode(mode) == Visualizer.SUCCESS && v.scalingMode == mode
                        if (!applied) v.setScalingMode(previousMode)
                        applied
                    } finally {
                        v.enabled = spectrumAnalysisAllowed
                    }
                }.getOrDefault(false)
            }
            val listenerStatus = v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, rate: Int) = Unit
                override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) {
                    if (fft == null || !spectrumAnalysisAllowed || generation != visualizerGeneration ||
                        (session == 0 && revision != IslandBus.state.value.mediaRevision) ||
                        !IslandBus.state.value.playing || capturing.get()
                    ) return
                    val nowMs = SystemClock.elapsedRealtime()
                    val trackChangedAtMs = if (session == 0) IslandBus.state.value.spectrumTrackChangedAtMs else 0L
                    val transitionGain = spectrumTrackGain(trackChangedAtMs, nowMs)
                    if (transitionGain == 0f || nowMs - lastEmitMs < PerformancePreferences.mode.value.minFrameIntervalMs) return
                    // Visualizer callbacks arrive on the UI looper. Copy the
                    // reused buffer and keep blocking effect calls off it.
                    if (fftJob?.isActive == true) return
                    lastEmitMs = nowMs
                    val data = fft.copyOf()
                    fftJob = scope.launch(Dispatchers.IO) {
                        if (generation != visualizerGeneration || !spectrumAnalysisAllowed || nowMs < settleUntilMs) return@launch
                        val usingRms = visualizerUsesRms
                        val probeRms = !usingRms && rmsSupported && nowMs - lastRmsProbeMs >= 500L
                        if (probeRms) lastRmsProbeMs = nowMs
                        val rmsStatus = synchronized(visualizerLock) {
                            if (generation != visualizerGeneration || visualizer !== v || v == null) {
                                Visualizer.ERROR_INVALID_OPERATION
                            } else if (usingRms || probeRms) {
                                runCatching { v.getMeasurementPeakRms(measurement) }.getOrDefault(Visualizer.ERROR_INVALID_OPERATION)
                            } else {
                                Visualizer.ERROR_INVALID_OPERATION
                            }
                        }
                        if (usingRms || probeRms) {
                            if (generation != visualizerGeneration) return@launch
                            visualizerRmsStatus = rmsStatus
                            visualizerRmsMb = if (rmsStatus == Visualizer.SUCCESS) measurement.mRms else null
                        }
                        if (probeRms && rmsRecovery.observe(visualizerRmsMb)) {
                            rmsRecovery.reset()
                            if (switchScaling(Visualizer.SCALING_MODE_NORMALIZED)) {
                                visualizerUsesRms = true
                                visualizerFallbackReason = "none"
                                consecutiveRmsErrors = 0
                                consecutiveSilentRmsWithFft = 0
                                settleUntilMs = SystemClock.elapsedRealtime() + 120L
                                return@launch // The captured bytes still use AS_PLAYED.
                            }
                        }
                        val rms = if (usingRms && rmsStatus == Visualizer.SUCCESS) measurement.mRms else null
                        val silentRmsWithEnergy = visualizerUsesRms && visualizerSoftwareVolume &&
                            (rms == null || rms <= -9000) && hasFftEnergy(data)
                        val levels = if (visualizerUsesRms && (rms == null || silentRmsWithEnergy)) {
                            // Transient errors right after track switch / Visualizer attach are common;
                            // also handle OEMs (e.g. HONOR / MagicOS built-in speaker DSP) where PeakRms
                            // stays stuck at -9600 mB while FFT carries live signal energy.
                            if (rms == null) consecutiveRmsErrors++ else consecutiveSilentRmsWithFft++
                            if ((consecutiveRmsErrors >= 10 || consecutiveSilentRmsWithFft >= 6) && v != null) {
                                val reason = if (consecutiveSilentRmsWithFft >= 6) "silent_rms_speaker" else "rms_error"
                                if (switchScaling(Visualizer.SCALING_MODE_AS_PLAYED)) {
                                    visualizerUsesRms = false
                                    visualizerFallbackReason = reason
                                    rmsRecovery.reset()
                                    lastRmsProbeMs = nowMs
                                    settleUntilMs = SystemClock.elapsedRealtime() + 120L
                                }
                            }
                            IslandBus.zeroLevels // discard the unmeasured normalized frame
                        } else {
                            consecutiveRmsErrors = 0
                            consecutiveSilentRmsWithFft = 0
                            analyzer.visualizer(
                                data,
                                rate / 1000,
                                rms,
                                visualizerVolumeDb,
                                visualizerSoftwareVolume,
                                visualizerEstimatedSpeakerCurve,
                            )
                        }
                        ensureActive()
                        if (generation != visualizerGeneration || !spectrumAnalysisAllowed ||
                            (session == 0 && revision != IslandBus.state.value.mediaRevision)
                        ) return@launch
                        IslandBus.updateLevels(
                            if (transitionGain < 1f) levels.map { it * transitionGain } else levels,
                            trackChangedAtMs.takeIf { session == 0 },
                        )
                        frames++; val now = SystemClock.elapsedRealtime()
                        if (now - lastRate >= 1000) {
                            val fps = frames * 1000f / (now - lastRate)
                            IslandBus.updateAnalysisFps(fps)
                            frames = 0; lastRate = now
                        }
                    }
                }
            }, Visualizer.getMaxCaptureRate(), false, true)
            check(listenerStatus == Visualizer.SUCCESS) { "setDataCaptureListener failed: $listenerStatus" }
            val enableTarget = spectrumAnalysisAllowed
            if (enableTarget) {
                check(v.setEnabled(true) == Visualizer.SUCCESS) { "setEnabled failed" }
            }
            val installed = synchronized(visualizerLock) {
                if (generation == visualizerGeneration) {
                    visualizer = v
                    true
                } else false
            }
            if (!installed) {
                runCatching { v.setDataCaptureListener(null, 0, false, false) }
                runCatching { if (v.enabled) v.enabled = false }
                runCatching { v.release() }
                return
            }
            created = null
            IslandBus.update { it.copy(source = if (session == 0) localizedText(R.string.output_fft) else localizedText(R.string.session_fft), message = "") }
        } catch (_: Exception) {
            created?.let { v ->
                runCatching { v.setDataCaptureListener(null, 0, false, false) }
                runCatching { if (v.enabled) v.enabled = false }
                runCatching { v.release() }
            }
            IslandBus.update { it.copy(source = localizedText(R.string.analysis_unavailable), message = localizedText(R.string.session_analysis_unavailable)) }
        }
    }

    private fun startCapture(code: Int, data: Intent) {
        stopCapture(); releasePlayer(); IslandBus.update { it.copy(local = false) }
        val sessionGen = synchronized(captureLock) { ++captureGeneration }
        // The mediaProjection FGS type must be active before obtaining the projection.
        val notification = Notification.Builder(this, "island").setSmallIcon(R.drawable.ic_notification_island).setContentTitle(localizedText(R.string.analyzing_audio)).setContentText(localizedText(R.string.audio_is_processed_locally)).setOngoing(true).build()
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        startForeground(1, notification, type)
        val pm = getSystemService(MediaProjectionManager::class.java)
        val token = checkNotNull(pm.getMediaProjection(code, data)) { localizedText(R.string.audio_capture_permission_failed) }
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                if (stopCapture(expectedGeneration = sessionGen)) {
                    IslandBus.update { it.copy(message = localizedText(R.string.audio_capture_ended)) }
                }
            }
        }
        synchronized(captureLock) {
            if (captureGeneration != sessionGen) {
                runCatching { token.stop() }
                return
            }
            projection = token
            activeProjectionCallback = callback
        }
        token.registerCallback(callback, main)
        try {
            val config = AudioPlaybackCaptureConfiguration.Builder(token)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
            val min = AudioRecord.getMinBufferSize(48000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val audio = AudioRecord.Builder().setAudioFormat(AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(min, 32768)).setAudioPlaybackCaptureConfig(config).build()
            val released = AtomicBoolean(false)
            synchronized(captureLock) {
                if (captureGeneration != sessionGen) {
                    runCatching { audio.release() }
                    return
                }
                record = audio
                recordReleased = released
            }
            check(audio.state == AudioRecord.STATE_INITIALIZED) { localizedText(R.string.audio_capture_init_failed) }
            audio.startRecording()
            capturing.set(true)
            IslandBus.update { it.copy(capture = true, source = localizedText(R.string.playback_capture_fft), message = localizedText(R.string.play_audio_for_capture)) }
            val worker = Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
                val analyzer = SpectrumAnalyzer(range = { SpectrumPreferences.options.value.range })
                val ring = ShortArray(4096); val pcm = ShortArray(4096); val hop = ShortArray(800)
                try {
                    var offset = 0; var written = 0; var filled = 0; var frames = 0; var lastRate = SystemClock.elapsedRealtime(); var lastEmitMs = 0L
                    var trackChangedAtMs = IslandBus.state.value.spectrumTrackChangedAtMs
                    while (capturing.get() && captureGeneration == sessionGen && !Thread.currentThread().isInterrupted) {
                        val count = audio.read(hop, offset, hop.size - offset, AudioRecord.READ_BLOCKING)
                        if (count <= 0) {
                            if (capturing.get() && captureGeneration == sessionGen) throw IllegalStateException(localizedText(R.string.audio_capture_interrupted))
                            break
                        }
                        if (captureGeneration != sessionGen || !capturing.get()) break
                        val currentTrackChange = IslandBus.state.value.spectrumTrackChangedAtMs
                        if (trackChangedAtMs != currentTrackChange) {
                            trackChangedAtMs = currentTrackChange
                            offset = 0; written = 0; filled = 0
                            continue
                        }
                        offset += count
                        if (offset == hop.size) {
                            for (sample in hop) { ring[written] = sample; written = (written + 1) and 4095 }
                            filled = minOf(4096, filled + hop.size)
                            offset = 0
                            if (filled < 4096 || !spectrumAnalysisAllowed) continue
                            val nowMs = SystemClock.elapsedRealtime()
                            val transitionGain = spectrumTrackGain(trackChangedAtMs, nowMs)
                            if (transitionGain == 0f || nowMs - lastEmitMs < PerformancePreferences.mode.value.minFrameIntervalMs) continue
                            lastEmitMs = nowMs
                            System.arraycopy(ring, written, pcm, 0, 4096 - written)
                            System.arraycopy(ring, 0, pcm, 4096 - written, written)
                            val levels = analyzer.pcm(pcm, 48000)
                            if (capturing.get() && captureGeneration == sessionGen && spectrumAnalysisAllowed) {
                                IslandBus.updateLevels(
                                    if (transitionGain < 1f) levels.map { it * transitionGain } else levels,
                                    trackChangedAtMs,
                                )
                            }
                            frames++
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastRate >= 1000) {
                                val fps = frames * 1000f / (now - lastRate)
                                if (capturing.get() && captureGeneration == sessionGen) IslandBus.updateAnalysisFps(fps)
                                frames = 0; lastRate = now
                            }
                        }
                    }
                } catch (_: Exception) {
                    if (capturing.get() && captureGeneration == sessionGen) {
                        main.post {
                            if (stopCapture(expectedGeneration = sessionGen)) {
                                IslandBus.update { it.copy(message = localizedText(R.string.audio_capture_interrupted_regrant)) }
                            }
                        }
                    }
                } finally {
                    if (released.compareAndSet(false, true)) {
                        runCatching { audio.stop() }
                        runCatching { audio.release() }
                    }
                }
            }, "Island-FFT-$sessionGen")
            synchronized(captureLock) {
                if (captureGeneration != sessionGen) {
                    if (released.compareAndSet(false, true)) {
                        runCatching { audio.stop() }
                        runCatching { audio.release() }
                    }
                    return
                }
                captureThread = worker
            }
            worker.start()
        } catch (e: Exception) {
            stopCapture(expectedGeneration = sessionGen)
            throw e
        }
    }

    private fun stopCapture(expectedGeneration: Long? = null): Boolean {
        val oldRecord: AudioRecord?
        val oldReleased: AtomicBoolean
        val oldThread: Thread?
        val oldProjection: MediaProjection?
        val oldCallback: MediaProjection.Callback?
        synchronized(captureLock) {
            if (expectedGeneration != null && expectedGeneration != captureGeneration) return false
            captureGeneration++
            capturing.set(false)
            oldRecord = record; record = null
            oldReleased = recordReleased; recordReleased = AtomicBoolean(true)
            oldThread = captureThread; captureThread = null
            oldProjection = projection; projection = null
            oldCallback = activeProjectionCallback; activeProjectionCallback = null
        }
        // Stop AudioRecord and release resources asynchronously off the main thread to avoid UI frame drops.
        scope.launch(Dispatchers.IO) {
            oldRecord?.let { runCatching { it.stop() } }
            if (oldThread != null && oldThread !== Thread.currentThread()) {
                oldThread.interrupt()
                runCatching { oldThread.join(600L) }
            }
            if (oldRecord != null && oldReleased.compareAndSet(false, true)) {
                runCatching { oldRecord.release() }
            }
            oldProjection?.let { token ->
                oldCallback?.let { runCatching { token.unregisterCallback(it) } }
                runCatching { token.stop() }
            }
        }
        IslandBus.silence()
        IslandBus.update { it.copy(capture = false, source = if (player != null) it.source else localizedText(R.string.idle)) }
        foreground()
        return true
    }

    private fun releasePlayer() {
        releaseVisualizer()
        player?.let { runCatching { it.release() } }; player = null
        localSession?.release(); localSession = null
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }; focus = null
        IslandBus.silence()
        IslandBus.update {
            it.copy(playing = false, sourcePackage = if (it.local) "" else it.sourcePackage)
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val newLanguageTags = newConfig.locales.toLanguageTags()
        if (languageTags != newLanguageTags) {
            languageTags = newLanguageTags
            onLanguageChanged()
        } else {
            overlay?.reposition()
        }
    }
    override fun dump(fd: java.io.FileDescriptor?, writer: java.io.PrintWriter, args: Array<out String>?) {
        val state = IslandBus.state.value
        writer.println("overlay=${state.overlay} playing=${state.playing} capture=${state.capture} local=${state.local} statusBarConnected=${state.statusBarConnected} mediaBridge=${StatusBarControl.hasMediaBridge}")
        writer.println("overlayRequested=${overlayRequested(this)} notificationAccess=${MusicListener.hasAccess(this)} listenerConnected=${MusicListener.isConnected}")
        writer.println("hideOnLockScreen=$hideOnLockScreen screenReady=$callScreenReady")
        writer.println("mediaPositionMs=${state.position} mediaDurationMs=${state.duration} canSkipPrevious=${state.canSkipPrevious} canSkipNext=${state.canSkipNext} lastMediaControl=$lastMediaControl")
        val sample = state.preview
        val previewName = listOfNotNull(
            "charging".takeIf { sample?.charging != null },
            "map".takeIf { sample?.navigation != null },
            "music".takeIf { sample?.music != null },
            "timer".takeIf { sample?.clocks?.any { it.kind == ClockKind.Timer } == true },
            "stopwatch".takeIf { sample?.clocks?.any { it.kind == ClockKind.Stopwatch } == true },
            "call".takeIf { sample?.call != null },
        ).joinToString("+").ifBlank { "off" }
        writer.println("preview=$previewName previewPositionMs=${sample?.music?.position ?: 0L} previewPlaying=${sample?.music?.playing == true} previewTrack=${sample?.music?.trackIndex ?: -1} previewOutput=${sample?.music?.outputId ?: "none"}")
        val chargingBanner = if (sample != null) sample.charging else state.chargingBanner
        val chargingPhase = when (chargingBanner?.showWatts) {
            true -> "power"
            false -> "percent"
            null -> "off"
        }
        writer.println("chargingPhase=$chargingPhase chargingWatts=${chargingBanner?.watts} batteryLevel=${state.batteryLevel}")
        val displayed = state.forDisplay()
        val call = displayed.call
        writer.println("callPhase=${call?.phase ?: "off"} callDemo=${call?.demo == true} callDuration=${call?.duration(SystemClock.elapsedRealtime()) ?: "none"}")
        writer.println("nfc=${displayed.nfc?.label ?: "off"} nfcDemo=${displayed.nfc?.demo == true}")
        writer.println("bluetooth=${displayed.bluetoothNotice?.name ?: "off"} btBridge=${StatusBarControl.hasBluetoothMetadataBridge} ${bluetoothConnections.diagnostics()}")
        writer.println("clock=" + displayed.clocks.joinToString(",") {
            "${it.kind.name}:${it.text(precise = true)}:${if (it.finished) "finished" else if (it.running) "running" else "paused"}"
        }.ifEmpty { "off" })
        val map = displayed.navigation
        writer.println("mapActive=${map.active} mapSource=${map.packageName} mapDemo=${map.demo} mapReading=${map.compactPrimary} mapDetail=${map.compactSecondary}")
        writer.println("positionMs=${state.position} source=${state.source} analysisFps=${IslandBus.analysisFps.value} analysisAllowed=$spectrumAnalysisAllowed perfMode=${PerformancePreferences.mode.value.id}")
        writer.println("levels=" + IslandBus.levels.value.joinToString(",") { "%.3f".format(java.util.Locale.ROOT, it) })
        writer.println(overlay?.diagnostics() ?: "overlay=off")
        writer.println("sourceAppForeground=" + PlaybackMath.hideForSource(state.sourcePackage, state.foregroundPackage) + " canSeek=${state.canSeek}")
        writer.println("foreground=${state.foregroundPackage} source=${state.sourcePackage}")
        writer.println("statusBarLatencyMs=${StatusBarControl.latencyMs} statusBarDesired=${StatusBarControl.desired}")
        writer.println("fftScaling=${if (visualizerUsesRms) "normalized+absoluteRms" else "asPlayed"} fftFallback=$visualizerFallbackReason localAdbBusy=${LocalAdb.state.value.busy} localAdbError=${LocalAdb.state.value.errorType}")
        writer.println("fftRmsMb=$visualizerRmsMb fftRmsStatus=$visualizerRmsStatus outputVolumeDb=$visualizerVolumeDb")
        writer.println("paymentForeground=${DisplayPolicy.paymentForeground(state.foregroundPackage)}")
        writer.println("${MusicListener.diagnostics()} foregroundEventTime=${IslandBus.foregroundEventTime}")
        val lyricState = LyricsRepository.current.value
        writer.println("syncedLyricCues=${lyricState.lyrics?.lines?.size ?: 0} wordSynced=${lyricState.lyrics?.hasWordTiming() == true} lyricLoadMs=${lyricState.loadMs ?: -1L} lyricSource=${lyricState.source} lyricMode=${LyricsPreferences.mode.value.key}")
    }
    override fun onDestroy() {
        liveTools.stop()
        if (AccessibilityControl.isSuspendedForPayPay(this)) {
            if (!DisplayPolicy.paymentForeground(IslandBus.state.value.foregroundPackage)) {
                AccessibilityControl.resumeAfterPayPay(this)
            }
        }
        main.removeCallbacks(refreshAudioRoute)
        main.removeCallbacks(applyLatestDisplay)
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(audioDevices)
        unregisterReceiver(bluetoothConnections)
        if (current === this) current = null
        scope.cancel()
        IslandBus.update { it.copy(overlay = false, preview = null, chargingBanner = null, nfc = null, bluetoothNotice = null) }
        statusBar.close(); stopCapture(); releasePlayer(); removeOverlay()
        unregisterReceiver(noisy)
        unregisterReceiver(volumeReceiver)
        unregisterReceiver(batteryReceiver)
        unregisterReceiver(screenReceiver)
        IslandBus.update { it.copy(overlay = false, capture = false, playing = false, local = false, source = localizedText(R.string.idle)) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
