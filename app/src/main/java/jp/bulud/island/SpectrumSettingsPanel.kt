@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package jp.bulud.island

import androidx.compose.ui.res.stringResource

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun SpectrumSettingsPanel(prefs: SharedPreferences) {
    val options by SpectrumPreferences.options.collectAsState()
    val scheme = MaterialTheme.colorScheme
    var editRange by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = scheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { editRange = true }
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(MaterialShapes.Clover4Leaf.toShape())
                            .background(scheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Symbols.GraphicEq, null, Modifier.size(20.dp), tint = scheme.onSurface)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.frequency_range), style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(
                            "${options.range.low.toInt()} – ${options.range.high.toInt()} Hz",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(Symbols.ChevronRight, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
            }

            Row(
                modifier = Modifier.fillMaxWidth().height(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(scheme.primary))
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(scheme.secondary))
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(scheme.tertiary))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.bass_range, options.range.low.toInt(), options.range.bassEnd.toInt()),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.mids_range, options.range.bassEnd.toInt(), options.range.midEnd.toInt()),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.treble_range, options.range.midEnd.toInt(), options.range.high.toInt()),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }

    if (editRange) {
        var values by remember {
            mutableStateOf(
                listOf(options.range.low, options.range.bassEnd, options.range.midEnd, options.range.high)
                    .map { it.toInt().toString() },
            )
        }
        val numbers = values.map { it.toFloatOrNull() }
        val range = if (numbers.all { it != null }) SpectrumRange(numbers[0]!!, numbers[1]!!, numbers[2]!!, numbers[3]!!) else null
        AlertDialog(
            onDismissRequest = { editRange = false },
            title = { Text(stringResource(R.string.set_frequency_range), fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(stringResource(R.string.lower_limit), stringResource(R.string.bass_mids_boundary), stringResource(R.string.mids_treble_boundary), stringResource(R.string.upper_limit)).forEachIndexed { i, label ->
                        OutlinedTextField(
                            values[i],
                            { input -> values = values.toMutableList().also { it[i] = input.filter(Char::isDigit).take(5) } },
                            label = { Text(label) },
                            suffix = { Text("Hz") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                        )
                    }
                    Text(stringResource(R.string.enter_frequencies_ascending), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = range?.valid() == true,
                    onClick = {
                        range?.let {
                            prefs.edit()
                                .putFloat("frequency_low", it.low)
                                .putFloat("frequency_bass", it.bassEnd)
                                .putFloat("frequency_mid", it.midEnd)
                                .putFloat("frequency_high", it.high)
                                .apply()
                        }
                        editRange = false
                    },
                ) { Text(stringResource(R.string.apply)) }
            },
            dismissButton = { TextButton(onClick = { editRange = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
