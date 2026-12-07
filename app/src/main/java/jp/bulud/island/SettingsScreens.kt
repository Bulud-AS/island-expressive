@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal data class SettingsDestination(val tab: IslandTab, val design: DesignCategory = DesignCategory.Overview) {
    val title get() = if (tab == IslandTab.Design && design != DesignCategory.Overview) design.label
        else if (tab == IslandTab.Home) "Island Expressive" else tab.label
    val scrollKey get() = if (tab == IslandTab.Design) design.name else tab.name
}

@Composable
private fun SettingsTabIcon(tab: IslandTab) {
    Icon(
        when (tab) {
            IslandTab.Home -> Symbols.Layers
            IslandTab.Design -> Symbols.GraphicEq
            IslandTab.Connect -> Symbols.Bluetooth
            IslandTab.Debug -> Symbols.Info
        }, null,
    )
}

@Composable
internal fun SettingsShell(
    destination: SettingsDestination,
    onSelect: (IslandTab) -> Unit,
    onBack: (() -> Unit)?,
    content: @Composable (SettingsDestination) -> Unit,
) {
    val saveable = rememberSaveableStateHolder()
    val scheme = MaterialTheme.colorScheme
    val motion = expressiveEffectsSpec<Float>()
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.surface)) {
        val wide = maxWidth >= 680.dp
        val shortLabels = maxWidth < 360.dp || fontScale > 1.25f
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                NavigationRail(containerColor = scheme.surfaceContainer, modifier = Modifier.widthIn(min = 110.dp)) {
                    Spacer(Modifier.height(18.dp))
                    for (tab in IslandTab.entries) {
                        NavigationRailItem(
                            selected = destination.tab == tab, onClick = { onSelect(tab) },
                            icon = { SettingsTabIcon(tab) }, label = { Text(tab.shortLabel) },
                        )
                    }
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = scheme.surface,
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                destination.title, Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleLargeEmphasized,
                                maxLines = if (fontScale > 1.4f) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = {
                            if (onBack != null) {
                                IconButton(onClick = onBack) {
                                    Icon(Symbols.ChevronRight, "戻る", Modifier.graphicsLayer { scaleX = -1f })
                                }
                            }
                        },
                    )
                },
                bottomBar = {
                    if (!wide) NavigationBar(containerColor = scheme.surfaceContainer) {
                        for (tab in IslandTab.entries) {
                            NavigationBarItem(
                                selected = destination.tab == tab, onClick = { onSelect(tab) },
                                icon = { SettingsTabIcon(tab) },
                                label = {
                                    Text(if (shortLabels) tab.shortLabel else tab.label, textAlign = TextAlign.Center, maxLines = 2)
                                },
                            )
                        }
                    }
                },
            ) { padding ->
                AnimatedContent(
                    targetState = destination,
                    modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                    transitionSpec = { (fadeIn(motion) togetherWith fadeOut(motion)).using(null) },
                    label = "settingsDestination",
                ) { page ->
                    saveable.SaveableStateProvider(page.scrollKey) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            Column(
                                Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                                    .padding(horizontal = if (shortLabels) 14.dp else 20.dp)
                                    .padding(top = 10.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                            ) { content(page) }
                        }
                    }
                }
            }
        }
    }
}

private enum class ShowcaseStyle(
    val description: String,
    val width: Int,
    val height: Int,
    val corner: Int,
    val background: Color,
    val accent: Color,
    val companion: Color,
) {
    Music("音楽を再生中", 177, 52, 26, Color(0xFFDCD5FF), Color(0xFF6455C0), Color(0xFFEAAE90)),
    Navigation("右折まで300メートル", 212, 52, 26, Color(0xFFB9E6DB), Color(0xFF27847A), Color(0xFF3D69C9)),
    Pair("音楽とナビを同時表示", 232, 52, 26, Color(0xFFCADAFB), Color(0xFF4D69BC), Color(0xFFEDAC85)),
    Timer("タイマー、残り2分46秒", 198, 102, 32, Color(0xFFF6CFD9), Color(0xFFB55D7D), Color(0xFF9364BF)),
    Charging("充電、18ワット", 169, 52, 25, Color(0xFFF5E2AD), Color(0xFFE3A03F), Color(0xFF4D79AD)),
    Payment("決済完了", 124, 124, 38, Color(0xFFD8C8F6), Color(0xFF825AC4), Color(0xFF5B8CC0)),
}

