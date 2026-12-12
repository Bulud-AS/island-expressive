@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.NfcManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.text.Normalizer

internal enum class IslandTab(val label: Int, val shortLabel: Int = label) {
    Home(R.string.home),
    Design(R.string.customize, R.string.design),
    Connect(R.string.connections, R.string.connect_navigation),
    Debug(R.string.debug),
    General(R.string.general),
}

internal enum class DesignCategory(val label: Int) {
    Overview(R.string.customize), Appearance(R.string.palette),
    Typography(R.string.typography),
    Geometry(R.string.position_and_size), Motion(R.string.display_and_motion),
    Album(R.string.album_frame), Spectrum(R.string.spectrum), Lyrics(R.string.lyrics_settings),
    Music(R.string.music), Maps(R.string.maps), Clock(R.string.timer_stopwatch), Payment(R.string.payment),
}

private const val NfcDemoAmountPreference = "nfc_demo_amount_yen"
private const val DefaultNfcDemoAmount = 1_280L
private const val MaxNfcDemoAmount = 999_999_999L

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(IslandLanguage.localizedContext(newBase))
    }

    private var pendingAudio: (() -> Unit)? = null
    private var pendingOverlay = false
    private var pendingPreview: IslandPreview? = null
    private val nfcAdapter by lazy { getSystemService(NfcManager::class.java)?.defaultAdapter }
    private var nfcReading by mutableStateOf(false)
    private var nfcScanGeneration = 0
    private var nfcScanTimeout: Job? = null
    private var permissionsVersion by mutableIntStateOf(0)
    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        permissionsVersion++
        if (allowed) {
            IslandService.current?.onAudioPermissionGranted()
            pendingAudio?.invoke()
        } else IslandBus.update { it.copy(message = IslandLanguage.text(this, R.string.audio_permission_needed)) }
        pendingAudio = null
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        permissionsVersion++
        if (allowed) ReleaseUpdates.schedule(this)
    }
    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        permissionsVersion++
        if (allowed) IslandService.current?.onBluetoothPermissionGranted()
    }
    private val files = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            withAudio { startForegroundService(Intent(this, IslandService::class.java).setAction(IslandService.PLAY).setData(uri)) }
        }
    }
    private val projection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            startForegroundService(Intent(this, IslandService::class.java).setAction(IslandService.CAPTURE).putExtra("code", result.resultCode).putExtra("projection", result.data))
        } else IslandBus.update { it.copy(message = IslandLanguage.text(this, R.string.capture_not_started)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SpectrumPreferences.bind(this)
        AlbumFramePreferences.bind(this)
        PaymentBackgroundPreferences.bind(this)
        FontStylePreferences.bind(this)
        IslandMotionPreferences.bind(this)
        PerformancePreferences.bind(this)
        LyricsPreferences.bind(this)
        IslandPanelPreferences.bind(this)
        if (!IslandBus.state.value.overlay) StatusBarControl.restore(this)
        enableEdgeToEdge()
        setContent { App() }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        val oldLocales = resources.configuration.locales
        super.onConfigurationChanged(newConfig)
        if (Build.VERSION.SDK_INT >= 33 && oldLocales != newConfig.locales) {
            FontStylePreferences.refreshLanguage(this)
        }
    }

    override fun onResume() {
        super.onResume()
        ReleaseUpdates.schedule(this)
        permissionsVersion++
        IslandService.current?.onHostActivityTransition()
        IslandBus.foreground(packageName)
        MusicListener.rebindIfGranted(this)
        if (AccessibilityControl.isSuspendedForPayPay(this)) {
            AccessibilityControl.resumeAfterPayPay(this)
            if (IslandBus.state.value.overlay) IslandService.send(this, IslandService.POSITION)
        }
        LocalAdb.autoConnect(this)
        if (pendingOverlay) {
            pendingOverlay = false
            val sample = pendingPreview
            pendingPreview = null
            if (Settings.canDrawOverlays(this)) {
                if (sample != null) IslandBus.update { it.copy(preview = sample) }
                IslandService.send(this, IslandService.START)
            }
        } else {
            IslandService.restoreIfRequested(this)
        }
    }

    override fun onPause() {
        stopNfcScan()
        IslandService.current?.onHostActivityTransition()
        super.onPause()
    }

    private fun withAudio(action: () -> Unit) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) action()
        else { pendingAudio = action; requestAudioPermission() }
    }

    private fun requestAudioPermission() {
        val permission = Manifest.permission.RECORD_AUDIO
        val prefs = getSharedPreferences("island", MODE_PRIVATE)
        val requested = prefs.getBoolean("audio_permission_requested", false)
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED ||
            (requested && !shouldShowRequestPermissionRationale(permission))
        ) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } else {
            prefs.edit().putBoolean("audio_permission_requested", true).apply()
            audioPermission.launch(permission)
        }
    }

    private fun requestNotificationsPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val prefs = getSharedPreferences("island", MODE_PRIVATE)
        val requested = prefs.getBoolean("notifications_permission_requested", false)
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED ||
            (requested && !shouldShowRequestPermissionRationale(permission))
        ) {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        } else {
            prefs.edit().putBoolean("notifications_permission_requested", true).apply()
            notifications.launch(permission)
        }
    }

    private fun requestBluetoothPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val permission = Manifest.permission.BLUETOOTH_CONNECT
        val prefs = getSharedPreferences("island", MODE_PRIVATE)
        val requested = prefs.getBoolean("bluetooth_permission_requested", false)
        if (hasBluetoothConnectionPermission(this) || (requested && !shouldShowRequestPermissionRationale(permission))) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } else {
            prefs.edit().putBoolean("bluetooth_permission_requested", true).apply()
            bluetoothPermission.launch(permission)
        }
    }

    private fun enableOverlay() {
        if (Settings.canDrawOverlays(this)) IslandService.send(this@MainActivity, IslandService.START)
        else { pendingOverlay = true; startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
    }

    private fun showPreview(sample: IslandPreview?) {
        if (sample != null && !Settings.canDrawOverlays(this)) {
            pendingPreview = sample
            enableOverlay()
            return
        }
        IslandBus.update { it.copy(preview = sample) }
        if (sample != null && !IslandBus.state.value.overlay) enableOverlay()
    }

    private fun showNfcNotice(notice: NfcNotice) {
        if (!Settings.canDrawOverlays(this)) {
            enableOverlay()
            return
        }
        publishNfcNotice(this, notice)
        if (!IslandBus.state.value.overlay) enableOverlay()
    }

    private fun showBluetoothDemo(kind: BluetoothKind) {
        if (!Settings.canDrawOverlays(this)) {
            enableOverlay()
            return
        }
        if (!IslandBus.state.value.overlay) enableOverlay()
        val charge = when (kind) {
            BluetoothKind.Earbuds -> 82
            BluetoothKind.Headphones -> 64
            else -> null
        }
        val details = if (kind == BluetoothKind.Earbuds) BluetoothDeviceDetails(earbuds = true, left = 82, right = 76) else null
        val demoName = when (kind) {
            BluetoothKind.Earbuds -> "Earbuds"
            BluetoothKind.Headphones -> "Headphones"
            BluetoothKind.Speaker -> "Speaker"
            BluetoothKind.Audio -> "Bluetooth audio"
            BluetoothKind.Other -> "Bluetooth device"
        }
        IslandBus.update { it.withBluetoothNotice(BluetoothNotice(demoName, charge, kind, details = details)) }
    }

    private fun toggleNfcScan() {
        if (nfcReading) {
            stopNfcScan()
            return
        }
        val adapter = nfcAdapter ?: return
        if (!adapter.isEnabled) {
            IslandBus.update { it.copy(message = IslandLanguage.text(this, R.string.enable_nfc_in_settings)) }
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            enableOverlay()
            return
        }
        val scan = ++nfcScanGeneration
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        try {
            adapter.enableReaderMode(this, { tag ->
                runOnUiThread {
                    if (nfcReading && nfcScanGeneration == scan) {
                        stopNfcScan()
                        showNfcNotice(NfcNotice.fromTag(tag, this))
                    }
                }
            }, flags, null)
            nfcReading = true
            IslandBus.update { it.copy(message = "") }
            nfcScanTimeout = lifecycleScope.launch {
                delay(20_000L)
                stopNfcScan()
            }
        } catch (_: IllegalStateException) {
            IslandBus.update { it.copy(message = IslandLanguage.text(this, R.string.nfc_scan_failed)) }
        } catch (_: UnsupportedOperationException) {
            IslandBus.update { it.copy(message = IslandLanguage.text(this, R.string.nfc_scan_unavailable)) }
        }
    }

    private fun stopNfcScan() {
        if (!nfcReading) return
        nfcReading = false
        nfcScanTimeout?.cancel()
        nfcScanTimeout = null
        nfcAdapter?.disableReaderMode(this)
    }

    @Composable
    private fun App() {
        val prefs = remember { getSharedPreferences("island", MODE_PRIVATE) }
        var reduced by remember { mutableStateOf(prefs.getBoolean("reduce", false)) }
        var aurora by remember { mutableStateOf(prefs.getBoolean("aurora_bg", false)) }
        var animationBlur by remember { mutableStateOf(prefs.getBoolean(IslandAnimationBlurPreference, false)) }
        var hideIcons by remember { mutableStateOf(prefs.getBoolean("hide_status_icons", true)) }
        var mapSync by remember { mutableStateOf(MapSyncPreferences.isEnabled(this)) }
        var walletAmount by remember { mutableStateOf(WalletPurchase.isEnabled(this)) }
        var theme by remember { mutableStateOf(SettingsTheme.from(prefs.getString(SettingsThemePreference, null))) }
        var palette by remember { mutableStateOf(SettingsPalette.from(prefs.getString(SettingsPalettePreference, null))) }
        var showOnboarding by rememberSaveable {
            @Suppress("DEPRECATION")
            val info = packageManager.getPackageInfo(packageName, 0)
            mutableStateOf(!prefs.getBoolean(SettingsOnboardingPreference, false) && info.firstInstallTime == info.lastUpdateTime)
        }
        fun selectPalette(value: SettingsPalette) {
            palette = value
            prefs.edit().putString(SettingsPalettePreference, value.name).apply()
            if (IslandBus.state.value.overlay) IslandService.send(this, IslandService.POSITION)
        }
        val dark = when (theme) {
            SettingsTheme.System -> isSystemInDarkTheme()
            SettingsTheme.Light -> false
            SettingsTheme.Dark -> true
        }
        val scheme = settingsColorScheme(this, palette, dark)
        val reduceMotion = reduced || !ValueAnimator.areAnimatorsEnabled()
        LaunchedEffect(dark) {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }

        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = if (reduceMotion) MotionScheme.standard() else MotionScheme.expressive(),
            typography = IslandTypography,
        ) {
            CompositionLocalProvider(
                LocalReducedMotion provides reduceMotion,
                LocalStyle provides rememberSettingsStyle(prefs),
            ) {
                var selectedTab by rememberSaveable { mutableStateOf(IslandTab.Home) }
                var designCategory by rememberSaveable { mutableStateOf(DesignCategory.Overview) }
                val stateFlow = remember(selectedTab) {
                    IslandBus.state.map { s ->
                        if (selectedTab == IslandTab.Home) {
                            s.copy(analysisFps = 0f, expanded = false)
                        } else {
                            s.copy(
                                position = 0L,
                                levels = IslandBus.zeroLevels,
                                analysisFps = 0f,
                                expanded = false,
                                preview = s.preview?.let { p -> p.copy(music = p.music?.copy(position = 0L)) },
                            )
                        }
                    }.distinctUntilChanged()
                }
                val state by stateFlow.collectAsStateWithLifecycle(initialValue = IslandBus.state.value)
                val spectrum by SpectrumPreferences.options.collectAsState()

                var top by remember { mutableFloatStateOf(prefs.getFloat("top", DefaultIslandTopDp)) }
                var width by remember { mutableFloatStateOf(prefs.getFloat("width", 208f)) }
                var horizontal by remember { mutableFloatStateOf(prefs.getFloat("horizontal", 0f)) }
                var height by remember { mutableFloatStateOf(prefs.getFloat("height", DefaultIslandHeightDp)) }
                var expandedHeight by remember { mutableFloatStateOf(prefs.getFloat("expanded_height", DefaultIslandExpandedHeightDp)) }
                var clockExpandedHeight by remember {
                    mutableFloatStateOf(
                        prefs.getFloat(ClockExpandedHeightPreference, DefaultClockExpandedHeightDp)
                            .coerceIn(ClockExpandedHeightRange)
                    )
                }

                val hasOverlay = remember(permissionsVersion) { Settings.canDrawOverlays(this) }
                val hasTopOverlay = remember(permissionsVersion) {
                    AccessibilityControl.isEnabled(this) || AccessibilityControl.isSuspendedForPayPay(this)
                }
                val hasListener = remember(permissionsVersion) { MusicListener.hasAccess(this) }
                val hasAudio = remember(permissionsVersion) { checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }
                val hasBluetooth = remember(permissionsVersion) { hasBluetoothConnectionPermission(this) }
                val hasNotifications = remember(permissionsVersion) { Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED }
                val hasUsageAccess = remember(permissionsVersion) { ForegroundMonitor.hasUsageAccess(this) }

                fun enableTopOverlay(openSettingsIfNeeded: Boolean) {
                    if (AccessibilityControl.setEnabled(this@MainActivity, true)) {
                        AccessibilityControl.setSuspendedForPayPay(this@MainActivity, false)
                        permissionsVersion++
                        if (IslandBus.state.value.overlay) IslandService.send(this@MainActivity, IslandService.POSITION)
                    } else if (openSettingsIfNeeded) {
                        AccessibilityControl.openSettings(this@MainActivity)
                    }
                }

                LaunchedEffect(showOnboarding) {
                    if (showOnboarding && !hasTopOverlay && AccessibilityControl.canToggle(this@MainActivity)) {
                        enableTopOverlay(openSettingsIfNeeded = false)
                    }
                }

                DisposableEffect(showOnboarding) {
                    if (!showOnboarding) return@DisposableEffect onDispose {}
                    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean) { permissionsVersion++ }
                    }
                    contentResolver.registerContentObserver(
                        Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer,
                    )
                    contentResolver.registerContentObserver(
                        Settings.Secure.getUriFor("enabled_notification_listeners"), false, observer,
                    )
                    onDispose { contentResolver.unregisterContentObserver(observer) }
                }

                fun position() {
                    prefs.edit()
                        .putFloat("top", top)
                        .putFloat("width", width)
                        .putFloat("horizontal", horizontal)
                        .putFloat("height", height)
                        .putFloat("expanded_height", expandedHeight)
                        .putFloat(ClockExpandedHeightPreference, clockExpandedHeight)
                        .apply()
                    if (state.overlay) IslandService.send(this@MainActivity, IslandService.POSITION)
                }

                fun toggleOverlay(enable: Boolean) {
                    if (enable) enableOverlay()
                    else IslandService.send(this@MainActivity, IslandService.STOP)
                }

                fun selectTab(tab: IslandTab) {
                    if (tab != IslandTab.Connect) stopNfcScan()
                    if (tab == IslandTab.Design && selectedTab == tab) designCategory = DesignCategory.Overview
                    selectedTab = tab
                }
                fun backFromDesign() {
                    designCategory = when (designCategory) {
                        DesignCategory.Album, DesignCategory.Spectrum, DesignCategory.Lyrics -> DesignCategory.Music
                        else -> DesignCategory.Overview
                    }
                }
                val designDetail = selectedTab == IslandTab.Design && designCategory != DesignCategory.Overview
                if (showOnboarding) {
                    SettingsOnboarding(
                        palette = palette,
                        dark = dark,
                        hasOverlay = hasOverlay,
                        hasTopOverlay = hasTopOverlay,
                        active = state.overlay,
                        hasListener = hasListener,
                        hasAudio = hasAudio,
                        hasBluetooth = hasBluetooth,
                        hasNotifications = hasNotifications,
                        hasUsageAccess = hasUsageAccess,
                        mapSync = mapSync,
                        walletAmount = prefs.getBoolean(WalletPurchase.SHOW_AMOUNT_PREF, true),
                        onPalette = ::selectPalette,
                        onEnable = ::enableOverlay,
                        onEnableTopOverlay = { enableTopOverlay(openSettingsIfNeeded = true) },
                        onOpenListener = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                        onRequestAudio = ::requestAudioPermission,
                        onRequestBluetooth = ::requestBluetoothPermission,
                        onRequestNotifications = ::requestNotificationsPermission,
                        onOpenUsageAccess = { ForegroundMonitor.openUsageAccessSettings(this) },
                        onSaveConnections = { syncNavigation, showWalletAmount ->
                            mapSync = syncNavigation
                            walletAmount = showWalletAmount
                            MapSyncPreferences.setEnabled(this, syncNavigation)
                            if (!syncNavigation) IslandBus.update { it.copy(navigation = NavigationState()) }
                            prefs.edit().putBoolean(WalletPurchase.SHOW_AMOUNT_PREF, showWalletAmount).apply()
                            MusicListener.refreshNavigation()
                        },
                    ) {
                        prefs.edit().putBoolean(SettingsOnboardingPreference, true).apply()
                        showOnboarding = false
                    }
                } else {
                    var simple by remember { mutableStateOf(prefs.getBoolean("simple_ui", false)) }
                    fun switchMode(enabled: Boolean) {
                        prefs.edit().putBoolean("simple_ui", enabled).apply()
                        simple = enabled
                        designCategory = DesignCategory.Overview
                        selectTab(IslandTab.Home)
                    }
                    val destination = SettingsDestination(selectedTab,
                        if (selectedTab == IslandTab.Design) designCategory else DesignCategory.Overview)
                    val settingsPage: @Composable (SettingsDestination) -> Unit = { page ->
                        if (state.message.isNotBlank() && LocalSimple.current) {
                            Text(state.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else if (state.message.isNotBlank()) {
                            Surface(shape = RoundedCornerShape(16.dp), color = scheme.tertiaryContainer,
                                contentColor = scheme.onTertiaryContainer) {
                                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(9.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Symbols.Info, null, Modifier.size(20.dp))
                                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        when (page.tab) {
                            IslandTab.Home -> {
                                HomeTab(
                                    state = state,
                                    reduced = reduceMotion,
                                    hasListener = hasListener,
                                    hasOverlay = hasOverlay,
                                    onExitLocal = { IslandService.send(this@MainActivity, IslandService.EXTERNAL) },
                                    onToggleOverlay = ::toggleOverlay,
                                    onOpenFiles = { files.launch(arrayOf("audio/*")) },
                                )
                            }

                            IslandTab.General -> {
                                SegmentedSwitchItem("Simple UI", "",
                                    simple, ::switchMode, 0, 1, Symbols.Layers)

                                var hideOnLockScreen by remember {
                                    mutableStateOf(prefs.getBoolean(HideOnLockScreenPreference, false))
                                }
                                SegmentedSwitchItem(
                                    title = stringResource(R.string.hide_on_lock_screen),
                                    description = "",
                                    checked = hideOnLockScreen,
                                    onCheckedChange = {
                                        hideOnLockScreen = it
                                        prefs.edit().putBoolean(HideOnLockScreenPreference, it).apply()
                                        IslandService.current?.onLockScreenPreferenceChanged()
                                    },
                                    index = 0,
                                    count = 1,
                                )
                                var releaseNotifications by remember { mutableStateOf(ReleaseUpdates.isEnabled(this@MainActivity)) }
                                SegmentedSwitchItem(
                                    title = stringResource(R.string.release_update_notifications),
                                    description = stringResource(R.string.release_update_notifications_description),
                                    checked = releaseNotifications,
                                    onCheckedChange = { enabled ->
                                        releaseNotifications = enabled
                                        ReleaseUpdates.setEnabled(this@MainActivity, enabled)
                                        if (enabled && Build.VERSION.SDK_INT >= 33 &&
                                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                        ) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    },
                                    index = 0,
                                    count = 1,
                                )
                                PerformanceModeSettingsPanel()
                                SettingsHeading(stringResource(R.string.language_settings))
                                LanguageSettings(
                                    language = remember(androidx.compose.ui.platform.LocalConfiguration.current.locales) {
                                        IslandLanguage.current(this@MainActivity)
                                    },
                                    onLanguageSelected = { IslandLanguage.select(this@MainActivity, it) },
                                )
                                SegmentedActionItem(
                                    stringResource(R.string.setup_guide), "", null, false,
                                    { showOnboarding = true }, 0, 1, Symbols.Info,
                                )
                            }
                            IslandTab.Design -> DesignTab(
                                state = state,
                                category = page.design,
                                onCategoryChange = { designCategory = it },
                                palette = palette,
                                dark = dark,
                                onPaletteChange = ::selectPalette,
                                theme = theme,
                                onThemeChange = {
                                    theme = it
                                    prefs.edit().putString(SettingsThemePreference, it.name).apply()
                                },
                                reduced = reduced,
                                prefs = prefs,
                                top = top,
                                width = width,
                                height = height,
                                expandedHeight = expandedHeight,
                                clockExpandedHeight = clockExpandedHeight,
                                horizontal = horizontal,
                                aurora = aurora,
                                animationBlur = animationBlur,
                                hideIcons = hideIcons,
                                onTopChange = { top = it; position() },
                                onWidthChange = { width = it; position() },
                                onHeightChange = { height = it; position() },
                                onExpandedHeightChange = { expandedHeight = it; position() },
                                onClockExpandedHeightChange = { clockExpandedHeight = it; position() },
                                onHorizontalChange = { horizontal = it; position() },
                                onResetGeometry = {
                                    top = 8f; width = 208f; height = 48f; expandedHeight = 226f; horizontal = 0f
                                    IslandPanelPreferences.resetRoundness(prefs)
                                    position()
                                },
                                onPaymentPreview = {
                                    val amount = prefs.getLong(NfcDemoAmountPreference, DefaultNfcDemoAmount)
                                    showNfcNotice(NfcNotice.demo(amountYen = amount, context = this@MainActivity))
                                },
                                onNavigationPreview = { mode ->
                                    val variant = when (mode) {
                                        NavigationTransportMode.Walk -> 0
                                        NavigationTransportMode.Train -> 1
                                        NavigationTransportMode.Shinkansen -> 2
                                        NavigationTransportMode.Car -> 3
                                        NavigationTransportMode.Flight -> 4
                                        NavigationTransportMode.Bus -> 7
                                    }
                                    showPreview(IslandPreview(navigation = NavigationParser.demoState(variant, this@MainActivity)))
                                },
                                onReducedChange = { reduced = it; prefs.edit().putBoolean("reduce", it).apply() },
                                onAuroraChange = {
                                    aurora = it
                                    prefs.edit().putBoolean("aurora_bg", it).apply()
                                    if (state.overlay) IslandService.send(this@MainActivity, IslandService.POSITION)
                                },
                                onAnimationBlurChange = {
                                    animationBlur = it
                                    prefs.edit().putBoolean(IslandAnimationBlurPreference, it).apply()
                                    if (state.overlay) IslandService.send(this@MainActivity, IslandService.POSITION)
                                },
                                onHideIconsChange = {
                                    hideIcons = it
                                    prefs.edit().putBoolean("hide_status_icons", it).apply()
                                    if (state.overlay) IslandService.send(this@MainActivity, IslandService.POSITION)
                                },
                                onOpenAccessibility = { permissionsVersion++ },
                            )

                            IslandTab.Connect -> ConnectTab(
                                state = state,
                                hasNfc = nfcAdapter != null,
                                nfcReading = nfcReading,
                                onNfcRead = ::toggleNfcScan,
                                mapSync = mapSync,
                                walletAmount = walletAmount,
                                hasOverlay = hasOverlay,
                                hasUsageAccess = hasUsageAccess,
                                hasListener = hasListener,
                                hasAudio = hasAudio,
                                hasNotifications = hasNotifications,
                                hasBluetooth = hasBluetooth,
                                onRequestBluetooth = ::requestBluetoothPermission,
                                onMapSyncChange = { enabled ->
                                    mapSync = enabled
                                    MapSyncPreferences.setEnabled(this@MainActivity, enabled)
                                    if (!enabled) IslandBus.update { it.copy(navigation = NavigationState()) }
                                    MusicListener.refreshNavigation()
                                },
                                onWalletAmountChange = { enabled ->
                                    walletAmount = enabled
                                    prefs.edit().putBoolean(WalletPurchase.SHOW_AMOUNT_PREF, enabled).apply()
                                    if (!enabled) IslandBus.update {
                                        if (it.nfc?.isWalletPurchase == true) it.copy(nfc = null) else it
                                    }
                                },
                                onEnableOverlay = ::enableOverlay,
                                onOpenUsageAccess = { ForegroundMonitor.openUsageAccessSettings(this@MainActivity) },
                                onOpenListener = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                                onRequestAudio = ::requestAudioPermission,
                                onRequestNotifications = ::requestNotificationsPermission,
                                onToggleCapture = {
                                    if (state.capture) IslandService.send(this@MainActivity, IslandService.STOP_CAPTURE)
                                    else withAudio { projection.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()) }
                                },
                            )

                            IslandTab.Debug -> DebugTab(
                                preview = state.preview,
                                spectrum = spectrum,
                                onPreview = ::showPreview,
                                onBluetoothDemo = ::showBluetoothDemo,
                                nfcDemoAmount = prefs.getLong(NfcDemoAmountPreference, DefaultNfcDemoAmount),
                                onNfcDemo = { amount ->
                                    prefs.edit().putLong(NfcDemoAmountPreference, amount).apply()
                                    showNfcNotice(NfcNotice.demo(amountYen = amount, context = this@MainActivity))
                                },
                                onDemo = { withAudio {
                                    showPreview(null)
                                    IslandService.send(this@MainActivity, IslandService.DEMO)
                                } },
                                onTestRange = { withAudio {
                                    showPreview(null)
                                    IslandService.send(this@MainActivity, IslandService.TEST)
                                } },
                            )
                        }
                    }
                    if (simple) {
                        SimpleSettings(destination, dark, state.overlay,
                            onToggleOverlay = ::toggleOverlay,
                            onNavigate = {
                                selectTab(it.tab)
                                designCategory = it.design
                            },
                            onExpressive = { switchMode(false) },
                            dimensions = listOf(width, height, top),
                            onDimension = { index, value ->
                                when (index) {
                                    0 -> width = value
                                    1 -> height = value
                                    else -> top = value
                                }
                                position()
                            },
                            content = settingsPage,
                        )
                    } else {
                        androidx.activity.compose.BackHandler(enabled = designDetail || selectedTab != IslandTab.Home) {
                            if (designDetail) backFromDesign() else selectTab(IslandTab.Home)
                        }
                        SettingsShell(destination, onSelect = ::selectTab,
                            onBack = if (designDetail) ::backFromDesign else null, content = settingsPage)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeTab(
    state: IslandState,
    reduced: Boolean,
    hasListener: Boolean,
    hasOverlay: Boolean,
    onToggleOverlay: (Boolean) -> Unit,
    onOpenFiles: () -> Unit,
    onExitLocal: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val spatialSpec = expressiveSpatialSpec<androidx.compose.ui.unit.Dp>()
    val display = state.forDisplay()
    val visible = DisplayPolicy.show(display)
    val active = state.overlay
    val cue = HomeIslandCue.from(display, visible)
    val title = when {
        visible -> stringResource(R.string.visible)
        active -> stringResource(R.string.idle)
        !hasOverlay -> stringResource(R.string.overlay_permission_needed)
        else -> stringResource(R.string.stopped)
    }
    val detail = when {
        visible -> ""
        active -> stringResource(R.string.show_for_supported_activity)
        !hasOverlay -> stringResource(R.string.overlay_permission_description)
        else -> ""
    }
    val radius by animateDpAsState(if (active) 32.dp else 22.dp, spatialSpec, label = "homeCardShape")
    val tint by animateColorAsState(
        if (active) scheme.primaryContainer else scheme.surfaceContainerLow,
        expressiveEffectsSpec<Color>(), label = "homeCardColor",
    )
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(radius), color = tint, contentColor = scheme.onSurface) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val cueLabel = if (cue != HomeIslandCue.Idle) stringResource(cue.labelRes) else ""
                    Text(title, Modifier.semantics {
                        if (cue != HomeIslandCue.Idle) stateDescription = cueLabel
                    }, style = MaterialTheme.typography.headlineMediumEmphasized)
                    if (detail.isNotBlank()) Text(detail, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                HomeIslandMotion(cue, display, Modifier.fillMaxWidth(0.37f).widthIn(max = 140.dp))
            }
            HorizontalDivider(color = scheme.outlineVariant)
            if (!hasOverlay && !active) {
                SettingsPress(PressKind.Button, onClick = { onToggleOverlay(true) }, shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.grant_overlay)) }
            } else {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(active, role = Role.Switch, onValueChange = onToggleOverlay),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.show_island), Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                    SettingsSwitch(active)
                }
            }
        }
    }
    if (!(state.playing || state.local || state.sourcePackage.isNotBlank())) {
        SettingsPress(PressKind.OutlinedButton, onClick = onOpenFiles, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Symbols.LibraryMusic, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.choose_music_file))
        }
        return
    }

    // 2. Expressive Now Playing Bento Card
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(
            title = stringResource(R.string.media),
            trailing = {
                Surface(shape = CircleShape, color = scheme.surfaceContainerHigh) {
                    Text(
                        if (state.playing) stringResource(R.string.playing) else stringResource(R.string.stopped),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            },
        )
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = scheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val albumFrame by AlbumFramePreferences.options.collectAsState()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    AlbumArtworkFrame(
                        artwork = state.artwork,
                        options = albumFrame,
                        playing = state.playing,
                        reduced = reduced,
                        modifier = Modifier.size((56f * albumFrame.scale).dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OverflowText(state.title, MaterialTheme.typography.titleMediumEmphasized, scheme.onSurface, reduced)
                        OverflowText(state.composer.ifBlank { state.artist }, MaterialTheme.typography.bodyMedium, scheme.onSurfaceVariant, reduced)
                    }
                }

                if (state.duration > 0) {
                    val progress = (state.position.toFloat() / state.duration).coerceIn(0f, 1f)
                    val waveAmplitude by animateFloatAsState(
                        if (state.playing && !reduced) 1f else 0f,
                        animationSpec = expressiveEffectsSpec(),
                        label = "waveAmp",
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearWavyProgressIndicator(
                            progress = { progress },
                            amplitude = { waveAmplitude },
                            modifier = Modifier.fillMaxWidth().height(10.dp),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                time(state.position),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = scheme.onSurfaceVariant,
                            )
                            Text(
                                time(state.duration),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // The main playback control signals the play/pause state with its shape.
                val playShapeRadius by animateDpAsState(
                    if (state.playing) 16.dp else 28.dp,
                    animationSpec = spatialSpec,
                    label = "homePlayShape",
                )
                val controlsEnabled = state.local || hasListener
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconButton(
                        onClick = { IslandService.send(context, IslandService.BACK_TEN) },
                        shapes = IconButtonDefaults.shapes(),
                        enabled = controlsEnabled && state.canSeek,
                        modifier = Modifier.size(48.dp),
                    ) { Icon(Symbols.Replay10, stringResource(R.string.back_ten)) }
                    FilledTonalIconButton(
                        onClick = { IslandService.send(context, IslandService.PREVIOUS) },
                        shapes = IconButtonDefaults.shapes(),
                        enabled = controlsEnabled && state.canSkipPrevious,
                        modifier = Modifier.size(48.dp),
                    ) { Icon(Symbols.SkipPrevious, stringResource(R.string.previous_track)) }
                    FilledIconButton(
                        onClick = { IslandService.send(context, IslandService.TOGGLE) },
                        shapes = IconButtonDefaults.shapes(
                            shape = RoundedCornerShape(playShapeRadius),
                            pressedShape = RoundedCornerShape(12.dp),
                        ),
                        enabled = controlsEnabled,
                        modifier = Modifier.width(56.dp).height(52.dp),
                    ) {
                        Icon(
                            if (state.playing) Symbols.PauseFilled else Symbols.PlayArrow,
                            if (state.playing) stringResource(R.string.pause) else stringResource(R.string.play),
                            Modifier.size(30.dp),
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { IslandService.send(context, IslandService.NEXT) },
                        shapes = IconButtonDefaults.shapes(),
                        enabled = controlsEnabled && state.canSkipNext,
                        modifier = Modifier.size(48.dp),
                    ) { Icon(Symbols.SkipNext, stringResource(R.string.next_track)) }
                    IconButton(
                        onClick = { IslandService.send(context, IslandService.FORWARD_TEN) },
                        shapes = IconButtonDefaults.shapes(),
                        enabled = controlsEnabled && state.canSeek,
                        modifier = Modifier.size(48.dp),
                    ) { Icon(Symbols.Forward10, stringResource(R.string.forward_ten)) }
                }

                SettingsPress(PressKind.FilledTonalButton,
                    onClick = onOpenFiles,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Symbols.LibraryMusic, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.choose_music_file))
                }
            }
        }
    }
    if (state.local) {
        TextButton(onClick = onExitLocal, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.stop_file_playback))
        }
    }
}

