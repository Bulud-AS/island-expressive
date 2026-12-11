@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package jp.bulud.island

import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val PreviewPillFill = Color(0xFF15151C)
private val FontDocumentMimeTypes = arrayOf(
    "font/ttf",
    "font/otf",
    "font/collection",
    "font/*",
    "application/x-font-ttf",
    "application/x-font-opentype",
    "application/octet-stream",
)

@Composable
internal fun FontStyleSettingsPanel(
    prefs: SharedPreferences,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val options by FontStylePreferences.options.collectAsState()
    var selectedLanguageId by rememberSaveable { mutableStateOf(options.activeLanguage.id) }
    val selectedLanguage = FontLanguageScope.fromId(selectedLanguageId)
    var selectedSlotId by rememberSaveable { mutableStateOf(IslandFontSlot.Timer.id) }
    var lastNavSlotId by rememberSaveable { mutableStateOf(IslandFontSlot.NavFlight.id) }
    val selectedSlot = IslandFontSlot.fromId(selectedSlotId)
    if (selectedSlot.isNavigationSlot && lastNavSlotId != selectedSlot.id) {
        lastNavSlotId = selectedSlot.id
    }
    val currentConfig = options.configFor(selectedSlot, selectedLanguage)
    var importFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var importing by remember { mutableStateOf(false) }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        importFeedback = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                CustomFontStorage.importFromUri(context, prefs, uri)
            }
            importing = false
            when (result) {
                is CustomFontImportResult.Success -> {
                    FontStylePreferences.setSlotConfig(
                        prefs,
                        selectedSlot,
                        SlotFontConfig.CustomFile(result.entry.id),
                        selectedLanguage,
                    )
                    importFeedback = true to context.getString(R.string.font_import_success, result.entry.displayName)
                }
                is CustomFontImportResult.Failure -> {
                    val messageRes = when (result.error) {
                        CustomFontImportError.TooLarge -> R.string.font_import_error_too_large
                        CustomFontImportError.InsufficientStorage -> R.string.font_import_error_storage
                        CustomFontImportError.UnsupportedFormat -> R.string.font_import_error_format
                        CustomFontImportError.InvalidFont -> R.string.font_import_error_invalid
                        CustomFontImportError.Unreadable -> R.string.font_import_error_unreadable
                    }
                    importFeedback = false to context.getString(messageRes)
                }
            }
        }
    }

    val previewFamily = previewFontForSlot(selectedSlot, options, selectedLanguage)
    val activeStyleLabel = configDisplayName(currentConfig, options)

    FontIslandPreviewCard(
        slot = selectedSlot,
        language = selectedLanguage,
        fontFamily = previewFamily,
        activeStyleLabel = activeStyleLabel,
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
            title = stringResource(R.string.font_target_language),
        )
        FontLanguageStrip(
            selected = selectedLanguage,
            options = options,
            onSelect = { selectedLanguageId = it.id },
        )
        Text(
            stringResource(R.string.font_alnum_priority_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val priorityChoices = listOf(
                AlphanumericPriority.English to R.string.font_alnum_priority_english,
                AlphanumericPriority.Local to R.string.font_alnum_priority_local,
            )
            priorityChoices.forEachIndexed { index, (choice, labelRes) ->
                SegmentedButton(
                    selected = options.alphanumericPriority == choice,
                    onClick = { FontStylePreferences.setAlphanumericPriority(prefs, choice) },
                    shape = SegmentedButtonDefaults.itemShape(index, priorityChoices.size),
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Text(stringResource(labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
            title = stringResource(R.string.font_target_activity),
            trailing = {
                TextButton(
                    onClick = {
                        FontStylePreferences.resetDefaults(prefs, selectedLanguage)
                        importFeedback = null
                    },
                    enabled = options.hasAnyOverride(selectedLanguage),
                ) {
                    Text(stringResource(R.string.reset_defaults))
                }
            },
        )
        FontSlotStrip(
            selected = selectedSlot,
            lastNavSlot = IslandFontSlot.fromId(lastNavSlotId).takeIf { it.isNavigationSlot } ?: IslandFontSlot.NavFlight,
            language = selectedLanguage,
            options = options,
            onSelect = { slot ->
                selectedSlotId = slot.id
                if (slot.isNavigationSlot) lastNavSlotId = slot.id
            },
        )
        AnimatedVisibility(
            visible = selectedSlot.isNavigationSlot,
            enter = fadeIn(expressiveEffectsSpec()) + expandVertically(),
            exit = fadeOut(expressiveEffectsSpec()) + shrinkVertically(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.font_transport_mode),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                NavigationModeSlotStrip(
                    selected = selectedSlot,
                    language = selectedLanguage,
                    options = options,
                    onSelect = { slot ->
                        selectedSlotId = slot.id
                        lastNavSlotId = slot.id
                    },
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.font_current_selection, activeStyleLabel),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(
            onClick = { FontStylePreferences.applyToAll(prefs, currentConfig, selectedLanguage) },
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(stringResource(R.string.font_apply_to_all), maxLines = 1)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
            title = stringResource(R.string.font_presets_title),
            subtitle = stringResource(R.string.font_presets_subtitle),
        )
        FontPresetGrid(
            currentConfig = currentConfig,
            language = selectedLanguage,
            onSelect = { preset -> FontStylePreferences.selectPreset(prefs, selectedSlot, preset, selectedLanguage) },
        )
    }

    val robotoConfig = currentConfig as? SlotFontConfig.Roboto
    val mPlus1Config = currentConfig as? SlotFontConfig.MPlus1
    AnimatedVisibility(
        visible = robotoConfig != null || mPlus1Config != null,
        enter = fadeIn(expressiveEffectsSpec()) + expandVertically(),
        exit = fadeOut(expressiveEffectsSpec()) + shrinkVertically(),
    ) {
        if (robotoConfig != null) {
            RobotoFlexAxesEditor(
                config = robotoConfig,
                slot = selectedSlot,
                previewFamily = previewFamily,
                onChange = { transform -> FontStylePreferences.updateRobotoAxes(prefs, selectedSlot, selectedLanguage, transform) },
                onResetPreset = { FontStylePreferences.resetSlotAxesToPreset(prefs, selectedSlot, selectedLanguage) },
            )
        } else if (mPlus1Config != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader(
                    title = stringResource(R.string.font_axes_title),
                    trailing = {
                        TextButton(
                            onClick = { FontStylePreferences.resetSlotAxesToPreset(prefs, selectedSlot, selectedLanguage) },
                            enabled = mPlus1Config.isCustomized,
                        ) {
                            Text(stringResource(R.string.font_reset_preset))
                        }
                    },
                )
                SegmentedSliderItem(
                    label = stringResource(R.string.font_axis_weight),
                    value = mPlus1Config.weight.toFloat(),
                    range = 100f..900f,
                    onValueChange = { v ->
                        FontStylePreferences.updateMPlus1Weight(prefs, selectedSlot, selectedLanguage, v.roundToInt())
                    },
                    index = 0,
                    count = 1,
                    valueLabel = mPlus1Config.weight.toString(),
                )
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
            title = stringResource(R.string.font_custom_files_title),
            subtitle = stringResource(R.string.font_custom_files_subtitle),
        )
        FilledTonalButton(
            onClick = { fontPicker.launch(FontDocumentMimeTypes) },
            enabled = !importing,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(
                if (importing) stringResource(R.string.font_importing)
                else stringResource(R.string.font_import_button),
            )
        }
        importFeedback?.let { (ok, message) ->
            val scheme = MaterialTheme.colorScheme
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = if (ok) scheme.secondaryContainer else scheme.errorContainer,
            ) {
                Text(
                    message,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ok) scheme.onSecondaryContainer else scheme.onErrorContainer,
                )
            }
        }
        if (options.importedFonts.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    stringResource(R.string.font_custom_files_empty),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                options.importedFonts.forEachIndexed { index, entry ->
                    val selected = currentConfig is SlotFontConfig.CustomFile && currentConfig.fontId == entry.id
                    ImportedFontRow(
                        entry = entry,
                        selected = selected,
                        sampleText = selectedLanguage.sampleGlyph,
                        index = index,
                        count = options.importedFonts.size,
                        onSelect = {
                            FontStylePreferences.setSlotConfig(
                                prefs,
                                selectedSlot,
                                SlotFontConfig.CustomFile(entry.id),
                                selectedLanguage,
                            )
                        },
                        onDelete = {
                            FontStylePreferences.removeImportedFont(prefs, entry.id)
                            importFeedback = null
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun configDisplayName(
    config: SlotFontConfig,
    options: FontStyleOptions,
): String = when (config) {
    is SlotFontConfig.Roboto -> {
        val base = stringResource(config.basePreset.labelRes)
        if (config.isCustomized) stringResource(R.string.font_preset_customized_name, base) else base
    }
    is SlotFontConfig.GoogleSans -> stringResource(config.basePreset.labelRes)
    SlotFontConfig.MPlusRounded -> stringResource(IslandFontPreset.MPlusRounded.labelRes)
    is SlotFontConfig.MPlus1 -> {
        val base = stringResource(config.basePreset.labelRes)
        if (config.isCustomized) stringResource(R.string.font_preset_customized_name, base) else base
    }
    is SlotFontConfig.CustomFile -> options.importedFont(config.fontId)?.displayName
        ?: stringResource(IslandFontPreset.RobotoClean.labelRes)
}

@Composable
private fun FontIslandPreviewCard(
    slot: IslandFontSlot,
    language: FontLanguageScope,
    fontFamily: FontFamily,
    activeStyleLabel: String,
) {
    val scheme = MaterialTheme.colorScheme
    val slotName = if (slot.isNavigationSlot) {
        "${stringResource(R.string.maps)} · ${stringResource(slot.labelRes)}"
    } else {
        stringResource(slot.labelRes)
    }
    val previewDesc = stringResource(R.string.font_preview_description, slotName, activeStyleLabel)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 168.dp)
            .semantics { contentDescription = previewDesc },
        shape = RoundedCornerShape(topStart = 29.dp, topEnd = 29.dp, bottomEnd = 29.dp, bottomStart = 12.dp),
        color = scheme.secondaryContainer,
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp)) {
            Canvas(Modifier.matchParentSize()) {
                drawRoundRect(
                    scheme.primary.copy(alpha = 0.20f),
                    Offset(-size.width * 0.08f, size.height * 0.45f),
                    Size(size.width * 0.68f, size.height * 0.72f),
                    CornerRadius(64.dp.toPx()),
                )
                drawCircle(
                    scheme.tertiary.copy(alpha = 0.18f),
                    radius = size.height * 0.50f,
                    center = Offset(size.width * 0.88f, size.height * 0.22f),
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = PreviewPillFill,
                    modifier = Modifier.widthIn(min = 216.dp, max = 320.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            Modifier
                                .size(11.dp)
                                .background(Color.Black, CircleShape),
                        )
                        Spacer(Modifier.height(2.dp))
                        val primarySample = if (language == FontLanguageScope.Japanese || language == FontLanguageScope.Chinese) {
                            "${language.sampleGlyph} · ${slot.samplePrimary}"
                        } else {
                            slot.samplePrimary
                        }
                        Text(
                            text = primarySample,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFamily = fontFamily,
                                fontSize = if (language == FontLanguageScope.Japanese || language == FontLanguageScope.Chinese) 24.sp else 30.sp,
                                lineHeight = 32.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = Color(0xFFF7F5FF),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (slot.sampleSecondary.isNotBlank()) {
                            Text(
                                text = slot.sampleSecondary,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = fontFamily,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = Color(0xFFBDC0CC),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    text = "${language.nativeName} · $slotName · $activeStyleLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private sealed interface ActivityGroupItem {
    val labelRes: Int
    data class Single(val slot: IslandFontSlot) : ActivityGroupItem {
        override val labelRes: Int get() = slot.labelRes
    }
    data object Maps : ActivityGroupItem {
        override val labelRes: Int get() = R.string.maps
    }
}

private val ActivityGroups: List<ActivityGroupItem> = listOf(
    ActivityGroupItem.Single(IslandFontSlot.Music),
    ActivityGroupItem.Maps,
    ActivityGroupItem.Single(IslandFontSlot.Timer),
    ActivityGroupItem.Single(IslandFontSlot.Charging),
    ActivityGroupItem.Single(IslandFontSlot.Payment),
    ActivityGroupItem.Single(IslandFontSlot.Call),
    ActivityGroupItem.Single(IslandFontSlot.Bluetooth),
)

@Composable
private fun FontLanguageStrip(
    selected: FontLanguageScope,
    options: FontStyleOptions,
    onSelect: (FontLanguageScope) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (lang in FontLanguageScope.entries) {
            val isSelected = lang == selected
            val customized = options.hasAnyOverride(lang)
            val radius by animateDpAsState(if (isSelected) 22.dp else 13.dp, expressiveSpatialSpec<Dp>(), label = "langShape")
            val bg by animateColorAsState(
                if (isSelected) scheme.primary else scheme.surfaceContainerLow,
                expressiveEffectsSpec<Color>(), label = "langBg",
            )
            val fg by animateColorAsState(
                if (isSelected) scheme.onPrimary else scheme.onSurface,
                expressiveEffectsSpec<Color>(), label = "langFg",
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(radius))
                    .background(bg)
                    .selectable(isSelected, role = Role.RadioButton, onClick = { onSelect(lang) })
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (customized) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .background(if (isSelected) scheme.onPrimary else scheme.primary, CircleShape),
                    )
                }
                Text(
                    lang.nativeName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FontSlotStrip(
    selected: IslandFontSlot,
    lastNavSlot: IslandFontSlot,
    language: FontLanguageScope,
    options: FontStyleOptions,
    onSelect: (IslandFontSlot) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (group in ActivityGroups) {
            val isSelected = when (group) {
                is ActivityGroupItem.Single -> selected == group.slot
                ActivityGroupItem.Maps -> selected.isNavigationSlot
            }
            val customized = when (group) {
                is ActivityGroupItem.Single -> options.isSlotCustomized(group.slot, language)
                ActivityGroupItem.Maps -> IslandFontSlot.navigationSlots.any { options.isSlotCustomized(it, language) }
            }
            val radius by animateDpAsState(if (isSelected) 22.dp else 13.dp, expressiveSpatialSpec<Dp>(), label = "slotShape")
            val bg by animateColorAsState(
                if (isSelected) scheme.primary else scheme.surfaceContainerLow,
                expressiveEffectsSpec<Color>(), label = "slotBg",
            )
            val fg by animateColorAsState(
                if (isSelected) scheme.onPrimary else scheme.onSurface,
                expressiveEffectsSpec<Color>(), label = "slotFg",
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(radius))
                    .background(bg)
                    .selectable(
                        isSelected,
                        role = Role.RadioButton,
                        onClick = {
                            when (group) {
                                is ActivityGroupItem.Single -> onSelect(group.slot)
                                ActivityGroupItem.Maps -> onSelect(if (selected.isNavigationSlot) selected else lastNavSlot)
                            }
                        },
                    )
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (customized) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .background(if (isSelected) scheme.onPrimary else scheme.primary, CircleShape),
                    )
                }
                Text(
                    stringResource(group.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun NavigationModeSlotStrip(
    selected: IslandFontSlot,
    language: FontLanguageScope,
    options: FontStyleOptions,
    onSelect: (IslandFontSlot) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (slot in IslandFontSlot.navigationSlots) {
            val isSelected = slot == selected
            val customized = options.isSlotCustomized(slot, language)
            val radius by animateDpAsState(if (isSelected) 20.dp else 12.dp, expressiveSpatialSpec<Dp>(), label = "navModeShape")
            val bg by animateColorAsState(
                if (isSelected) scheme.secondaryContainer else scheme.surfaceContainerLow,
                expressiveEffectsSpec<Color>(), label = "navModeBg",
            )
            val fg by animateColorAsState(
                if (isSelected) scheme.onSecondaryContainer else scheme.onSurface,
                expressiveEffectsSpec<Color>(), label = "navModeFg",
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(radius))
                    .background(bg)
                    .selectable(isSelected, role = Role.RadioButton, onClick = { onSelect(slot) })
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (customized) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .background(scheme.primary, CircleShape),
                    )
                }
                Text(
                    stringResource(slot.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FontPresetGrid(
    currentConfig: SlotFontConfig,
    language: FontLanguageScope,
    onSelect: (IslandFontPreset) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    val scheme = MaterialTheme.colorScheme
    val selectedPreset = when (currentConfig) {
        is SlotFontConfig.Roboto -> currentConfig.basePreset
        is SlotFontConfig.GoogleSans -> currentConfig.basePreset
        SlotFontConfig.MPlusRounded -> IslandFontPreset.MPlusRounded
        is SlotFontConfig.MPlus1 -> currentConfig.basePreset
        is SlotFontConfig.CustomFile -> null
    }
    val isCustomizedPreset = (currentConfig as? SlotFontConfig.Roboto)?.isCustomized == true ||
        (currentConfig as? SlotFontConfig.MPlus1)?.isCustomized == true
    val orderedPresets = remember(language) {
        if (language == FontLanguageScope.Japanese) {
            IslandFontPreset.entries.sortedByDescending { it.isJapanesePreset }
        } else {
            IslandFontPreset.entries
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 280.dp && fontScale <= 1.35f) 2 else 1
        Column(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (row in orderedPresets.chunked(columns)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (preset in row) {
                        val selected = selectedPreset == preset
                        val fontFamily = remember(preset, selected, currentConfig) {
                            when {
                                selected && currentConfig is SlotFontConfig.Roboto -> robotoFlexFamily(currentConfig.axes)
                                selected && currentConfig is SlotFontConfig.MPlus1 -> mPlus1Family(currentConfig.weight)
                                else -> resolveBuiltInPreset(preset)
                            }
                        }
                        val radius by animateDpAsState(if (selected) 24.dp else 14.dp, expressiveSpatialSpec<Dp>(), label = "fontTileShape")
                        val bg by animateColorAsState(
                            if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow,
                            expressiveEffectsSpec<Color>(), label = "fontTileBg",
                        )
                        val tag = if (selected && isCustomizedPreset) {
                            "${preset.engineTag} · ${stringResource(R.string.font_customized_badge)}"
                        } else {
                            preset.engineTag
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(radius))
                                .background(bg)
                                .selectable(selected, role = Role.RadioButton, onClick = { onSelect(preset) })
                                .heightIn(min = 96.dp)
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selected) {
                                    Icon(Symbols.CheckCircle, null, Modifier.size(18.dp), tint = scheme.primary)
                                }
                            }
                            Text(
                                language.sampleGlyph,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = fontFamily,
                                    fontSize = 22.sp,
                                    lineHeight = 26.sp,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(preset.labelRes),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun RobotoFlexAxesEditor(
    config: SlotFontConfig.Roboto,
    slot: IslandFontSlot,
    previewFamily: FontFamily,
    onChange: ((RobotoFlexAxes) -> RobotoFlexAxes) -> Unit,
    onResetPreset: () -> Unit,
) {
    val axes = config.axes.clamped()
    val scheme = MaterialTheme.colorScheme
    var showDetailedAxes by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SectionHeader(
                title = stringResource(R.string.font_axes_title),
                subtitle = stringResource(R.string.font_axes_base_subtitle, stringResource(config.basePreset.labelRes)),
                trailing = {
                    TextButton(onClick = onResetPreset, enabled = config.isCustomized) {
                        Text(stringResource(R.string.font_reset_preset))
                    }
                },
            )
            // Compact live specimen right above the sliders so every axis change is visible without scrolling back up.
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 5.dp),
                shape = RoundedCornerShape(20.dp),
                color = PreviewPillFill,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Aa Bb gq 123",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = previewFamily,
                            fontSize = 24.sp,
                            lineHeight = 28.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color(0xFFF7F5FF),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        slot.samplePrimary,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = previewFamily,
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color(0xFFBDC0CC),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            SegmentedSliderItem(
                label = stringResource(R.string.font_axis_weight),
                value = axes.weight.toFloat(),
                range = 100f..1000f,
                onValueChange = { value -> onChange { it.copy(weight = (value / 10f).roundToInt() * 10) } },
                index = 0,
                count = 5,
                valueLabel = axes.weight.toString(),
            )
            SegmentedSliderItem(
                label = stringResource(R.string.font_axis_width),
                value = axes.width,
                range = 25f..151f,
                onValueChange = { value -> onChange { it.copy(width = value.roundToInt().toFloat()) } },
                index = 1,
                count = 5,
                valueLabel = "${axes.width.roundToInt()}%",
            )
            SegmentedSliderItem(
                label = stringResource(R.string.font_axis_slant),
                value = axes.slant,
                range = -10f..0f,
                onValueChange = { value -> onChange { it.copy(slant = (value * 2f).roundToInt() / 2f) } },
                index = 2,
                count = 5,
                valueLabel = "${formatAxisValue(axes.slant)}°",
            )
            SegmentedSliderItem(
                label = stringResource(R.string.font_axis_grade),
                value = axes.grade,
                range = -200f..150f,
                onValueChange = { value -> onChange { it.copy(grade = (value / 5f).roundToInt() * 5f) } },
                index = 3,
                count = 5,
                valueLabel = axes.grade.roundToInt().toString(),
            )
            SegmentedSliderItem(
                label = stringResource(R.string.font_axis_opsz),
                value = axes.opticalSize,
                range = 8f..144f,
                onValueChange = { value -> onChange { it.copy(opticalSize = value.roundToInt().toFloat()) } },
                index = 4,
                count = 5,
                valueLabel = "${axes.opticalSize.roundToInt()} pt",
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = if (showDetailedAxes) segmentedShape(0, 9) else RoundedCornerShape(22.dp),
                color = scheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDetailedAxes = !showDetailedAxes }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.font_axes_detail_toggle),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = scheme.onSurface,
                        )
                        Text(
                            "XOPQ ${axes.thickStroke.roundToInt()} · YOPQ ${axes.thinStroke.roundToInt()} · XTRA ${axes.counterWidth.roundToInt()} · YTFI ${axes.figureHeight.roundToInt()}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        if (showDetailedAxes) Symbols.ExpandLess else Symbols.ExpandMore,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
            AnimatedVisibility(
                visible = showDetailedAxes,
                enter = fadeIn(expressiveEffectsSpec()) + expandVertically(),
                exit = fadeOut(expressiveEffectsSpec()) + shrinkVertically(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    SegmentedSliderItem(
                        label = stringResource(R.string.font_axis_xopq),
                        value = axes.thickStroke,
                        range = 27f..175f,
                        onValueChange = { value -> onChange { it.copy(thickStroke = value.roundToInt().toFloat()) } },
                        index = 1,
                        count = 9,
                        valueLabel = axes.thickStroke.roundToInt().toString(),
                    )
                    SegmentedSliderItem(
                        label = stringResource(R.string.font_axis_yopq),
                        value = axes.thinStroke,
                        range = 25f..135f,
                        onValueChange = { value -> onChange { it.copy(thinStroke = value.roundToInt().toFloat()) } },
                        index = 2,
                        count = 9,
                        valueLabel = axes.thinStroke.roundToInt().toString(),
                    )
                    SegmentedSliderItem(
                        label = stringResource(R.string.font_axis_xtra),
                        value = axes.counterWidth,
                        range = 323f..603f,
                        onValueChange = { value -> onChange { it.copy(counterWidth = value.roundToInt().toFloat()) } },
                        index = 3,
                        count = 9,
                        valueLabel = axes.counterWidth.roundToInt().toString(),
                    )
                    SegmentedSliderItem(
                        label = stringResource(R.string.font_axis_ytuc),
                        value = axes.uppercaseHeight,
                        range = 528f..760f,
                        onValueChange = { value -> onChange { it.copy(uppercaseHeight = value.roundToInt().toFloat()) } },
                        index = 4,
                        count = 9,
                        valueLabel = axes.uppercaseHeight.roundToInt().toString(),
                    )
                    SegmentedSliderItem(
                        label = stringResource(R.string.font_axis_ytlc),
                        value = axes.lowercaseHeight,
                        range = 416f..570f,
                        onValueChange = { value -> onChange { it.copy(lowercaseHeight = value.roundToInt().toFloat()) } },
                        index = 5,
                        count = 9,
                        valueLabel = axes.lowercaseHeight.roundToInt().toString(),
                    )
                    SegmentedSliderItem(
                        label = stringResource(R.string.font_axis_ytfi),
                        value = axes.figureHeight,
                        range = 560f..788f,
                        onValueChange = { value -> onChange { it.copy(figureHeight = value.roundToInt().toFloat()) } },
                        index = 6,
                        count = 9,
                        valueLabel = axes.figureHeight.roundToInt().toString(),
                    )
                    SegmentedSliderItem(
                        label = stringResource(R.string.font_axis_ytas),
                        value = axes.ascenderHeight,
                        range = 649f..854f,
                        onValueChange = { value -> onChange { it.copy(ascenderHeight = value.roundToInt().toFloat()) } },
                        index = 7,
                        count = 9,
                        valueLabel = axes.ascenderHeight.roundToInt().toString(),
                    )
                    SegmentedSliderItem(
                        label = stringResource(R.string.font_axis_ytde),
                        value = axes.descenderDepth,
                        range = -305f..-98f,
                        onValueChange = { value -> onChange { it.copy(descenderDepth = value.roundToInt().toFloat()) } },
                        index = 8,
                        count = 9,
                        valueLabel = axes.descenderDepth.roundToInt().toString(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportedFontRow(
    entry: ImportedFontEntry,
    selected: Boolean,
    sampleText: String,
    index: Int,
    count: Int,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val family = remember(entry.filePath, entry.importedAt) {
        customFileFontFamily(entry.filePath, entry.importedAt)
    }
    val bg by animateColorAsState(
        if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow,
        expressiveEffectsSpec<Color>(), label = "customFontBg",
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = segmentedShape(index, count),
        color = bg,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(selected, role = Role.RadioButton, onClick = onSelect)
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        entry.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (selected) {
                        Icon(Symbols.CheckCircle, null, Modifier.size(16.dp), tint = scheme.primary)
                    }
                }
                Text(
                    sampleText,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = family,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                onClick = onDelete,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.delete), color = scheme.error)
            }
        }
    }
}