private val ShowcaseIslandFill = Color(0xFF16151E)

@Composable
internal fun SettingsIslandPreview(
    animateShowcase: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    var opened by rememberSaveable { mutableStateOf(!animateShowcase || reduced) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(animateShowcase, reduced) {
        if (animateShowcase && !reduced) {
            if (!opened) {
                delay(120)
                opened = true
            }
            while (step < ShowcaseStyle.entries.lastIndex) {
                delay(1120)
                step++
            }
        } else {
            opened = true
            step = 0
        }
    }
    val style = ShowcaseStyle.entries[step]
    val spatial = expressiveSpatialSpec<Dp>()
    val effect = expressiveEffectsSpec<Float>()
    val colors = expressiveEffectsSpec<Color>()
    val corner by animateDpAsState(style.corner.dp, spatial, label = "showcaseShape")
    val width by animateDpAsState(if (opened) style.width.dp else 42.dp, spatial, label = "showcaseWidth")
    val islandHeight by animateDpAsState(if (opened) style.height.dp else 42.dp, spatial, label = "showcaseHeight")
    val contentAlpha by animateFloatAsState(if (opened) 1f else 0f, effect, label = "showcaseDetails")
    val islandFill by animateColorAsState(
        if (style == ShowcaseStyle.Pair) Color.Transparent else ShowcaseIslandFill,
        colors, label = "showcaseIslandFill",
    )
    val surface by animateColorAsState(
        if (animateShowcase) style.background else scheme.secondaryContainer,
        colors, label = "showcaseSurface",
    )
    val accent by animateColorAsState(
        if (animateShowcase) style.accent else scheme.primary,
        colors, label = "showcaseAccent",
    )
    val secondary by animateColorAsState(
        if (animateShowcase) style.companion else scheme.tertiary,
        colors, label = "showcaseSecondary",
    )
    val top = if (animateShowcase) 30.dp else 52.dp
    Surface(
        modifier.fillMaxWidth().height(if (animateShowcase) 190.dp else 158.dp).semantics {
            contentDescription = "Islandのプレビュー。${style.description}"
        },
        shape = RoundedCornerShape(topStart = 29.dp, topEnd = 29.dp, bottomEnd = 29.dp, bottomStart = 12.dp),
        color = surface,
    ) {
        Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            Canvas(Modifier.matchParentSize()) {
                drawRoundRect(
                    accent.copy(alpha = if (animateShowcase) 0.70f else 0.22f),
                    Offset(-size.width * 0.08f, size.height * 0.56f),
                    Size(size.width * 0.7f, size.height * 0.65f),
                    CornerRadius(70.dp.toPx()),
                )
                drawCircle(
                    secondary.copy(alpha = if (animateShowcase) 0.80f else 0.20f),
                    radius = size.height * 0.47f,
                    center = Offset(size.width * 0.87f, size.height * 0.22f),
                )
            }
            Box(
                Modifier.align(Alignment.TopCenter).offset(y = top).height(islandHeight).width(width)
                    .clip(RoundedCornerShape(corner)).background(islandFill),
            ) {
                AnimatedContent(
                    targetState = style,
                    transitionSpec = { (fadeIn(effect) togetherWith fadeOut(effect)).using(null) },
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = contentAlpha },
                    label = "showcaseFeature",
                ) { page -> ShowcaseIslandContents(page) }
            }
            Box(Modifier.align(Alignment.TopCenter).offset(y = top + 20.dp).size(13.dp).background(Color.Black, CircleShape))
        }
    }
}