@Composable
private fun DesignTab(
    state: IslandState,
    category: DesignCategory,
    onCategoryChange: (DesignCategory) -> Unit,
    palette: SettingsPalette,
    dark: Boolean,
    onPaletteChange: (SettingsPalette) -> Unit,
    theme: SettingsTheme,
    onThemeChange: (SettingsTheme) -> Unit,
    reduced: Boolean,
    prefs: SharedPreferences,
    top: Float,
    width: Float,
    height: Float,
    expandedHeight: Float,
    clockExpandedHeight: Float,
    horizontal: Float,
    aurora: Boolean,
    animationBlur: Boolean,
    hideIcons: Boolean,
    onTopChange: (Float) -> Unit,
    onWidthChange: (Float) -> Unit,
    onHeightChange: (Float) -> Unit,
    onExpandedHeightChange: (Float) -> Unit,
    onClockExpandedHeightChange: (Float) -> Unit,
    onHorizontalChange: (Float) -> Unit,
    onResetGeometry: () -> Unit,
    onPaymentPreview: () -> Unit,
    onNavigationPreview: (NavigationTransportMode) -> Unit,
    onReducedChange: (Boolean) -> Unit,
    onAuroraChange: (Boolean) -> Unit,
    onAnimationBlurChange: (Boolean) -> Unit,
    onHideIconsChange: (Boolean) -> Unit,
    onOpenAccessibility: () -> Unit,
) {
    when (category) {
        DesignCategory.Overview -> {
            SettingsIslandPreview()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SegmentedActionItem(
                    stringResource(R.string.palette), stringResource(palette.label), null, false,
                    { onCategoryChange(DesignCategory.Appearance) }, 0, 4, Symbols.Album,
                )
                SegmentedActionItem(
                    stringResource(R.string.typography), "", null, false,
                    { onCategoryChange(DesignCategory.Typography) }, 1, 4, Symbols.GraphicEq,
                )
                SegmentedActionItem(
                    stringResource(R.string.position_and_size), "", null, false,
                    { onCategoryChange(DesignCategory.Geometry) }, 2, 4, Symbols.Smartphone,
                )
                SegmentedActionItem(
                    stringResource(R.string.display_and_motion), "", null, false,
                    { onCategoryChange(DesignCategory.Motion) }, 3, 4, Symbols.Layers,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsHeading(stringResource(R.string.by_feature), Modifier.padding(bottom = 7.dp))
                SegmentedActionItem(
                    stringResource(R.string.music), "", null, false,
                    { onCategoryChange(DesignCategory.Music) }, 0, 4, Symbols.MusicNote,
                )
                SegmentedActionItem(
                    stringResource(R.string.maps), "", null, false,
                    { onCategoryChange(DesignCategory.Maps) }, 1, 4, Symbols.Layers,
                )
                SegmentedActionItem(
                    stringResource(R.string.timer_stopwatch), "", null, false,
                    { onCategoryChange(DesignCategory.Clock) }, 2, 4, Symbols.Bolt,
                )
                SegmentedActionItem(
                    stringResource(R.string.payment), "", null, false,
                    { onCategoryChange(DesignCategory.Payment) }, 3, 4, Symbols.CheckCircle,
                )
            }
            return
        }
        DesignCategory.Appearance -> {
            SettingsIslandPreview()
            SettingsHeading(stringResource(R.string.color_theme))
            SettingsPalettePicker(palette, dark, onPaletteChange)
            SettingsHeading(stringResource(R.string.settings_appearance))
            SettingsBrightnessPicker(theme, onThemeChange)
            SettingsStylePanel(prefs)
            return
        }
        DesignCategory.Typography -> {
            FontStyleSettingsPanel(prefs = prefs)
            return
        }
        DesignCategory.Music -> {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SegmentedActionItem(
                    stringResource(R.string.album_frame), "", null, false,
                    { onCategoryChange(DesignCategory.Album) }, 0, 3, Symbols.Album,
                )
                SegmentedActionItem(
                    stringResource(R.string.lyrics_settings), "", null, false,
                    { onCategoryChange(DesignCategory.Lyrics) }, 1, 3, Symbols.MusicNote,
                )
                SegmentedActionItem(
                    stringResource(R.string.spectrum), "", null, false,
                    { onCategoryChange(DesignCategory.Spectrum) }, 2, 3, Symbols.GraphicEq,
                )
            }
            return
        }
        DesignCategory.Spectrum -> {
            val panels by IslandPanelPreferences.musicPanels.collectAsState()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoHeading(stringResource(R.string.music_accessory_settings), stringResource(R.string.music_accessory_settings_description))
                MusicAccessory.entries.forEach { panel ->
                    val label = when (panel) {
                        MusicAccessory.Output -> R.string.volume_output
                        MusicAccessory.Queue -> R.string.playback_queue
                    }
                    ExpressiveToggleTile(
                        title = stringResource(label),
                        checked = panel in panels,
                        onCheckedChange = { IslandPanelPreferences.setPanel(prefs, panel, it) },
                        icon = when (panel) {
                            MusicAccessory.Output -> Symbols.Bluetooth
                            MusicAccessory.Queue -> Symbols.LibraryMusic
                        },
                        modifier = Modifier.fillMaxWidth(),
                        activeShape = MaterialShapes.Cookie6Sided.toShape(),
                    )
                }
            }
            SpectrumSettingsPanel(prefs)
            return
        }
        DesignCategory.Album -> {
            AlbumFrameSettingsPanel(state = state, prefs = prefs, reduced = LocalReducedMotion.current)
            ExpressiveToggleTile(
                title = stringResource(R.string.aurora_background),
                checked = aurora,
                onCheckedChange = onAuroraChange,
                icon = Symbols.GraphicEq,
                modifier = Modifier.fillMaxWidth(),
                activeShape = MaterialShapes.Flower.toShape(),
            )
            return
        }
        DesignCategory.Lyrics -> {
            val lyricsEnabled by LyricsPreferences.enabled.collectAsState()
            val lyricsContext = LocalContext.current
            ExpressiveToggleTile(
                title = stringResource(R.string.show_lyrics),
                checked = lyricsEnabled,
                onCheckedChange = { LyricsPreferences.setEnabled(lyricsContext, it) },
                icon = Symbols.MusicNote,
                modifier = Modifier.fillMaxWidth(),
                activeShape = MaterialShapes.Cookie6Sided.toShape(),
            )
            if (lyricsEnabled) {
                val lyricMode by LyricsPreferences.mode.collectAsState()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    InfoHeading(stringResource(R.string.lyrics_sync_mode), stringResource(R.string.lyrics_mode_hint))
                    ConnectedChoices(LyricSyncMode.entries, lyricMode, { LyricsPreferences.setMode(lyricsContext, it) }) {
                        stringResource(if (it == LyricSyncMode.Line) R.string.lyrics_mode_line else R.string.lyrics_mode_word)
                    }
                }
            }
            return
        }
        DesignCategory.Maps -> {
            NavigationPreviewPanel(onNavigationPreview)
            return
        }
        DesignCategory.Clock -> {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    title = stringResource(R.string.timer_and_stopwatch),
                    trailing = {
                        TextButton(onClick = { onClockExpandedHeightChange(DefaultClockExpandedHeightDp) }) {
                            Text(stringResource(R.string.reset_defaults))
                        }
                    },
                )
                SegmentedSliderItem(
                    stringResource(R.string.expanded_height), clockExpandedHeight, ClockExpandedHeightRange, onClockExpandedHeightChange, 0, 1,
                )
            }
            return
        }
        DesignCategory.Payment -> {
            PaymentBackgroundSettings(
                prefs = prefs,
                onPreview = onPaymentPreview,
            )
            return
        }
        DesignCategory.Geometry, DesignCategory.Motion -> Unit
    }
    if (category == DesignCategory.Geometry) {
        val roundness by IslandPanelPreferences.roundness.collectAsState()
        SettingsGeometryPreview(top, width, height, horizontal, expandedHeight, roundness)
        PunchHoleSettings(prefs, state.overlay)

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(
                title = stringResource(R.string.size_and_position),
                trailing = {
                    TextButton(
                        onClick = onResetGeometry,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Text(stringResource(R.string.reset_defaults), style = MaterialTheme.typography.labelMediumEmphasized)
                    }
                },
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SegmentedSwitchItem(
                    stringResource(R.string.continuous_corners), "", roundness.continuous,
                    { prefs.edit().putBoolean(IslandPanelPreferences.Continuous, it).apply() }, 0, 1, Symbols.Smartphone,
                )
                SegmentedSliderItem(stringResource(R.string.distance_from_top), top, 0f..100f, onTopChange, 0, 7)
                SegmentedSliderItem(stringResource(R.string.idle_width), width, 64f..260f, onWidthChange, 1, 7)
                SegmentedSliderItem(stringResource(R.string.island_height), height, 16f..80f, onHeightChange, 2, 7)
                SegmentedSliderItem(stringResource(R.string.expanded_height), expandedHeight, 158f..340f, onExpandedHeightChange, 3, 7)
                SegmentedSliderItem(stringResource(R.string.horizontal_without_cutout), horizontal, -60f..60f, onHorizontalChange, 4, 7)
                SegmentedSliderItem(
                    stringResource(R.string.island_roundness_compact), roundness.compact, IslandRoundnessRange,
                    { IslandPanelPreferences.setRoundness(prefs, expanded = false, value = it) }, 5, 7, valueLabel = "${roundness.compact.toInt()}%",
                )
                SegmentedSliderItem(
                    stringResource(R.string.island_roundness_expanded), roundness.expanded, IslandRoundnessRange,
                    { IslandPanelPreferences.setRoundness(prefs, expanded = true, value = it) }, 6, 7, valueLabel = "${roundness.expanded.toInt()}%",
                )
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsHeading(stringResource(R.string.island_motion))
        val context = LocalContext.current
        fun topOverlayEnabled() = AccessibilityControl.isEnabled(context) ||
            AccessibilityControl.isSuspendedForPayPay(context)
        var a11yChecked by remember(context) { mutableStateOf(topOverlayEnabled()) }
        val a11ySettings = context.contentResolver
        DisposableEffect(context, prefs) {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { a11yChecked = topOverlayEnabled() }
            }
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == AccessibilityControl.PREF_SUSPENDED_FOR_PAYPAY) a11yChecked = topOverlayEnabled()
            }
            a11ySettings.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer,
            )
            prefs.registerOnSharedPreferenceChangeListener(listener)
            a11yChecked = topOverlayEnabled()
            onDispose {
                a11ySettings.unregisterContentObserver(observer)
                prefs.unregisterOnSharedPreferenceChangeListener(listener)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SegmentedSwitchItem(
                    title = stringResource(R.string.animation_blur),
                    description = "",
                    checked = animationBlur,
                    onCheckedChange = onAnimationBlurChange,
                    index = 0,
                    count = 1,
                )
            }
            ExpressiveToggleTile(
                title = stringResource(R.string.reduce_motion),
                checked = reduced,
                onCheckedChange = onReducedChange,
                icon = Symbols.Bolt,
                modifier = Modifier.fillMaxWidth(),
                activeShape = MaterialShapes.Sunny.toShape(),
            )
            MotionEasingSettingsPanel(prefs = prefs, reduced = reduced)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ExpressiveToggleTile(
                    title = stringResource(R.string.top_overlay),
                    checked = a11yChecked,
                    onCheckedChange = { enable ->
                        if (!AccessibilityControl.setEnabled(context, enable)) {
                            AccessibilityControl.openSettings(context)
                        } else {
                            AccessibilityControl.setSuspendedForPayPay(context, false)
                            a11yChecked = enable
                            onOpenAccessibility()
                        }
                    },
                    icon = Symbols.Layers,
                    modifier = Modifier.weight(1f),
                    activeShape = MaterialShapes.Cookie9Sided.toShape(),
                )
                ExpressiveToggleTile(
                    title = stringResource(R.string.status_bar_controls),
                    checked = hideIcons,
                    onCheckedChange = onHideIconsChange,
                    icon = Symbols.Smartphone,
                    modifier = Modifier.weight(1f),
                    activeShape = MaterialShapes.Gem.toShape(),
                )
            }
        }
    }
}

