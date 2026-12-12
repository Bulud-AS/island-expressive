package jp.bulud.island

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

internal data class NotificationListenerStatus(
    val permissionGranted: Boolean = false,
    val connected: Boolean = false,
    val retryAttempt: Int = 0,
)

internal fun notificationRebindBackoffMs(attempt: Int): Long = when {
    attempt <= 0 -> 0L
    attempt == 1 -> 1_000L
    attempt == 2 -> 3_000L
    attempt == 3 -> 8_000L
    attempt == 4 -> 20_000L
    attempt == 5 -> 45_000L
    else -> 60_000L
}

internal data class MediaQueueTrack(val id: Long, val title: String, val subtitle: String = "")

internal data class MediaQueueSnapshot(
    val token: MediaSession.Token,
    val tracks: List<MediaQueueTrack>,
    val activeId: Long,
    val selectable: Boolean,
)

internal fun usableMediaQueue(tracks: List<MediaQueueTrack>): List<MediaQueueTrack> =
    tracks.filter { it.id != -1L && it.title.isNotBlank() }.distinctBy { it.id }
        .takeIf { it.size > 1 }.orEmpty()

internal fun canSplitMusicAccessoryPanel(contentWidthDp: Float, queueSize: Int): Boolean =
    contentWidthDp >= 208f && queueSize > 1

