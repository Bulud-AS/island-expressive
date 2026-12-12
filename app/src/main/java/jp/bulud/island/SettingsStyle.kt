package jp.bulud.island

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

internal enum class StyleOption(val key: String, val label: Int) {
    SwitchIcons("settings_switch_icons", R.string.switch_icons),
    Continuous("settings_continuous", R.string.settings_continuous),
    Floating("settings_floating", R.string.floating_nav),
}

internal val LocalStyle = compositionLocalOf<Set<StyleOption>> { emptySet() }

@Composable
internal fun rememberSettingsStyle(prefs: SharedPreferences): Set<StyleOption> {
    fun read() = StyleOption.entries.filterTo(mutableSetOf()) { prefs.getBoolean(it.key, false) }
    var style by remember(prefs) { mutableStateOf<Set<StyleOption>>(read()) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || StyleOption.entries.any { it.key == key }) style = read()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return style
}

@Composable
internal fun SettingsStylePanel(prefs: SharedPreferences) {
    SettingsHeading(stringResource(R.string.settings_style))
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        StyleOption.entries.forEachIndexed { index, option ->
            SegmentedSwitchItem(
                stringResource(option.label), "", option in LocalStyle.current,
                { prefs.edit().putBoolean(option.key, it).apply() }, index, StyleOption.entries.size,
            )
        }
    }
}

@Composable
internal fun SettingsSwitch(checked: Boolean) {
    if (LocalSimple.current) {
        SimpleMark(checked)
        return
    }
    val icons = StyleOption.SwitchIcons in LocalStyle.current
    Switch(checked, onCheckedChange = null, thumbContent = if (!icons) null else {
        {
            val ink = LocalContentColor.current
            Canvas(Modifier.size(16.dp)) {
                fun line(x: Float, y: Float, endX: Float, endY: Float) {
                    drawLine(ink, Offset(x, y) * size.width, Offset(endX, endY) * size.width,
                        2.dp.toPx(), StrokeCap.Round)
                }
                if (checked) {
                    line(.15f, .5f, .38f, .73f)
                    line(.38f, .73f, .85f, .26f)
                } else {
                    line(.25f, .25f, .75f, .75f)
                    line(.25f, .75f, .75f, .25f)
                }
            }
        }
    })
}

@Composable
internal fun InfoHeading(title: String, text: String) {
    var open by remember { mutableStateOf(false) }
    SectionHeader(title = title, trailing = {
        IconButton(onClick = { open = true }) {
            Icon(Symbols.Info, stringResource(R.string.show_feature_details, title))
        }
    })
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { open = false }) { Text(stringResource(R.string.hide_details)) }
        },
    )
}