@Composable
private fun ConnectTab(
    state: IslandState,
    hasNfc: Boolean,
    nfcReading: Boolean,
    onNfcRead: () -> Unit,
    mapSync: Boolean,
    walletAmount: Boolean,
    hasOverlay: Boolean,
    hasUsageAccess: Boolean,
    hasListener: Boolean,
    hasAudio: Boolean,
    hasNotifications: Boolean,
    hasBluetooth: Boolean,
    onRequestBluetooth: () -> Unit,
    onMapSyncChange: (Boolean) -> Unit,
    onWalletAmountChange: (Boolean) -> Unit,
    onEnableOverlay: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenListener: () -> Unit,
    onRequestAudio: () -> Unit,
    onRequestNotifications: () -> Unit,
    onToggleCapture: () -> Unit,
) {
    LiveSettings()
    if (!hasOverlay) {
        SegmentedActionItem(
            stringResource(R.string.allow_island_overlay), stringResource(R.string.allow_island_overlay_description),
            stringResource(R.string.not_granted), false, onEnableOverlay, 0, 1, Symbols.Layers,
        )
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsHeading("Bluetooth")
            BluetoothPermissionItem(hasBluetooth, onRequestBluetooth)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SegmentedActionItem(
            stringResource(R.string.notification_access), stringResource(R.string.listener_features),
            stringResource(if (hasListener) R.string.granted else R.string.not_granted),
            hasListener, onOpenListener, 0, 2, Symbols.NotificationsNone,
        )
        SegmentedSwitchItem(
            stringResource(R.string.sync_navigation), "",
            mapSync, onMapSyncChange, 1, 2, Symbols.Layers,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsHeading(stringResource(R.string.audio_analysis))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SegmentedActionItem(
                stringResource(R.string.audio_visualizer), stringResource(R.string.waveform_without_recording),
                stringResource(if (hasAudio) R.string.granted else R.string.not_granted),
                hasAudio, onRequestAudio, 0, 2, Symbols.GraphicEq,
            )
            SegmentedActionItem(
                stringResource(if (state.capture) R.string.stop_shared_audio else R.string.use_shared_audio), "", null,
                state.capture, onToggleCapture, 1, 2, Symbols.Layers,
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsHeading(stringResource(R.string.nfc_and_payment))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (hasNfc && nfcReading) {
                ModalBottomSheet(onDismissRequest = onNfcRead) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(stringResource(R.string.read_nfc_tag), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.hold_tag_near_device))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        SettingsPress(PressKind.Button, onClick = onNfcRead) { Text(stringResource(R.string.stop_reading_nfc)) }
                    }
                }
            }
            if (hasNfc) SegmentedActionItem(
                if (nfcReading) stringResource(R.string.stop_reading_nfc) else stringResource(R.string.read_nfc_tag),
                if (nfcReading) stringResource(R.string.hold_tag_near_device) else "",
                null, nfcReading, onNfcRead, 0, 2, Symbols.Smartphone,
            )
            SegmentedSwitchItem(
                stringResource(R.string.show_purchase_amount), stringResource(R.string.show_wallet_yen),
                walletAmount, onWalletAmountChange, if (hasNfc) 1 else 0, if (hasNfc) 2 else 1, Symbols.NotificationsNone,
            )
        }
    }
    var advanced by rememberSaveable { mutableStateOf(false) }
    SegmentedActionItem(
        stringResource(R.string.advanced_settings), stringResource(R.string.advanced_settings_description),
        if (advanced) stringResource(R.string.visible) else null, advanced, { advanced = !advanced }, 0, 1, Symbols.ExpandMore,
    )
    if (advanced) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsHeading(stringResource(R.string.other_permissions))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SegmentedActionItem(stringResource(R.string.usage_access), "", if (hasUsageAccess) stringResource(R.string.granted) else stringResource(R.string.not_granted),
                    hasUsageAccess, onOpenUsageAccess, 0, 2, Symbols.Smartphone)
                SegmentedActionItem(stringResource(R.string.status_notification), "", if (hasNotifications) stringResource(R.string.granted) else stringResource(R.string.not_granted),
                    hasNotifications, onRequestNotifications, 1, 2, Symbols.NotificationsNone)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsHeading(stringResource(R.string.on_device_adb))
            LocalAdbPanel()
        }
    }
}