/** Reads media sessions and supported navigation, clock, call and Wallet notifications. */
class MusicListener : NotificationListenerService() {
    companion object {
        internal const val AppleMusicPackage = "com.apple.android.music"
        @Volatile var current: MediaController? = null
            private set
        @Volatile private var instance: MusicListener? = null
        internal val isConnected: Boolean get() = instance != null
        private val statusMutable = MutableStateFlow(NotificationListenerStatus())
        internal val status: StateFlow<NotificationListenerStatus> = statusMutable
        private val playQueueMutable = MutableStateFlow<MediaQueueSnapshot?>(null)
        internal val playQueue: StateFlow<MediaQueueSnapshot?> = playQueueMutable

        internal fun refreshPlayQueue() {
            val listener = instance ?: return
            listener.handler.post {
                if (listener.connected) {
                    listener.entries.values.firstOrNull { it.id == listener.selectedId }?.reloadQueue()
                    listener.refresh()
                }
            }
        }

        internal fun selectQueueTrack(queue: MediaQueueSnapshot, id: Long) {
            val controller = current ?: return
            val latest = playQueueMutable.value ?: return
            if (IslandBus.state.value.local || controller.sessionToken != queue.token || latest.token != queue.token ||
                !latest.selectable || id == latest.activeId || latest.tracks.none { it.id == id }
            ) return
            runCatching { controller.transportControls.skipToQueueItem(id) }
                .onFailure { Log.w("IslandMusicListener", "Could not select a queue track", it) }
        }
        private val rebindLock = Any()
        private val rebindHandler = Handler(Looper.getMainLooper())
        private var rebindAttempt = 0
        private var lastRebindAttemptAt = 0L
        private var lastComponentToggleAt = 0L
        @Volatile private var diagnostic = "sessions=0 selected=none"
        private data class PendingSeek(val token: MediaSession.Token, val position: Long, val startedAt: Long)
        private var pendingSeek: PendingSeek? = null
        fun diagnostics() = diagnostic
        internal fun hasAccess(context: Context): Boolean = runCatching {
            context.getSystemService(NotificationManager::class.java)
                .isNotificationListenerAccessGranted(ComponentName(context, MusicListener::class.java))
        }.getOrDefault(false)

        internal fun refreshStatus(context: Context): NotificationListenerStatus {
            val granted = hasAccess(context)
            val connected = isConnected
            val next = NotificationListenerStatus(
                permissionGranted = granted,
                connected = connected,
                retryAttempt = if (connected || !granted) 0 else rebindAttempt,
            )
            statusMutable.value = next
            return next
        }

        internal fun rebindIfGranted(context: Context) {
            ensureConnected(context, forceImmediate = true)
        }

        internal fun ensureConnected(context: Context, forceImmediate: Boolean = false) {
            val appCtx = context.applicationContext
            val granted = hasAccess(appCtx)
            if (!granted) {
                synchronized(rebindLock) {
                    rebindAttempt = 0
                    lastRebindAttemptAt = 0L
                }
                statusMutable.value = NotificationListenerStatus(permissionGranted = false, connected = false, retryAttempt = 0)
                return
            }
            if (isConnected) {
                synchronized(rebindLock) {
                    rebindAttempt = 0
                }
                statusMutable.value = NotificationListenerStatus(permissionGranted = true, connected = true, retryAttempt = 0)
                return
            }
            val now = SystemClock.elapsedRealtime()
            val shouldAttempt: Boolean
            val attemptNumber: Int
            val shouldToggleComponent: Boolean
            synchronized(rebindLock) {
                val waitMs = if (forceImmediate) 0L else notificationRebindBackoffMs(rebindAttempt)
                if (!forceImmediate && lastRebindAttemptAt > 0L && now - lastRebindAttemptAt < waitMs) {
                    shouldAttempt = false
                    attemptNumber = rebindAttempt
                    shouldToggleComponent = false
                } else {
                    rebindAttempt = (rebindAttempt + 1).coerceAtMost(8)
                    lastRebindAttemptAt = now
                    attemptNumber = rebindAttempt
                    shouldAttempt = true
                    shouldToggleComponent = attemptNumber >= 3 && (now - lastComponentToggleAt >= 60_000L)
                    if (shouldToggleComponent) lastComponentToggleAt = now
                }
            }
            statusMutable.value = NotificationListenerStatus(
                permissionGranted = true,
                connected = false,
                retryAttempt = attemptNumber,
            )
            if (!shouldAttempt) return
            val component = ComponentName(appCtx, MusicListener::class.java)
            if (shouldToggleComponent) {
                // On OEM ROMs (e.g. MagicOS) a killed listener can stay wedged until toggled.
                runCatching {
                    val pm = appCtx.packageManager
                    pm.setComponentEnabledSetting(
                        component,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP,
                    )
                    pm.setComponentEnabledSetting(
                        component,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP,
                    )
                }.onFailure { Log.w("IslandMusicListener", "Component toggle rebind failed", it) }
            }
            runCatching {
                requestRebind(component)
            }.onFailure { Log.w("IslandMusicListener", "Could not rebind notification listener", it) }
            val nextDelay = notificationRebindBackoffMs(attemptNumber).coerceAtLeast(1_000L)
            rebindHandler.removeCallbacksAndMessages(rebindLock)
            rebindHandler.postDelayed(
                { if (!isConnected) ensureConnected(appCtx, forceImmediate = false) },
                rebindLock,
                nextDelay,
            )
        }
        internal fun controlCall(call: CallActivity, control: CallControl): Boolean =
            instance?.calls?.perform(call, control) == true
        internal fun expectSeek(controller: MediaController, position: Long) {
            pendingSeek = PendingSeek(controller.sessionToken, position, SystemClock.elapsedRealtime())
        }
        internal fun clearExpectedSeek() { pendingSeek = null }

        internal fun isSeekPending(controller: MediaController, target: Long, duration: Long): Boolean {
            val pending = pendingSeek ?: return false
            if (pending.token != controller.sessionToken || pending.position != target) return false
            position(controller, duration)
            return pendingSeek === pending
        }

        internal fun position(controller: MediaController?, duration: Long, fallback: Long = 0L): Long {
            val playback = controller?.playbackState ?: return fallback
            val now = SystemClock.elapsedRealtime()
            val actual = SessionSelection.position(playback.position, playback.lastPositionUpdateTime, now,
                playback.playbackSpeed, SessionSelection.playing(playback.state), duration)
            val pending = pendingSeek ?: return actual
            if (pending.token != controller.sessionToken || now - pending.startedAt >= 1500L ||
                (playback.lastPositionUpdateTime >= pending.startedAt && abs(actual - pending.position) <= 750L)
            ) {
                pendingSeek = null
                return actual
            }
            return pending.position
        }
        fun refreshNavigation() {
            val listener = instance ?: return
            listener.handler.post {
                if (!listener.connected) return@post
                if (!MapSyncPreferences.isEnabled(listener)) {
                    listener.clearNavigationIfLive()
                } else {
                    runCatching { listener.activeNotifications.orEmpty().forEach(listener::inspectNavigation) }
                }
            }
        }
        fun isNavigationKeyActive(key: String?): Boolean {
            if (key == null) return false
            val listener = instance ?: return false
            return listener.activeNavKey == key && IslandBus.state.value.navigation.active && !IslandBus.state.value.navigation.demo
        }
        fun cancelActiveNavigation(): Boolean {
            val listener = instance ?: return false
            val key = listener.activeNavKey ?: return false
            return runCatching {
                listener.cancelNotification(key)
                true
            }.getOrDefault(false)
        }
    }
    private lateinit var sessions: MediaSessionManager
    private val handler = Handler(Looper.getMainLooper())
    private val calls by lazy { CallNotifications(this, handler) }
    private val entries = linkedMapOf<MediaSession.Token, Entry>()
    private val notificationTokens = mutableMapOf<String, MediaSession.Token>()
    private var activeNavKey: String? = null
    private val clockNotifications = mutableMapOf<String, ClockActivity>()
    private val recentWalletPurchases = linkedMapOf<String, Long>()
    private val destroyed = mutableSetOf<MediaSession.Token>()
    private val liveFeed by lazy { LiveFeed(this) }
    private var connected = false
    private var nextId = 0L
    private var selectedId: Long? = null
    private var revision = 0L
    private var spectrumTrack: Triple<String, String, String>? = null
    private var reconciledAt = 0L
    private inner class Entry(val controller: MediaController, var rank: Int) {
        val id = ++nextId
        var metadata = controller.metadata
        var playback = controller.playbackState
        var startedAt = 0L
        val lyricTimeline = PlayerLyricTimeline<Triple<String, String, String>>()
        var queueTracks: List<MediaQueueTrack> = emptyList()
            private set
        fun reloadQueue() = setQueue(runCatching { controller.queue }.getOrNull())

        private fun setQueue(queue: List<MediaSession.QueueItem>?) {
            queueTracks = usableMediaQueue(queue.orEmpty().mapNotNull { item ->
                val description = item.description
                val title = description.title?.toString()?.trim().orEmpty()
                if (title.isBlank()) null
                else MediaQueueTrack(item.queueId, title, description.subtitle?.toString()?.trim().orEmpty())
            })
        }
        private var cachedMetadata: MediaMetadata? = null
        private var cachedArtMaxPx = -1
        private var cachedRawArt: Bitmap? = null
        private var cachedScaledArt: Bitmap? = null
        val callback = object : MediaController.Callback() {
            override fun onMetadataChanged(value: MediaMetadata?) { metadata = value; refresh() }
            override fun onPlaybackStateChanged(value: PlaybackState?) { observe(value); refresh() }
            override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) {
                if (entries[controller.sessionToken] === this@Entry) {
                    setQueue(queue)
                    if (selectedId == id) refresh()
                }
            }
            override fun onSessionDestroyed() {
                val token = controller.sessionToken
                if (entries[token] === this@Entry) {
                    destroyed += token; entries.remove(token)
                    runCatching { controller.unregisterCallback(this) }
                    reconcile()
                }
            }
        }
        fun observe(value: PlaybackState?) {
            if (SessionSelection.playing(value?.state ?: 0) && !SessionSelection.playing(playback?.state ?: 0)) startedAt = SystemClock.elapsedRealtime()
            playback = value
        }
        fun resolveArtwork(maxPx: Int): Bitmap? {
            val currentMeta = metadata
            if (currentMeta === cachedMetadata && maxPx == cachedArtMaxPx) {
                return cachedScaledArt
            }
            val raw = currentMeta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: currentMeta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: currentMeta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            val prevRaw = cachedRawArt
            if (maxPx == cachedArtMaxPx && raw != null && prevRaw != null &&
                (raw === prevRaw || (raw.width == prevRaw.width && raw.height == prevRaw.height && runCatching { raw.sameAs(prevRaw) }.getOrDefault(false)))
            ) {
                cachedMetadata = currentMeta
                return cachedScaledArt
            }
            val scaled = scaleArtworkIfNeeded(raw, maxPx)
            cachedMetadata = currentMeta
            cachedArtMaxPx = maxPx
            cachedRawArt = raw
            cachedScaledArt = scaled
            return scaled
        }
    }
    private val sessionListener = MediaSessionManager.OnActiveSessionsChangedListener { reconcile() }
    private val poll = object : Runnable {
        override fun run() {
            if (!connected) return
            if (SystemClock.elapsedRealtime() - reconciledAt >= 2000) reconcile() else refresh()
            handler.postDelayed(this, 500)
        }
    }
    override fun onListenerConnected() {
        if (connected) return
        connected = true
        instance = this
        synchronized(rebindLock) {
            rebindAttempt = 0
            rebindHandler.removeCallbacksAndMessages(rebindLock)
        }
        statusMutable.value = NotificationListenerStatus(permissionGranted = true, connected = true, retryAttempt = 0)
        IslandService.restoreIfRequested(this)
        LocalAdb.autoConnect(this)
        sessions = getSystemService(MediaSessionManager::class.java)
        sessions.addOnActiveSessionsChangedListener(sessionListener, ComponentName(this, javaClass), handler)
        runCatching {
            val notifications = activeNotifications.orEmpty()
            liveFeed.start(notifications)
            calls.initialize(notifications)
            notifications.forEach {
                readToken(it)?.let { token -> notificationTokens[it.key] = token }
                inspectNavigation(it)
                inspectClock(it)
            }
        }
        reconcile()
        handler.postDelayed(poll, 500)
    }
    private fun inspectNavigation(sbn: StatusBarNotification) {
        if (!MapSyncPreferences.isEnabled(this)) return
        if (!NavigationParser.isSupported(sbn.packageName)) return
        val parsed = NavigationParser.fromNotification(this, sbn) ?: return
        activeNavKey = sbn.key
        NavigationIntentHolder.pendingIntent = sbn.notification.contentIntent
        IslandBus.update { it.copy(navigation = parsed) }
    }
    private fun clearNavigationIfLive() {
        activeNavKey = null
        NavigationIntentHolder.clear()
        NavigationParser.resetTracker()
        IslandBus.update { old -> if (old.navigation.active && !old.navigation.demo) old.copy(navigation = NavigationState()) else old }
    }
    private fun inspectClock(sbn: StatusBarNotification) {
        if (sbn.packageName != ClockNotification.PACKAGE) return
        val clock = runCatching { ClockNotification.read(this, sbn, clockNotifications[sbn.key]) }.getOrNull()
        if (clock != null) {
            clockNotifications[sbn.key] = clock
            publishClock()
        } else if (clockNotifications.remove(sbn.key) != null) {
            publishClock()
        }
    }
    private fun publishClock() {
        val active = clockNotifications.values.groupBy { it.kind }.values.map { candidates ->
            candidates.maxWith(compareBy<ClockActivity>({ it.finished }, { it.running }, { it.sampledAtMs }))
        }.sortedBy { it.kind.ordinal }
        IslandBus.update { it.copy(clocks = active) }
    }
    private fun readToken(sbn: StatusBarNotification): MediaSession.Token? = runCatching {
        val extras = sbn.notification.extras
        if (Build.VERSION.SDK_INT >= 33) extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        else @Suppress("DEPRECATION") (extras.getParcelable(Notification.EXTRA_MEDIA_SESSION) as? MediaSession.Token)
    }.getOrNull()
    private fun inspectWalletPurchase(sbn: StatusBarNotification) {
        if (!IslandBus.state.value.overlay || !WalletPurchase.isEnabled(this)) return
        if (!getSystemService(PowerManager::class.java).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked
        ) return
        if (System.currentTimeMillis() - sbn.postTime !in 0L..10_000L) return
        val notification = sbn.notification
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val timestamp = notification.`when`.takeIf { it > 0L } ?: sbn.postTime
        if (recentWalletPurchases[sbn.key] == timestamp) return
        val amount = runCatching {
            val extras = notification.extras
            WalletPurchase.yenAmount(
                extras.getCharSequence(Notification.EXTRA_TITLE),
                extras.getCharSequence(Notification.EXTRA_TEXT),
                extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            )
        }.getOrNull() ?: return
        recentWalletPurchases[sbn.key] = timestamp
        if (recentWalletPurchases.size > 16) recentWalletPurchases.remove(recentWalletPurchases.keys.first())
        publishNfcNotice(this, NfcNotice.walletPurchase(amount, this))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (!connected || sbn == null) return
        liveFeed.post(sbn)
        if (sbn.packageName == WalletPurchase.PACKAGE) {
            if (sbn.notification.channelId == WalletPurchase.CHANNEL) {
                handler.post { if (connected) inspectWalletPurchase(sbn) }
            }
            return
        }
        if (sbn.notification.category == Notification.CATEGORY_CALL ||
            sbn.packageName == IslandBus.state.value.call?.sourcePackage ||
            runCatching {
                sbn.notification.extras.getString(Notification.EXTRA_TEMPLATE) == "android.app.Notification\$CallStyle"
            }.getOrDefault(false)
        ) {
            handler.post { if (connected) calls.update(sbn) }
        }
        if (sbn.packageName == ClockNotification.PACKAGE) {
            handler.post { if (connected) inspectClock(sbn) }
            return
        }
        if (NavigationParser.isSupported(sbn.packageName)) {
            handler.post { if (connected) inspectNavigation(sbn) }
        }
        val token = readToken(sbn) ?: return
        handler.post {
            if (!connected) return@post
            val previous = notificationTokens.put(sbn.key, token)
            if (previous != token || token !in entries) reconcile() else refresh()
        }
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        if (sbn == null) return
        liveFeed.remove(sbn.key)
        handler.post {
            if (connected) calls.remove(sbn.key, reason == REASON_APP_CANCEL || reason == REASON_APP_CANCEL_ALL)
            if (sbn.key == activeNavKey) clearNavigationIfLive()
            if (clockNotifications.remove(sbn.key) != null) publishClock()
            if (notificationTokens.remove(sbn.key) != null && connected) reconcile()
        }
    }
    private fun reconcile() {
        if (!connected || !::sessions.isInitialized) return
        reconciledAt = SystemClock.elapsedRealtime()
        val active = try { sessions.getActiveSessions(ComponentName(this, javaClass)) } catch (_: SecurityException) { emptyList() }
        val candidates = linkedMapOf<MediaSession.Token, MediaController>()
        active.forEach { if (it.packageName != packageName) candidates[it.sessionToken] = it }
        notificationTokens.values.forEach { token ->
            if (token !in candidates) runCatching { MediaController(this, token) }.getOrNull()?.takeIf { it.packageName != packageName }?.let { candidates[token] = it }
        }
        destroyed.retainAll(candidates.keys)
        val removed = entries.keys.filter { it !in candidates || it in destroyed }
        removed.forEach { key -> entries.remove(key)?.let { runCatching { it.controller.unregisterCallback(it.callback) } } }
        candidates.entries.forEachIndexed { rank, (token, controller) ->
            val existing = entries[token]
            if (existing != null) {
                existing.rank = rank
            } else if (token !in destroyed) {
                runCatching {
                    Entry(controller, rank).also { entry -> entries[token] = entry; controller.registerCallback(entry.callback, handler) }
                }
            }
        }
        refresh()
    }
    private fun text(metadata: MediaMetadata?, vararg keys: String) = keys.asSequence().mapNotNull { metadata?.getString(it)?.takeIf(String::isNotBlank) }.firstOrNull().orEmpty()
    private fun refresh() {
        if (!connected) return
        entries.values.forEach { it.observe(it.controller.playbackState) }
        val id = SessionSelection.choose(entries.values.map { SessionCandidate(it.id, it.playback?.state ?: 0, it.playback?.lastPositionUpdateTime ?: 0, it.startedAt, it.rank) }, selectedId)
        val sessionChanged = id != selectedId
        if (sessionChanged) { selectedId = id; revision++; spectrumTrack = null }
        val entry = entries.values.firstOrNull { it.id == id }
        current = entry?.controller
        if (sessionChanged) entry?.reloadQueue()
        playQueueMutable.value = entry?.takeIf { it.queueTracks.isNotEmpty() }?.let {
            MediaQueueSnapshot(
                it.controller.sessionToken, it.queueTracks, it.playback?.activeQueueItemId ?: -1L,
                ((it.playback?.actions ?: 0L) and PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM) != 0L,
            )
        }
        diagnostic = "sessions=${entries.size} selected=${entry?.controller?.packageName ?: "none"} playbackState=${entry?.playback?.state ?: 0} mediaActions=${entry?.playback?.actions ?: 0L} notificationTokens=${notificationTokens.size} mediaRevision=$revision"
        if (IslandBus.state.value.local) return
        val metadata = entry?.metadata
        val playback = entry?.playback
        val playing = SessionSelection.playing(playback?.state ?: 0)
        val title = text(metadata, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist = text(metadata, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val track = if (title.isNotBlank()) Triple(
            text(metadata, MediaMetadata.METADATA_KEY_MEDIA_ID), title, artist,
        ) else null
        val trackChanged = sessionChanged || (track != null && track != spectrumTrack)
        if (track != null) spectrumTrack = track
        val composer = text(metadata, MediaMetadata.METADATA_KEY_COMPOSER).ifBlank { artist }
        val duration = (metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0).coerceAtLeast(0)
        val fromAppleMusic = entry?.controller?.packageName == AppleMusicPackage
        val isAppleMusic = playback != null && fromAppleMusic
        val localizedTitle = if (fromAppleMusic) {
            LyricsRepository.appleMusicDisplayTitle(
                title, text(metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE), artist,
            )
        } else ""
        val actions = playback?.actions ?: 0L
        val scaledArt = entry?.resolveArtwork(PerformancePreferences.mode.value.maxArtworkPx)
        IslandBus.update { old -> old.copy(
            title = if (entry == null) "" else title.ifBlank { IslandLanguage.text(this, R.string.loading_playback_info) },
            localizedTrackTitle = localizedTitle,
            lyricAlternateTitle = text(metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE).ifBlank { localizedTitle },
            appleCatalogId = if (fromAppleMusic) LyricsRepository.appleCatalogSongId(
                text(metadata, MediaMetadata.METADATA_KEY_MEDIA_ID), text(metadata, MediaMetadata.METADATA_KEY_MEDIA_URI),
            ) else null,
            lyricClock = entry?.lyricTimeline?.update(
                track,
                playback?.takeIf { it.position >= 0 }?.let {
                    val rate = if (it.state == PlaybackState.STATE_PLAYING) {
                        it.playbackSpeed.takeIf { speed -> speed.isFinite() && speed > 0f } ?: 1f
                    } else 0f
                    PlayerLyricSample(it.position, it.lastPositionUpdateTime, rate, duration)
                },
                SystemClock.elapsedRealtime(),
            ),
            artist = artist, composer = composer,
            albumTitle = text(metadata, MediaMetadata.METADATA_KEY_ALBUM),
            artwork = scaledArt,
            playing = playing,
            position = position(entry?.controller, duration),
            duration = duration, sourcePackage = entry?.controller?.packageName.orEmpty(), mediaRevision = revision,
            spectrumTrackChangedAtMs = if (trackChanged) {
                maxOf(SystemClock.elapsedRealtime(), old.spectrumTrackChangedAtMs + 1)
            } else old.spectrumTrackChangedAtMs,
            canSeek = playback != null && PlaybackMath.canSeek(
                duration, playback.position, actions and PlaybackState.ACTION_SEEK_TO != 0L, isAppleMusic,
            ),
            canSkipPrevious = PlaybackMath.canSkip(duration, actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L, isAppleMusic),
            canSkipNext = PlaybackMath.canSkip(duration, actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L, isAppleMusic),
        ) }
    }
    private fun disconnect() {
        liveFeed.stop()
        connected = false; if (instance === this) instance = null; handler.removeCallbacksAndMessages(null)
        statusMutable.value = NotificationListenerStatus(
            permissionGranted = hasAccess(this),
            connected = false,
            retryAttempt = rebindAttempt,
        )
        if (::sessions.isInitialized) runCatching { sessions.removeOnActiveSessionsChangedListener(sessionListener) }
        entries.values.forEach { runCatching { it.controller.unregisterCallback(it.callback) } }
        entries.clear(); notificationTokens.clear(); destroyed.clear(); selectedId = null; current = null; spectrumTrack = null
        clearExpectedSeek()
        playQueueMutable.value = null
        clearNavigationIfLive()
        clockNotifications.clear()
        publishClock()
        calls.clear()
        diagnostic = "sessions=0 selected=none disconnected=true"
        if (!IslandBus.state.value.local) IslandBus.update {
            it.copy(playing = false, sourcePackage = "", title = IslandLanguage.text(this, R.string.music_disconnected), artwork = null,
                lyricAlternateTitle = "", appleCatalogId = null, lyricClock = null, albumTitle = "",
                canSeek = false, canSkipPrevious = false, canSkipNext = false)
        }
    }
    override fun onListenerDisconnected() {
        disconnect()
        rebindIfGranted(this)
    }
    override fun onDestroy() { disconnect(); super.onDestroy() }
}