@Composable
private fun ShowcaseIslandContents(style: ShowcaseStyle) {
    val ink = Color(0xFFF7F5FF)
    val marker = if (style == ShowcaseStyle.Music) MaterialTheme.colorScheme.primaryContainer else style.background
    val onMarker = if (style == ShowcaseStyle.Music) MaterialTheme.colorScheme.onPrimaryContainer else ShowcaseIslandFill
    when (style) {
        ShowcaseStyle.Pair -> {
            Row(
                Modifier.fillMaxSize().padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).fillMaxHeight().background(ShowcaseIslandFill, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Symbols.GraphicEq, null, Modifier.size(23.dp), tint = ink)
                }
                Spacer(Modifier.width(35.dp))
                Box(Modifier.weight(1f).fillMaxHeight().background(ShowcaseIslandFill, CircleShape), contentAlignment = Alignment.Center) {
                    Text("↱ 300 m", color = ink, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
        ShowcaseStyle.Timer, ShowcaseStyle.Payment -> {
            Column(
                Modifier.fillMaxSize().padding(top = 39.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (style == ShowcaseStyle.Timer) {
                    Text("02:46", color = ink, style = MaterialTheme.typography.headlineMediumEmphasized, maxLines = 1)
                    Box(Modifier.padding(top = 5.dp).width(86.dp).height(4.dp).background(marker, CircleShape))
                } else {
                    Icon(Symbols.CheckCircle, null, Modifier.size(28.dp), tint = marker)
                    Text("¥1,280", color = ink, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1)
                }
            }
        }
        else -> {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(31.dp).background(marker, RoundedCornerShape(if (style == ShowcaseStyle.Navigation) 10.dp else 16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    when (style) {
                        ShowcaseStyle.Navigation -> Text("↱", color = onMarker, style = MaterialTheme.typography.titleMedium)
                        ShowcaseStyle.Charging -> Icon(Symbols.Bolt, null, Modifier.size(18.dp), tint = onMarker)
                        else -> Icon(Symbols.MusicNote, null, Modifier.size(17.dp), tint = onMarker)
                    }
                }
                Spacer(Modifier.weight(1f))
                when (style) {
                    ShowcaseStyle.Navigation -> Text("300 m", color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    ShowcaseStyle.Charging -> Text("18 W", color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    else -> Icon(Symbols.GraphicEq, null, Modifier.size(29.dp), tint = ink)
                }
            }
        }
    }
}

@Composable
internal fun SettingsGeometryPreview(top: Float, width: Float, height: Float, horizontal: Float, expandedHeight: Float) {
    val scheme = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(115.dp).clip(RoundedCornerShape(26.dp))
        .background(scheme.surfaceContainer).semantics { contentDescription = "Islandの位置とサイズのプレビュー" }) {
        val scale = size.width / 380f
        val w = width * scale
        val h = height * scale
        val x = (size.width - w) / 2 + horizontal * scale
        val y = 8.dp.toPx() + top / 100f * size.height * 0.36f
        drawRoundRect(
            scheme.primary.copy(alpha = 0.17f), Offset(x, y), Size(w, (expandedHeight / 340f) * size.height * 0.60f),
            CornerRadius(20.dp.toPx()),
        )
        drawRoundRect(
            scheme.primary, Offset(x, y), Size(w, h.coerceAtMost(size.height / 2)), CornerRadius(h / 2),
        )
        drawCircle(scheme.onPrimary, radius = 3.dp.toPx(), center = Offset(size.width / 2, 19.dp.toPx()))
    }
}

internal const val OnboardingConnectionsStep = 2
internal const val OnboardingTopOverlayStep = 3
internal const val OnboardingAdvancedStep = 4
internal const val OnboardingFinalStep = 5

internal fun onboardingConnectionsReady(
    hasListener: Boolean,
    hasAudio: Boolean,
    hasBluetooth: Boolean,
    requireBluetooth: Boolean,
    hasNotifications: Boolean,
    requireNotifications: Boolean,
    hasUsageAccess: Boolean,
): Boolean = hasListener &&
    hasAudio &&
    hasUsageAccess &&
    (!requireBluetooth || hasBluetooth) &&
    (!requireNotifications || hasNotifications)

internal fun canSkipOnboarding(
    page: Int,
    hasTopOverlay: Boolean,
    connectionsReady: Boolean = true,
): Boolean = hasTopOverlay && connectionsReady &&
    page != OnboardingConnectionsStep && page != OnboardingTopOverlayStep && page != OnboardingAdvancedStep

internal fun canAdvanceFromOnboardingTopOverlay(hasTopOverlay: Boolean): Boolean = hasTopOverlay

@Composable
internal fun SettingsOnboarding(
    palette: SettingsPalette,
    dark: Boolean,
    hasOverlay: Boolean,
    hasTopOverlay: Boolean,
    active: Boolean,
    hasListener: Boolean,
    hasAudio: Boolean,
    hasBluetooth: Boolean,
    hasNotifications: Boolean,
    hasUsageAccess: Boolean,
    mapSync: Boolean,
    walletAmount: Boolean,
    onPalette: (SettingsPalette) -> Unit,
    onEnable: () -> Unit,
    onEnableTopOverlay: () -> Unit,
    onOpenListener: () -> Unit,
    onRequestAudio: () -> Unit,
    onRequestBluetooth: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onSaveConnections: (Boolean, Boolean) -> Unit,
    onClose: () -> Unit,
) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    var waitingForStart by rememberSaveable { mutableStateOf(false) }
    var waitingForTopOverlay by rememberSaveable { mutableStateOf(false) }
    var setupMapSync by rememberSaveable { mutableStateOf(mapSync) }
    var setupWalletAmount by rememberSaveable { mutableStateOf(walletAmount) }
    val showBluetooth = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val showNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val connectionsReady = onboardingConnectionsReady(
        hasListener = hasListener,
        hasAudio = hasAudio,
        hasBluetooth = hasBluetooth,
        requireBluetooth = showBluetooth,
        hasNotifications = hasNotifications,
        requireNotifications = showNotifications,
        hasUsageAccess = hasUsageAccess,
    )
    val effect = expressiveEffectsSpec<Float>()
    LaunchedEffect(hasTopOverlay, waitingForTopOverlay, page) {
        if (hasTopOverlay && waitingForTopOverlay && page == OnboardingTopOverlayStep) {
            waitingForTopOverlay = false
            page = OnboardingAdvancedStep
        }
    }
    LaunchedEffect(active, waitingForStart, hasTopOverlay, connectionsReady) {
        if (active && waitingForStart && hasTopOverlay && connectionsReady) onClose()
    }
    androidx.activity.compose.BackHandler {
        if (page > 0) page--
        else if (hasTopOverlay && connectionsReady) onClose()
    }
    val label = when (page) {
        0 -> "はじめる"
        1 -> "この配色で進む"
        OnboardingConnectionsStep -> when {
            !hasListener -> "音楽・マップの連携を設定"
            !hasAudio -> "音声解析（ビジュアライザー）を許可"
            showBluetooth && !hasBluetooth -> "Bluetoothを許可"
            showNotifications && !hasNotifications -> "実行状態の通知を許可"
            !hasUsageAccess -> "使用状況へのアクセスを許可"
            else -> "次へ"
        }
        OnboardingTopOverlayStep -> if (hasTopOverlay) "次へ" else "上部表示をオンにする"
        OnboardingAdvancedStep -> "この設定で進む"
        else -> when {
            !connectionsReady -> "必須の連携を設定する"
            !hasTopOverlay -> "上部表示をオンにする"
            active -> "ホームへ"
            hasOverlay -> "Islandをオンにする"
            else -> "表示の許可を設定"
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Box(
                    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Button(
                        onClick = {
                            when (page) {
                                0, 1 -> page++
                                OnboardingConnectionsStep -> when {
                                    !hasListener -> onOpenListener()
                                    !hasAudio -> onRequestAudio()
                                    showBluetooth && !hasBluetooth -> onRequestBluetooth()
                                    showNotifications && !hasNotifications -> onRequestNotifications()
                                    !hasUsageAccess -> onOpenUsageAccess()
                                    else -> page = OnboardingTopOverlayStep
                                }
                                OnboardingTopOverlayStep -> if (canAdvanceFromOnboardingTopOverlay(hasTopOverlay)) {
                                    page = OnboardingAdvancedStep
                                } else {
                                    waitingForTopOverlay = true
                                    onEnableTopOverlay()
                                }
                                OnboardingAdvancedStep -> {
                                    onSaveConnections(setupMapSync, setupWalletAmount)
                                    page = OnboardingFinalStep
                                }
                                else -> when {
                                    !connectionsReady -> page = OnboardingConnectionsStep
                                    !hasTopOverlay -> {
                                        page = OnboardingTopOverlayStep
                                        waitingForTopOverlay = true
                                        onEnableTopOverlay()
                                    }
                                    active -> onClose()
                                    else -> {
                                        waitingForStart = true
                                        onEnable()
                                    }
                                }
                            }
                        },
                        modifier = Modifier.widthIn(max = 506.dp).fillMaxWidth().heightIn(min = 54.dp),
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(label) }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.widthIn(max = 550.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (page > 0) {
                        TextButton(onClick = { page-- }, modifier = Modifier.heightIn(min = 48.dp)) { Text("戻る") }
                    }
                    Spacer(Modifier.weight(1f))
                    if (canSkipOnboarding(page, hasTopOverlay, connectionsReady)) {
                        TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text("あとで") }
                    }
                }
                AnimatedContent(
                    targetState = page,
                    transitionSpec = { (fadeIn(effect) togetherWith fadeOut(effect)).using(null) },
                    label = "onboardingStep",
                ) { step ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                        if (step == 0 || step == 1 || step == OnboardingFinalStep) SettingsIslandPreview(animateShowcase = step == 0)
                        val title = when (step) {
                            0 -> "Island Expressive"
                            1 -> "配色を選ぶ"
                            OnboardingConnectionsStep -> "機能を連携する"
                            OnboardingTopOverlayStep -> "Islandの上部表示をオンにする"
                            OnboardingAdvancedStep -> "追加の連携を設定する"
                            else -> "Islandを有効にする"
                        }
                        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLargeEmphasized)
                        when (step) {
                            0 -> Text(
                                "音楽、ナビ、タイマーを画面の上端で確認できます。",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            1 -> SettingsPalettePicker(palette, dark, onPalette)
                            OnboardingConnectionsStep -> {
                                Text("音楽の波形表示やナビ・Bluetooth連携を正しく動かすため、最初にすべての連携を設定します。",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val totalItems = 3 + (if (showBluetooth) 1 else 0) + (if (showNotifications) 1 else 0)
                                var itemIndex = 0
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    SegmentedActionItem(
                                        title = if (hasListener) "音楽とマップ" else "音楽とマップを連携",
                                        subtitle = if (hasListener) "曲名・ナビ・通話・タイマーを表示します" else "Androidの設定で通知へのアクセスを許可します",
                                        badge = if (hasListener) "許可済み" else "必須",
                                        positive = hasListener,
                                        onClick = onOpenListener,
                                        index = itemIndex++,
                                        count = totalItems,
                                        icon = Symbols.NotificationsNone,
                                    )
                                    SegmentedActionItem(
                                        title = if (hasAudio) "音声解析（ビジュアライザー）" else "音声解析を許可",
                                        subtitle = if (hasAudio) "音楽に合わせて波形がリアルタイムに動きます" else "波形表示のために音声権限を許可します（マイク録音は行いません）",
                                        badge = if (hasAudio) "許可済み" else "必須",
                                        positive = hasAudio,
                                        onClick = onRequestAudio,
                                        index = itemIndex++,
                                        count = totalItems,
                                        icon = Symbols.GraphicEq,
                                    )
                                    if (showBluetooth) {
                                        SegmentedActionItem(
                                            title = if (hasBluetooth) "Bluetooth" else "Bluetoothを連携",
                                            subtitle = if (hasBluetooth) "イヤホンなどの接続と残量を表示します" else "「付近のデバイス」を許可します",
                                            badge = if (hasBluetooth) "許可済み" else "必須",
                                            positive = hasBluetooth,
                                            onClick = onRequestBluetooth,
                                            index = itemIndex++,
                                            count = totalItems,
                                            icon = Symbols.Bluetooth,
                                        )
                                    }
                                    if (showNotifications) {
                                        SegmentedActionItem(
                                            title = if (hasNotifications) "実行状態の通知" else "実行状態の通知を許可",
                                            subtitle = if (hasNotifications) "バックグラウンドでIslandを安定動作させます" else "OSに停止されにくくするため通知を許可します",
                                            badge = if (hasNotifications) "許可済み" else "必須",
                                            positive = hasNotifications,
                                            onClick = onRequestNotifications,
                                            index = itemIndex++,
                                            count = totalItems,
                                            icon = Symbols.Info,
                                        )
                                    }
                                    SegmentedActionItem(
                                        title = "使用状況へのアクセス",
                                        subtitle = "再生元のアプリを表示中はIslandを隠します",
                                        badge = if (hasUsageAccess) "許可済み" else "必須",
                                        positive = hasUsageAccess,
                                        onClick = onOpenUsageAccess,
                                        index = itemIndex,
                                        count = totalItems,
                                        icon = Symbols.Smartphone,
                                    )
                                }
                            }
                            OnboardingTopOverlayStep -> {
                                Text(
                                    "ステータスバーやカメラ周りに重ねて自然に表示するため、初期設定で「Islandの上部表示」をオンにする必要があります。",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                SegmentedActionItem(
                                    title = if (hasTopOverlay) "Islandの上部表示" else "Islandの上部表示をオンにする",
                                    subtitle = if (hasTopOverlay) {
                                        "ステータスバーの上に重ねて表示できます"
                                    } else {
                                        "Androidのユーザー補助で「Island Expressive」を有効にします"
                                    },
                                    badge = if (hasTopOverlay) "許可済み" else "必須",
                                    positive = hasTopOverlay,
                                    onClick = {
                                        waitingForTopOverlay = true
                                        onEnableTopOverlay()
                                    },
                                    index = 0,
                                    count = 1,
                                    icon = Symbols.Layers,
                                )
                            }
                            OnboardingAdvancedStep -> {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    SegmentedSwitchItem(
                                        title = "ナビゲーションを同期",
                                        description = "次に曲がる方向や距離を表示します",
                                        checked = setupMapSync,
                                        onCheckedChange = { setupMapSync = it },
                                        index = 0,
                                        count = 2,
                                        icon = Symbols.Layers,
                                    )
                                    SegmentedSwitchItem(
                                        title = "購入金額を表示",
                                        description = "Google ウォレットの購入通知に含まれる金額を表示します",
                                        checked = setupWalletAmount,
                                        onCheckedChange = { setupWalletAmount = it },
                                        index = 1,
                                        count = 2,
                                        icon = Symbols.NotificationsNone,
                                    )
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    SettingsHeading("端末内ADB")
                                    LocalAdbPanel(duringOnboarding = true)
                                }
                            }
                            else -> Text(
                                if (hasOverlay) "準備ができました。Islandをオンにしてホームへ進みます。"
                                else "Islandを画面の上端に出すには「他のアプリの上に表示」を許可します。",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