@Composable
private fun BluetoothPermissionItem(granted: Boolean, onClick: () -> Unit) {
    SegmentedActionItem(
        title = if (granted) stringResource(R.string.nearby_devices) else stringResource(R.string.allow_bluetooth_detection),
        subtitle = if (granted) stringResource(R.string.open_app_permissions) else stringResource(R.string.bluetooth_connection_and_battery),
        badge = if (granted) stringResource(R.string.granted) else null,
        positive = granted,
        icon = Symbols.Bluetooth,
        onClick = onClick,
        index = 0,
        count = 1,
    )
}

private enum class DebugCategory(val label: Int) {
    Display(R.string.display), Connections(R.string.connections_and_payments), Audio(R.string.audio),
}

@Composable
private fun DebugTab(
    preview: IslandPreview?,
    spectrum: SpectrumOptions,
    onPreview: (IslandPreview?) -> Unit,
    nfcDemoAmount: Long,
    onNfcDemo: (Long) -> Unit,
    onBluetoothDemo: (BluetoothKind) -> Unit,
    onDemo: () -> Unit,
    onTestRange: () -> Unit,
) {
    var category by rememberSaveable { mutableStateOf(DebugCategory.Display) }
    val scheme = MaterialTheme.colorScheme
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    if (fontScale <= 1.35f) {
        ConnectedChoices(DebugCategory.entries, category, { category = it }) { stringResource(it.label) }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DebugCategory.entries.forEach { entry ->
                SettingsChip(
                    selected = category == entry, onClick = { category = entry },
                    label = { Text(stringResource(entry.label)) }, modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }

    if (preview != null) {
        val enabled = buildList {
            if (preview.music != null) add(stringResource(R.string.music))
            if (preview.navigation != null) add(stringResource(R.string.maps))
            if (preview.charging != null) add(stringResource(R.string.charging))
            addAll(preview.clocks.map { stringResource(it.kind.labelRes) })
            if (preview.call != null) add(stringResource(R.string.call))
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = scheme.primaryContainer,
            contentColor = scheme.onPrimaryContainer) {
            Row(
                Modifier.padding(start = 15.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.previewing), style = MaterialTheme.typography.titleSmallEmphasized)
                    Text(enabled.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { onPreview(null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.end)) }
            }
        }
    }

    androidx.compose.animation.Crossfade(
        targetState = category, animationSpec = expressiveEffectsSpec<Float>(), label = "debugCategory",
    ) { page ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(17.dp)) {
            when (page) {
                DebugCategory.Display -> IslandPreviewControls(preview, onPreview)
                DebugCategory.Connections -> {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        SettingsHeading(stringResource(R.string.bluetooth_connection))
                        val kinds = listOf(BluetoothKind.Earbuds, BluetoothKind.Headphones, BluetoothKind.Speaker)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            kinds.forEachIndexed { index, kind ->
                                SegmentedActionItem(
                                    stringResource(kind.labelRes), "", null, false, { onBluetoothDemo(kind) },
                                    index, kinds.size, if (kind == BluetoothKind.Speaker) Symbols.VolumeUp else Symbols.Headphones,
                                )
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        SettingsHeading(stringResource(R.string.payment))
                        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = scheme.surfaceContainerLow) {
                            Box(Modifier.padding(14.dp)) { NfcDemoControls(nfcDemoAmount, onNfcDemo) }
                        }
                    }
                }
                DebugCategory.Audio -> {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        SettingsHeading(stringResource(R.string.spectrum_preview), Modifier.padding(bottom = 5.dp))
                        SegmentedActionItem(stringResource(R.string.play_demo), stringResource(R.string.play_demo_description),
                            null, false, onDemo, 0, 2, Symbols.MusicNote)
                        SegmentedActionItem(stringResource(R.string.frequency_test), stringResource(R.string.frequency_test_description),
                            null, false, onTestRange, 1, 2, Symbols.GraphicEq)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SettingsHeading(stringResource(R.string.current_analysis_range))
                        BandLegendItem(scheme.primary, stringResource(R.string.bass), "${spectrum.range.low.toInt()}–${spectrum.range.bassEnd.toInt()} Hz")
                        BandLegendItem(scheme.secondary, stringResource(R.string.mids), "${spectrum.range.bassEnd.toInt()}–${spectrum.range.midEnd.toInt()} Hz")
                        BandLegendItem(scheme.tertiary, stringResource(R.string.treble), "${spectrum.range.midEnd.toInt()}–${spectrum.range.high.toInt()} Hz")
                    }
                }
            }
        }
    }
}

