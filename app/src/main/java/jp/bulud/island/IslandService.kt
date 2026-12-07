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
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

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
    private var visualizer: Visualizer? = null
    private var fftJob: Job? = null
    @Volatile private var visualizerUsesRms = false
    @Volatile private var visualizerVolumeDb = 0f
    @Volatile private var visualizerSoftwareVolume = true
    @Volatile private var visualizerRmsMb: Int? = null
    @Volatile private var visualizerRmsStatus = Visualizer.SUCCESS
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
    private var chargingBannerJob: Job? = null
    private var callScreenReady = false
    private fun isScreenReady(): Boolean =
        getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun updateCallScreenReady() {
        callScreenReady = isScreenReady()
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateCallScreenReady()
            val state = IslandBus.state.value
            if (!callScreenReady && state.bluetoothNotice != null) {
                IslandBus.update { it.copy(bluetoothNotice = null) }
            } else if (callScreenReady) {
                bluetoothConnections.onScreenReady()
            }
            if ((intent?.action == Intent.ACTION_SCREEN_OFF || !callScreenReady) &&
                state.nfc?.isWalletPurchase == true
            ) {
                IslandBus.update { if (it.nfc?.isWalletPurchase == true) it.copy(nfc = null) else it }
            } else if (state.call != null) {
                refreshDisplay(IslandBus.state.value)
            }
        }
    }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            if (intent.action == Intent.ACTION_POWER_DISCONNECTED) {
                lastCharging = false
                chargingBannerJob?.cancel()
                IslandBus.update { it.copy(charging = false, chargingBanner = null) }
                return
            }
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            batteryVoltageMillivolts = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
            val isCharging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || (status == BatteryManager.BATTERY_STATUS_FULL && plugged != 0)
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
                IslandBus.update { it.copy(charging = true, batteryLevel = percent) }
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
            // Give the fuel gauge time to settle after the power source is connected.
            delay(1_150L)
            while (isActive) {
                val voltage = batteryVoltageMillivolts
                val watts = withContext(Dispatchers.IO) {
                    runCatching {
                        val current = getSystemService(BatteryManager::class.java)
                            .getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                        batteryChargingWatts(current, voltage)
                    }.getOrNull()
                }
                if (watts != null) {
                    update { it.copy(watts = watts) }
                    if (watts > 0.0) break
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

    override fun onCreate() {
        super.onCreate()
        current = this
        SpectrumPreferences.bind(this)
        AlbumFramePreferences.bind(this)
        PaymentBackgroundPreferences.bind(this)
        val audio = getSystemService(AudioManager::class.java)
        bluetoothConnections.audioAdded(audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS), reportConnections = false)
        audio.registerAudioDeviceCallback(audioDevices, main)
        bluetoothConnections.register()
        statusBar = StatusBarControl(this)
        updateCallScreenReady()
        LocalAdb.autoConnect(this)
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("island", "Islandの実行状態", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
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
            while (isActive) {
                if (visualizer != null) withContext(Dispatchers.IO) { refreshSpectrumVolume() }
                val playback = IslandBus.state.value
                if (playback.overlay && playback.playing && !playback.local && !capturing.get() && (visualizerRevision != playback.mediaRevision || (visualizer == null && SystemClock.elapsedRealtime() - lastGlobalAttempt > 10000)) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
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
        val builder = Notification.Builder(this, "island").setSmallIcon(jp.bulud.island.R.drawable.ic_island)
            .setContentTitle("Island Expressive")
            .setContentText(if (suspended) "PayPay利用中のため一時停止中" else "音楽の状態を表示中 · タップして設定")
            .setContentIntent(open).setOngoing(true)
        if (suspended) {
            val resume = PendingIntent.getService(this, 2, Intent(this, javaClass).setAction(RESUME_PAYMENT), PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(Notification.Action.Builder(null, "再開", resume).build())
        }
        builder.addAction(Notification.Action.Builder(null, "終了", stop).build())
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
                DEMO -> playAsset("orbit.wav", "Orbit", "Island Studio · オリジナル音源")
                TEST -> playAsset("frequency-check.wav", "低音 → 中音 → 高音", "音域チェック · 100 / 750 / 6000 Hz")
                TOGGLE, SEEK, BACK_TEN, FORWARD_TEN, PREVIOUS, NEXT ->
                    controlMedia(intent.action.orEmpty(), intent.getLongExtra("position", 0L))
                EXTERNAL -> { releasePlayer(); IslandBus.update { it.copy(local = false, playing = false, title = "音楽を待っています", artist = "音楽アプリで曲を再生してください", artwork = null, duration = 0, position = 0, canSeek = false, canSkipPrevious = false, canSkipNext = false) } }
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
            IslandBus.update { it.copy(message = "操作を完了できませんでした。${e.localizedMessage ?: "設定を確認してください"}") }
        }
        return if (IslandBus.state.value.overlay && overlayRequested(this)) START_STICKY else START_NOT_STICKY
    }

    private fun showOverlay() {
        if (!Settings.canDrawOverlays(this)) { IslandBus.update { it.copy(message = "「他のアプリの上に重ねて表示」を許可してください。") }; return }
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
        if (!DisplayPolicy.enabled(state)) {
            removeOverlay()
            statusBar.sync(false)
            return
        }
        val prepared = if (state.call != null && !callScreenReady) state.copy(call = null) else state
        val display = prepared.forDisplay()
        val displayState = if (display.nfc != null || display.call?.phase == CallPhase.Ringing) {
            display.copy(bluetoothNotice = null)
        } else display
        val visible = DisplayPolicy.show(displayState)
        if (visible) ensureOverlay()
        overlay?.render(displayState, visible)
        statusBar.sync(visible && overlay != null, hideAll = displayState.nfc == null &&
            displayState.bluetoothNotice == null && IslandBus.state.value.expanded && overlay?.hasCompanion() != true)
    }
    internal fun onTopOverlayConnectionChanged() {
        refreshDisplay(IslandBus.state.value)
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
        var title = "選択した音楽"; var artist = "ローカルファイル"; var composer = ""; var art: android.graphics.Bitmap? = null
        runCatching {
            metadata.setDataSource(this, uri)
            title = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: title
            artist = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: artist
            composer = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER) ?: artist
            metadata.embeddedPicture?.let { art = android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
        }
        metadata.release()
        IslandBus.update { it.copy(artwork = art) }
        prepare(p, title, artist, composer)
    }

    private fun prepare(p: MediaPlayer, title: String, artist: String, composer: String = artist) {
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        IslandBus.update { it.copy(title = title, artist = artist, composer = composer, local = true, playing = false, canSeek = false, canSkipPrevious = false, canSkipNext = false, sourcePackage = packageName, message = "", source = "音声を準備中", artwork = if (artist.startsWith("Island Studio") || title.startsWith("低音")) null else it.artwork) }
        p.setOnPreparedListener {
            if (player !== p) return@setOnPreparedListener
            IslandBus.update { it.copy(canSeek = true, canSkipPrevious = true, duration = p.duration.toLong(), position = 0L) }
            if (requestFocus()) { p.start(); attachVisualizer(p.audioSessionId); updatePlayback(true); foreground() }
            else IslandBus.update { it.copy(message = "別のアプリが音声を使用中です。再生ボタンで再試行してください。") }
        }
        p.setOnCompletionListener { updatePlayback(false); IslandBus.silence() }
        p.setOnErrorListener { _, _, _ ->
            releasePlayer(); IslandBus.update { it.copy(playing = false, local = false, source = "音声を再生できません", message = "この音声形式は再生できません。別のファイルを選んでください。") }; true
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
            }.onFailure { IslandBus.update { it.copy(message = "準備ができるまでお待ちください。") } }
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
            IslandBus.update { state -> state.copy(message = "再生操作を完了できませんでした。") }
        }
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

        val sent = mediaCommands.withLock {
            if (!stillSelected()) return
            runCatching { controller.transportControls.seekTo(position) }.isSuccess
        }
        if (controller.packageName == MusicListener.AppleMusicPackage && StatusBarControl.hasMediaBridge) {
            if (sent) delay(750L)
            val retried = mediaCommands.withLock {
                if (!stillSelected() || (sent && !MusicListener.isSeekPending(controller, position, target.duration))) return
                withContext(Dispatchers.IO) {
                    StatusBarControl.controlAppleMusic(controller.sessionToken, "seek", position)
                }
            }
            if (retried) return
        }
        if (!sent && stillSelected()) {
            MusicListener.clearExpectedSeek()
            IslandBus.update { it.copy(message = "再生中のアプリにシーク操作を送れませんでした。") }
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

    private fun sendExternalCommand(controller: MediaController, requested: String) {
        scope.launch {
            mediaCommands.withLock {
                if (IslandBus.state.value.local || MusicListener.current?.sessionToken != controller.sessionToken) return@withLock
                val command = if (requested != "toggle") requested
                    else if (SessionSelection.playing(controller.playbackState?.state ?: 0)) "pause"
                    else "play"
                val applePlayPause = controller.packageName == MusicListener.AppleMusicPackage && requested == "toggle"
                val sentByBridge = applePlayPause && StatusBarControl.hasMediaBridge && withContext(Dispatchers.IO) {
                    StatusBarControl.controlAppleMusic(controller.sessionToken, command, 0L)
                }
                if (sentByBridge || MusicListener.current?.sessionToken != controller.sessionToken) return@withLock
                runCatching {
                    val key = if (applePlayPause) when (command) {
                        "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                        "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                        else -> null
                    } else null
                    if (key != null && controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))) {
                        controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, key))
                    } else when (command) {
                        "play" -> controller.transportControls.play()
                        "pause" -> controller.transportControls.pause()
                        "previous" -> controller.transportControls.skipToPrevious()
                        "next" -> controller.transportControls.skipToNext()
                        else -> Unit
                    }
                }.onFailure {
                    IslandBus.update { it.copy(message = "再生中のアプリに操作を送れませんでした。") }
                }
            }
        }
    }

    private fun refreshSpectrumVolume() {
        val audio = getSystemService(AudioManager::class.java)
        val result = runCatching {
            val index = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (index == 0 || audio.isStreamMute(AudioManager.STREAM_MUSIC)) Pair(Float.NEGATIVE_INFINITY, true)
            else if (Build.VERSION.SDK_INT >= 33) {
                val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                val device = audio.getAudioDevicesForAttributes(attributes).firstOrNull()
                if (device == null) Pair(0f, true)
                else {
                    val isBluetooth = device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    val db = audio.getStreamVolumeDb(AudioManager.STREAM_MUSIC, index, device.type)
                    Pair(if (db.isFinite()) db else 0f, !isBluetooth)
                }
            } else Pair(0f, true)
        }.getOrDefault(Pair(0f, true))
        visualizerVolumeDb = result.first
        visualizerSoftwareVolume = result.second
    }

    private fun attachVisualizer(session: Int) {
        val generation = ++visualizerGeneration
        fftJob?.cancel()
        val revision = IslandBus.state.value.mediaRevision
        visualizer?.release(); visualizer = null
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            IslandBus.update { it.copy(source = "音声解析の許可が必要", message = "音声解析を許可するとスペクトラムが動きます。") }; return
        }
        try {
            scope.launch(Dispatchers.IO) { refreshSpectrumVolume() }
            visualizerRmsMb = null
            val analyzer = SpectrumAnalyzer(range = { SpectrumPreferences.options.value.range })
            val measurement = Visualizer.MeasurementPeakRms()
            var frames = 0; var lastRate = SystemClock.elapsedRealtime()
            var consecutiveRmsErrors = 0
            visualizer = Visualizer(session).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1]
                // Both routes use the same FFT + absolute RMS path. RMS is measured
                // before normalization; normalized FFT alone loses source dynamics.
                visualizerUsesRms = setMeasurementMode(Visualizer.MEASUREMENT_MODE_PEAK_RMS) == Visualizer.SUCCESS
                scalingMode = if (visualizerUsesRms) Visualizer.SCALING_MODE_NORMALIZED else Visualizer.SCALING_MODE_AS_PLAYED
                setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, rate: Int) = Unit
                    override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) {
                        if (fft != null && generation == visualizerGeneration && (session != 0 || revision == IslandBus.state.value.mediaRevision) && IslandBus.state.value.playing && !capturing.get()) {
                            // Visualizer callbacks arrive on the UI looper. Copy the
                            // reused buffer and keep blocking effect calls off it.
                            if (fftJob?.isActive == true) return
                            val data = fft.copyOf()
                            fftJob = scope.launch(Dispatchers.IO) {
                                if (generation != visualizerGeneration) return@launch
                                visualizerRmsStatus = if (visualizerUsesRms && v != null) {
                                    runCatching { v.getMeasurementPeakRms(measurement) }.getOrDefault(Visualizer.ERROR_INVALID_OPERATION)
                                } else Visualizer.ERROR_INVALID_OPERATION
                                val rms = if (visualizerUsesRms && visualizerRmsStatus == Visualizer.SUCCESS) measurement.mRms else null
                                visualizerRmsMb = rms
                                val levels = if (visualizerUsesRms && rms == null) {
                                    // Transient errors right after track switch / Visualizer attach are common;
                                    // only switch to AS_PLAYED after repeated failures and while disabled so
                                    // normalized FFT bytes are never decoded as AS_PLAYED.
                                    if (++consecutiveRmsErrors >= 10 && v != null) {
                                        val switched = runCatching {
                                            v.enabled = false
                                            val ok = v.setScalingMode(Visualizer.SCALING_MODE_AS_PLAYED) == Visualizer.SUCCESS
                                            v.enabled = true
                                            ok && v.scalingMode == Visualizer.SCALING_MODE_AS_PLAYED
                                        }.getOrDefault(false)
                                        if (switched) visualizerUsesRms = false
                                    }
                                    IslandBus.zeroLevels // discard the unmeasured normalized frame
                                } else {
                                    consecutiveRmsErrors = 0
                                    analyzer.visualizer(data, rate / 1000, rms, visualizerVolumeDb, visualizerSoftwareVolume)
                                }
                                ensureActive()
                                if (generation != visualizerGeneration || (session == 0 && revision != IslandBus.state.value.mediaRevision)) return@launch
                                IslandBus.update { it.copy(levels = levels) }
                                frames++; val now = SystemClock.elapsedRealtime()
                                if (now - lastRate >= 1000) {
                                    val fps = frames * 1000f / (now - lastRate)
                                    IslandBus.update { it.copy(analysisFps = fps) }
                                    frames = 0; lastRate = now
                                }
                            }
                        }
                    }
                }, Visualizer.getMaxCaptureRate(), false, true)
                enabled = true
            }
            IslandBus.update { it.copy(source = if (session == 0) "実音声 · 出力FFT（共有なし）" else "実音声 · セッションFFT", message = "") }
        } catch (_: Exception) {
            IslandBus.update { it.copy(source = "解析機能を使用できません", message = "この端末ではセッション解析を使用できません。「他アプリの音を解析」も試せます。") }
        }
    }

    private fun startCapture(code: Int, data: Intent) {
        stopCapture(); releasePlayer(); IslandBus.update { it.copy(local = false) }
        val sessionGen = synchronized(captureLock) { ++captureGeneration }
        // The mediaProjection FGS type must be active before obtaining the projection.
        val notification = Notification.Builder(this, "island").setSmallIcon(R.drawable.ic_island).setContentTitle("Island · 音声を解析中").setContentText("音声は端末内で解析され、保存・送信されません").setOngoing(true).build()
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        startForeground(1, notification, type)
        val pm = getSystemService(MediaProjectionManager::class.java)
        val token = checkNotNull(pm.getMediaProjection(code, data)) { "音声取得の許可を確認できませんでした" }
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                if (stopCapture(expectedGeneration = sessionGen)) {
                    IslandBus.update { it.copy(message = "音声取得が終了しました。再開するにはもう一度許可してください。") }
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
            check(audio.state == AudioRecord.STATE_INITIALIZED) { "音声取得を初期化できませんでした" }
            audio.startRecording()
            capturing.set(true)
            IslandBus.update { it.copy(capture = true, source = "実音声 · 再生音声FFT", message = "音楽アプリで曲を再生してください。取得を許可した音声に反応します。") }
            val worker = Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
                val analyzer = SpectrumAnalyzer(range = { SpectrumPreferences.options.value.range })
                val ring = ShortArray(4096); val pcm = ShortArray(4096); val hop = ShortArray(800)
                try {
                    var offset = 0; var written = 0; var filled = 0; var frames = 0; var lastRate = SystemClock.elapsedRealtime()
                    while (capturing.get() && captureGeneration == sessionGen && !Thread.currentThread().isInterrupted) {
                        val count = audio.read(hop, offset, hop.size - offset, AudioRecord.READ_BLOCKING)
                        if (count <= 0) {
                            if (capturing.get() && captureGeneration == sessionGen) throw IllegalStateException("音声取得が中断されました")
                            break
                        }
                        if (captureGeneration != sessionGen || !capturing.get()) break
                        offset += count
                        if (offset == hop.size) {
                            for (sample in hop) { ring[written] = sample; written = (written + 1) and 4095 }
                            filled = minOf(4096, filled + hop.size)
                            offset = 0
                            if (filled < 4096) continue
                            System.arraycopy(ring, written, pcm, 0, 4096 - written)
                            System.arraycopy(ring, 0, pcm, 4096 - written, written)
                            val levels = analyzer.pcm(pcm, 48000)
                            if (capturing.get() && captureGeneration == sessionGen) IslandBus.update { it.copy(levels = levels) }
                            frames++
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastRate >= 1000) {
                                val fps = frames * 1000f / (now - lastRate)
                                if (capturing.get() && captureGeneration == sessionGen) IslandBus.update { it.copy(analysisFps = fps) }
                                frames = 0; lastRate = now
                            }
                        }
                    }
                } catch (_: Exception) {
                    if (capturing.get() && captureGeneration == sessionGen) {
                        main.post {
                            if (stopCapture(expectedGeneration = sessionGen)) {
                                IslandBus.update { it.copy(message = "音声取得が中断されました。再度許可してください。") }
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
        // Stopping AudioRecord unblocks any in-flight READ_BLOCKING call so the worker exits cleanly before release.
        oldRecord?.let { runCatching { it.stop() } }
        if (oldThread != null && oldThread !== Thread.currentThread()) {
            oldThread.interrupt()
            runCatching { oldThread.join(400L) }
        }
        if (oldRecord != null && oldReleased.compareAndSet(false, true)) {
            runCatching { oldRecord.release() }
        }
        oldProjection?.let { token ->
            oldCallback?.let { runCatching { token.unregisterCallback(it) } }
            runCatching { token.stop() }
        }
        IslandBus.update { it.copy(capture = false, source = if (player != null) it.source else "待機中", levels = List(9) { 0f }) }
        foreground()
        return true
    }

    private fun releasePlayer() {
        visualizerGeneration++
        fftJob?.cancel()
        visualizer?.let { runCatching { it.release() } }; visualizer = null
        player?.let { runCatching { it.release() } }; player = null
        localSession?.release(); localSession = null
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }; focus = null
        IslandBus.update {
            it.copy(playing = false, sourcePackage = if (it.local) "" else it.sourcePackage, levels = List(9) { 0f })
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) { super.onConfigurationChanged(newConfig); overlay?.reposition() }
    override fun dump(fd: java.io.FileDescriptor?, writer: java.io.PrintWriter, args: Array<out String>?) {
        val state = IslandBus.state.value
        writer.println("overlay=${state.overlay} playing=${state.playing} capture=${state.capture} local=${state.local} statusBarConnected=${state.statusBarConnected} mediaBridge=${StatusBarControl.hasMediaBridge}")
        writer.println("overlayRequested=${overlayRequested(this)} notificationAccess=${MusicListener.hasAccess(this)} listenerConnected=${MusicListener.isConnected}")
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
        writer.println("positionMs=${state.position} source=${state.source} analysisFps=${state.analysisFps}")
        writer.println("levels=" + state.levels.joinToString(",") { "%.3f".format(java.util.Locale.ROOT, it) })
        writer.println(overlay?.diagnostics() ?: "overlay=off")
        writer.println("sourceAppForeground=" + PlaybackMath.hideForSource(state.sourcePackage, state.foregroundPackage) + " canSeek=${state.canSeek}")
        writer.println("foreground=${state.foregroundPackage} source=${state.sourcePackage}")
        writer.println("statusBarLatencyMs=${StatusBarControl.latencyMs}")
        writer.println("fftScaling=${if (visualizerUsesRms) "normalized+absoluteRms" else "asPlayed"} localAdbBusy=${LocalAdb.state.value.busy} localAdbError=${LocalAdb.state.value.errorType}")
        writer.println("fftRmsMb=$visualizerRmsMb fftRmsStatus=$visualizerRmsStatus outputVolumeDb=$visualizerVolumeDb")
        writer.println("paymentForeground=${DisplayPolicy.paymentForeground(state.foregroundPackage)}")
        writer.println("${MusicListener.diagnostics()} foregroundEventTime=${IslandBus.foregroundEventTime}")
    }
    override fun onDestroy() {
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
        IslandBus.update { it.copy(overlay = false, capture = false, playing = false, local = false, source = "待機中") }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
