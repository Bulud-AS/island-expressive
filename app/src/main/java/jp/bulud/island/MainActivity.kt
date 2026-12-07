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

internal enum class IslandTab(val label: String, val shortLabel: String = label) {
    Home("ホーム"),
    Design("カスタマイズ", "デザイン"),
    Connect("連携"),
    Debug("デバッグ"),
}

internal enum class DesignCategory(val label: String) {
    Overview("カスタマイズ"), Appearance("配色"), Geometry("位置とサイズ"), Motion("表示と動き"),
    Music("音楽"), Clock("タイマー・ストップウォッチ"), Payment("決済"),
}

private const val NfcDemoAmountPreference = "nfc_demo_amount_yen"
private const val DefaultNfcDemoAmount = 1_280L
private const val MaxNfcDemoAmount = 999_999_999L

class MainActivity : ComponentActivity() {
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
        } else IslandBus.update { it.copy(message = "音声解析には音声の権限が必要です。マイクの録音は行いません。") }
        pendingAudio = null
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { permissionsVersion++ }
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
        } else IslandBus.update { it.copy(message = "音声解析は開始されていません。必要なときに再度許可できます。") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SpectrumPreferences.bind(this)
        AlbumFramePreferences.bind(this)
        PaymentBackgroundPreferences.bind(this)
        if (!IslandBus.state.value.overlay) StatusBarControl.restore(this)
        enableEdgeToEdge()
        setContent { App() }
    }

    override fun onResume() {
        super.onResume()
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
        IslandBus.update { it.withBluetoothNotice(BluetoothNotice(kind.label, charge, kind, details = details)) }
    }

    private fun toggleNfcScan() {
        if (nfcReading) {
            stopNfcScan()
            return
        }
        val adapter = nfcAdapter ?: return
        if (!adapter.isEnabled) {
            IslandBus.update { it.copy(message = "端末の設定でNFCをオンにしてください。") }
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
                        showNfcNotice(NfcNotice.fromTag(tag))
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
            IslandBus.update { it.copy(message = "NFCの読み取りを開始できませんでした。") }
        } catch (_: UnsupportedOperationException) {
            IslandBus.update { it.copy(message = "この端末ではNFCタグを読み取れません。") }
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
            CompositionLocalProvider(LocalReducedMotion provides reduceMotion) {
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
                    androidx.activity.compose.BackHandler(enabled = designDetail || selectedTab != IslandTab.Home) {
                        if (designDetail) designCategory = DesignCategory.Overview else selectTab(IslandTab.Home)
                    }
                    SettingsShell(
                        SettingsDestination(selectedTab, if (selectedTab == IslandTab.Design) designCategory else DesignCategory.Overview),
                        onSelect = ::selectTab,
                        onBack = if (designDetail) ({ designCategory = DesignCategory.Overview }) else null,
                    ) { page ->
                        if (state.message.isNotBlank()) {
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
                                    onOpenDesign = { selectTab(IslandTab.Design) },
                                    onOpenConnect = { selectTab(IslandTab.Connect) },
                                    onOpenDebug = { selectTab(IslandTab.Debug) },
                                    onOpenGuide = { showOnboarding = true },
                                    onToggleOverlay = ::toggleOverlay,
                                    onOpenFiles = { files.launch(arrayOf("audio/*")) },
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
                                    position()
                                },
                                onPaymentPreview = {
                                    val amount = prefs.getLong(NfcDemoAmountPreference, DefaultNfcDemoAmount)
                                    showNfcNotice(NfcNotice.demo(amountYen = amount))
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
                                onExitLocal = { IslandService.send(this@MainActivity, IslandService.EXTERNAL) },
                            )

                            IslandTab.Debug -> DebugTab(
                                preview = state.preview,
                                spectrum = spectrum,
                                onPreview = ::showPreview,
                                onBluetoothDemo = ::showBluetoothDemo,
                                nfcDemoAmount = prefs.getLong(NfcDemoAmountPreference, DefaultNfcDemoAmount),
                                onNfcDemo = { amount ->
                                    prefs.edit().putLong(NfcDemoAmountPreference, amount).apply()
                                    showNfcNotice(NfcNotice.demo(amountYen = amount))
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
    onOpenDesign: () -> Unit,
    onOpenConnect: () -> Unit,
    onOpenDebug: () -> Unit,
    onOpenGuide: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val spatialSpec = expressiveSpatialSpec<androidx.compose.ui.unit.Dp>()
    val display = state.forDisplay()
    val visible = DisplayPolicy.show(display)
    val active = state.overlay
    val cue = HomeIslandCue.from(display, visible)
    val title = when {
        visible -> "表示中"
        active -> "待機中"
        !hasOverlay -> "表示の許可が必要"
        else -> "停止中"
    }
    val detail = when {
        visible -> ""
        active -> "対応する機能が動くとIslandを表示します"
        !hasOverlay -> "他のアプリの上に表示する権限が必要です"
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
                    Text(title, Modifier.semantics {
                        if (cue != HomeIslandCue.Idle) stateDescription = cue.label
                    }, style = MaterialTheme.typography.headlineMediumEmphasized)
                    if (detail.isNotBlank()) Text(detail, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                HomeIslandMotion(cue, display, Modifier.fillMaxWidth(0.37f).widthIn(max = 140.dp))
            }
            HorizontalDivider(color = scheme.outlineVariant)
            if (!hasOverlay && !active) {
                Button(onClick = { onToggleOverlay(true) }, shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("表示の許可を設定") }
            } else {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(active, role = Role.Switch, onValueChange = onToggleOverlay),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Islandを表示", Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                    Switch(active, onCheckedChange = null)
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        SegmentedActionItem("カスタマイズ", "配色、位置、動き", null, false, onOpenDesign, 0, 3, Symbols.GraphicEq)
        SegmentedActionItem("機能を連携", "Bluetooth、マップ、音楽、NFC", null, false, onOpenConnect, 1, 3, Symbols.Bluetooth)
        SegmentedActionItem("Islandを試す", "機能ごとの表示デモ", null, false, onOpenDebug, 2, 3, Symbols.PlayArrow)
    }
    if (!(state.playing || state.local || state.sourcePackage.isNotBlank())) {
        OutlinedButton(onClick = onOpenFiles, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Symbols.LibraryMusic, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("音楽ファイルを選ぶ")
        }
        TextButton(onClick = onOpenGuide, modifier = Modifier.heightIn(min = 48.dp)) { Text("初期設定ガイド") }
        return
    }

    // 2. Expressive Now Playing Bento Card
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(
            title = "メディア",
            trailing = {
                Surface(shape = CircleShape, color = scheme.surfaceContainerHigh) {
                    Text(
                        if (state.playing) "再生中" else "停止中",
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
                    ) { Icon(Symbols.Replay10, "10秒戻す") }
                    FilledTonalIconButton(
                        onClick = { IslandService.send(context, IslandService.PREVIOUS) },
                        shapes = IconButtonDefaults.shapes(),
                        enabled = controlsEnabled && state.canSkipPrevious,
                        modifier = Modifier.size(48.dp),
                    ) { Icon(Symbols.SkipPrevious, "前の曲") }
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
                            if (state.playing) "一時停止" else "再生",
                            Modifier.size(30.dp),
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { IslandService.send(context, IslandService.NEXT) },
                        shapes = IconButtonDefaults.shapes(),
                        enabled = controlsEnabled && state.canSkipNext,
                        modifier = Modifier.size(48.dp),
                    ) { Icon(Symbols.SkipNext, "次の曲") }
                    IconButton(
                        onClick = { IslandService.send(context, IslandService.FORWARD_TEN) },
                        shapes = IconButtonDefaults.shapes(),
                        enabled = controlsEnabled && state.canSeek,
                        modifier = Modifier.size(48.dp),
                    ) { Icon(Symbols.Forward10, "10秒進める") }
                }

                FilledTonalButton(
                    onClick = onOpenFiles,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Symbols.LibraryMusic, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("音楽ファイルを選ぶ")
                }
            }
        }
    }
    TextButton(onClick = onOpenGuide, modifier = Modifier.heightIn(min = 48.dp)) { Text("初期設定ガイド") }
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
    onReducedChange: (Boolean) -> Unit,
    onAuroraChange: (Boolean) -> Unit,
    onAnimationBlurChange: (Boolean) -> Unit,
    onHideIconsChange: (Boolean) -> Unit,
    onOpenAccessibility: () -> Unit,
) {
    when (category) {
        DesignCategory.Overview -> {
            SettingsIslandPreview()
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SegmentedActionItem("配色", palette.label, null, false, { onCategoryChange(DesignCategory.Appearance) }, 0, 3, Symbols.Album)
                SegmentedActionItem("位置とサイズ", "パンチホールと表示の寸法", null, false, { onCategoryChange(DesignCategory.Geometry) }, 1, 3, Symbols.Smartphone)
                SegmentedActionItem("表示と動き", "モーションとステータスバー", null, false, { onCategoryChange(DesignCategory.Motion) }, 2, 3, Symbols.Layers)
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SettingsHeading("機能別", Modifier.padding(bottom = 7.dp))
                SegmentedActionItem("音楽", "アルバムアートとスペクトラム", null, false, { onCategoryChange(DesignCategory.Music) }, 0, 3, Symbols.MusicNote)
                SegmentedActionItem("タイマー・ストップウォッチ", "展開時の高さ", null, false, { onCategoryChange(DesignCategory.Clock) }, 1, 3, Symbols.Bolt)
                SegmentedActionItem("決済", "背景の形とサイズ", null, false, { onCategoryChange(DesignCategory.Payment) }, 2, 3, Symbols.CheckCircle)
            }
            return
        }
        DesignCategory.Appearance -> {
            SettingsIslandPreview()
            SettingsHeading("カラーテーマ")
            SettingsPalettePicker(palette, dark, onPaletteChange)
            SettingsHeading("設定アプリの明るさ")
            SettingsBrightnessPicker(theme, onThemeChange)
            return
        }
        DesignCategory.Music -> {
            AlbumFrameSettingsPanel(state = state, prefs = prefs, reduced = LocalReducedMotion.current)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader("スペクトラム")
                SpectrumSettingsPanel(prefs)
            }
            ExpressiveToggleTile(
                title = "オーロラ背景",
                checked = aurora,
                onCheckedChange = onAuroraChange,
                icon = Symbols.GraphicEq,
                modifier = Modifier.fillMaxWidth(),
                activeShape = MaterialShapes.Flower.toShape(),
            )
            return
        }
        DesignCategory.Clock -> {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    title = "タイマーとストップウォッチ",
                    trailing = {
                        TextButton(onClick = { onClockExpandedHeightChange(DefaultClockExpandedHeightDp) }) {
                            Text("初期値に戻す")
                        }
                    },
                )
                SegmentedSliderItem(
                    "展開時の高さ", clockExpandedHeight, ClockExpandedHeightRange, onClockExpandedHeightChange, 0, 1,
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
        SettingsGeometryPreview(top, width, height, horizontal, expandedHeight)
        PunchHoleSettings(prefs, state.overlay)

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(
                title = "サイズと位置",
                trailing = {
                    TextButton(
                        onClick = onResetGeometry,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Text("初期値に戻す", style = MaterialTheme.typography.labelMediumEmphasized)
                    }
                },
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SegmentedSliderItem("上端からの距離", top, 0f..100f, onTopChange, 0, 5)
                SegmentedSliderItem("待機時の幅", width, 64f..260f, onWidthChange, 1, 5)
                SegmentedSliderItem("Islandの高さ", height, 16f..80f, onHeightChange, 2, 5)
                SegmentedSliderItem("展開時の高さ", expandedHeight, 208f..340f, onExpandedHeightChange, 3, 5)
                SegmentedSliderItem("左右の位置（パンチホールなし）", horizontal, -60f..60f, onHorizontalChange, 4, 5)
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsHeading("Islandの動き")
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
                    title = "アニメーションのブラー",
                    description = "切り替えや展開中に文字やアイコンを軽くぼかす",
                    checked = animationBlur,
                    onCheckedChange = onAnimationBlurChange,
                    index = 0,
                    count = 1,
                )
            }
            ExpressiveToggleTile(
                title = "動きを控えめに",
                checked = reduced,
                onCheckedChange = onReducedChange,
                icon = Symbols.Bolt,
                modifier = Modifier.fillMaxWidth(),
                activeShape = MaterialShapes.Sunny.toShape(),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ExpressiveToggleTile(
                    title = "Islandの上部表示",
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
                    title = "ステータスバー整理",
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
    onExitLocal: () -> Unit,
) {
    if (!hasOverlay) {
        SegmentedActionItem(
            "Islandの表示を許可", "他のアプリの画面上にIslandを表示します",
            "未許可", false, onEnableOverlay, 0, 1, Symbols.Layers,
        )
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsHeading("Bluetooth")
            BluetoothPermissionItem(hasBluetooth, onRequestBluetooth)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsHeading("マップ")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SegmentedSwitchItem(
                "ナビゲーションを同期", "次に曲がる方向や距離をIslandに表示します",
                mapSync, onMapSyncChange, 0, if (hasListener) 1 else 2, Symbols.Layers,
            )
            if (!hasListener) {
                SegmentedActionItem(
                    "通知へのアクセス", "ナビアプリの案内を読み取ります",
                    "未許可", false, onOpenListener, 1, 2, Symbols.NotificationsNone,
                )
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsHeading("音楽")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val count = if (state.local) 3 else 2
            SegmentedActionItem(
                "音楽アプリと連携", "曲名と再生状態を表示します",
                if (hasListener) "許可済み" else "未許可", hasListener, onOpenListener, 0, count, Symbols.MusicNote,
            )
            SegmentedActionItem(
                "音声解析（ビジュアライザー）", "音楽に合わせて波形を表示します（マイク録音は行いません）",
                if (hasAudio) "許可済み" else "未許可", hasAudio, onRequestAudio, 1, count, Symbols.GraphicEq,
            )
            if (state.local) SegmentedActionItem("ファイル再生を終了", "", null, false,
                onExitLocal, 2, count, Symbols.LibraryMusic)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsHeading("NFCと決済")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (hasNfc) SegmentedActionItem(
                if (nfcReading) "読み取りをやめる" else "NFCタグを読む",
                if (nfcReading) "タグを端末に近づけてください" else "",
                null, nfcReading, onNfcRead, 0, 2, Symbols.Smartphone,
            )
            SegmentedSwitchItem(
                "購入金額を表示", "Google ウォレットの購入通知に含まれる円の金額を表示します",
                walletAmount, onWalletAmountChange, if (hasNfc) 1 else 0, if (hasNfc) 2 else 1, Symbols.NotificationsNone,
            )
        }
    }
    var advanced by rememberSaveable { mutableStateOf(false) }
    SegmentedActionItem(
        "高度な設定", "音声解析、端末内ADB、その他の権限",
        if (advanced) "表示中" else null, advanced, { advanced = !advanced }, 0, 1, Symbols.ExpandMore,
    )
    if (advanced) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsHeading("音声解析")
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SegmentedActionItem(
                    "音声解析の権限", "", if (hasAudio) "許可済み" else "未許可",
                    hasAudio, onRequestAudio, 0, 2, Symbols.GraphicEq,
                )
                SegmentedActionItem(
                    if (state.capture) "共有による解析を終了" else "共有による解析を使用", "", null,
                    state.capture, onToggleCapture, 1, 2, Symbols.Layers,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsHeading("その他の権限")
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SegmentedActionItem("使用状況へのアクセス", "", if (hasUsageAccess) "許可済み" else "未許可",
                    hasUsageAccess, onOpenUsageAccess, 0, 2, Symbols.Smartphone)
                SegmentedActionItem("実行状態の通知", "", if (hasNotifications) "許可済み" else "未許可",
                    hasNotifications, onRequestNotifications, 1, 2, Symbols.NotificationsNone)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsHeading("端末内ADB")
            LocalAdbPanel()
        }
    }
}

@Composable
private fun BluetoothPermissionItem(granted: Boolean, onClick: () -> Unit) {
    SegmentedActionItem(
        title = if (granted) "付近のデバイス" else "Bluetooth接続の検知を許可",
        subtitle = if (granted) "アプリの権限設定を開く" else "イヤホンなどの接続と、対応機器の電池残量を表示します",
        badge = if (granted) "許可済み" else null,
        positive = granted,
        icon = Symbols.Bluetooth,
        onClick = onClick,
        index = 0,
        count = 1,
    )
}

private enum class DebugCategory(val label: String) {
    Display("表示"), Connections("接続・決済"), Audio("音声"),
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
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            DebugCategory.entries.forEachIndexed { index, entry ->
                SegmentedButton(
                    selected = category == entry,
                    onClick = { category = entry },
                    shape = SegmentedButtonDefaults.itemShape(index, DebugCategory.entries.size),
                    contentPadding = PaddingValues(horizontal = 5.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(entry.label) }
            }
        }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DebugCategory.entries.forEach { entry ->
                FilterChip(
                    selected = category == entry, onClick = { category = entry },
                    label = { Text(entry.label) }, modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }

    if (preview != null) {
        val enabled = buildList {
            if (preview.music != null) add("音楽")
            if (preview.navigation != null) add("マップ")
            if (preview.charging != null) add("充電")
            addAll(preview.clocks.map { it.kind.label })
            if (preview.call != null) add("通話")
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = scheme.primaryContainer,
            contentColor = scheme.onPrimaryContainer) {
            Row(
                Modifier.padding(start = 15.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("プレビュー中", style = MaterialTheme.typography.titleSmallEmphasized)
                    Text(enabled.joinToString("・"), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { onPreview(null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("終了") }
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
                        SettingsHeading("Bluetooth接続")
                        val kinds = listOf(BluetoothKind.Earbuds, BluetoothKind.Headphones, BluetoothKind.Speaker)
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            kinds.forEachIndexed { index, kind ->
                                SegmentedActionItem(
                                    kind.label, "", null, false, { onBluetoothDemo(kind) },
                                    index, kinds.size, if (kind == BluetoothKind.Speaker) Symbols.VolumeUp else Symbols.Headphones,
                                )
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        SettingsHeading("決済")
                        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = scheme.surfaceContainerLow) {
                            Box(Modifier.padding(14.dp)) { NfcDemoControls(nfcDemoAmount, onNfcDemo) }
                        }
                    }
                }
                DebugCategory.Audio -> {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        SettingsHeading("スペクトラムの確認", Modifier.padding(bottom = 5.dp))
                        SegmentedActionItem("デモ再生", "サンプル音源でスペクトラムを表示します",
                            null, false, onDemo, 0, 2, Symbols.MusicNote)
                        SegmentedActionItem("音域チェック", "低音・中音・高音の反応を確認します",
                            null, false, onTestRange, 1, 2, Symbols.GraphicEq)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SettingsHeading("現在の解析範囲")
                        BandLegendItem(scheme.primary, "低音", "${spectrum.range.low.toInt()}–${spectrum.range.bassEnd.toInt()} Hz")
                        BandLegendItem(scheme.secondary, "中音", "${spectrum.range.bassEnd.toInt()}–${spectrum.range.midEnd.toInt()} Hz")
                        BandLegendItem(scheme.tertiary, "高音", "${spectrum.range.midEnd.toInt()}–${spectrum.range.high.toInt()} Hz")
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
            label = { Text("NFCデモの金額") },
            suffix = { Text("円") },
            singleLine = true,
            isError = invalid,
            supportingText = if (invalid) ({ Text("0〜999,999,999円の整数を入力してください") }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { runPreview() }),
        )
        FilledTonalButton(
            onClick = runPreview, enabled = amount != null, shapes = ButtonDefaults.shapes(),
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("金額を保存してデモを表示") }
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