@Composable
private fun NfcDemoControls(savedAmount: Long, onTest: (Long) -> Unit) {
    var input by rememberSaveable { mutableStateOf(savedAmount.toString()) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val digits = Normalizer.normalize(input.trim(), Normalizer.Form.NFKC).replace(",", "")
    val amount = digits.takeIf { it.all { digit -> digit in '0'..'9' } }
        ?.toLongOrNull()?.takeIf { it <= MaxNfcDemoAmount }
    val invalid = input.isNotBlank() && amount == null
    val runPreview = {
        if (amount != null) {
            input = amount.toString()
            focus.clearFocus()
            keyboard?.hide()
            onTest(amount)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.nfc_demo_amount)) },
            suffix = { Text(stringResource(R.string.yen)) },
            singleLine = true,
            isError = invalid,
            supportingText = if (invalid) ({ Text(stringResource(R.string.nfc_amount_range)) }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { runPreview() }),
        )
        SettingsPress(PressKind.FilledTonalButton,
            onClick = runPreview, enabled = amount != null, shapes = ButtonDefaults.shapes(),
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.save_amount_show_demo)) }
    }
}

@Composable
private fun BandLegendItem(color: Color, title: String, range: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Text(
            "$title $range",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun time(ms: Long): String = "${ms / 60000}:${((ms / 1000) % 60).toString().padStart(2, '0')}"

