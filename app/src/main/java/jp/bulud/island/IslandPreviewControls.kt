@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun IslandPreviewControls(active: IslandPreview?, onPreview: (IslandPreview?) -> Unit) {
    val context = LocalContext.current
    val current = active ?: IslandPreview()
    val map = current.navigation
    fun show(preview: IslandPreview) = onPreview(preview.activeOrNull())

    Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsHeading(stringResource(R.string.compact_display), Modifier.padding(bottom = 5.dp))
            SegmentedSwitchItem(stringResource(R.string.music), "", current.music != null, { enabled ->
                show(current.copy(music = if (enabled) IslandPreview.Music() else null))
            }, 0, 3, Symbols.MusicNote)
            SegmentedSwitchItem(stringResource(R.string.maps), "", map != null, { enabled ->
                show(current.copy(navigation = if (enabled) NavigationParser.demoState(0, context) else null))
            }, 1, 3, Symbols.Layers)
            SegmentedSwitchItem(stringResource(R.string.charging), "", current.charging != null, { enabled ->
                show(current.copy(charging = if (enabled) ChargingBanner(watts = 18.4) else null))
            }, 2, 3, Symbols.Bolt)
        }

        if (map != null) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsHeading(stringResource(R.string.travel_mode))
                    val routes = listOf(stringResource(R.string.walking), stringResource(R.string.train), stringResource(R.string.bullet_train), stringResource(R.string.driving), stringResource(R.string.flight))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        routes.forEachIndexed { index, label ->
                            val selected = index == map.demoVariant ||
                                (index == 3 && map.demoVariant == 5) || (index == 1 && map.demoVariant == 6)
                            FilterChip(
                                selected = selected,
                                onClick = { show(current.copy(navigation = NavigationParser.demoState(index, context))) },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                    when (map.demoVariant) {
                        3, 5 -> {
                            val roadVariant = if (map.demoVariant == 3) 5 else 3
                            TextButton(
                                onClick = { show(current.copy(navigation = NavigationParser.demoState(roadVariant, context))) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(if (roadVariant == 5) stringResource(R.string.show_prefectural_sign) else stringResource(R.string.show_national_sign)) }
                        }
                        1, 6 -> {
                            val trainVariant = if (map.demoVariant == 1) 6 else 1
                            TextButton(
                                onClick = { show(current.copy(navigation = NavigationParser.demoState(trainVariant, context))) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(if (trainVariant == 6) stringResource(R.string.show_subway) else stringResource(R.string.show_yamanote)) }
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsHeading(stringResource(R.string.clock_and_call), Modifier.padding(bottom = 5.dp))
            ClockKind.entries.forEachIndexed { index, kind ->
                SegmentedSwitchItem(stringResource(kind.labelRes), "", current.clocks.any { it.kind == kind }, { enabled ->
                    val clocks = current.clocks.filterNot { it.kind == kind }
                    show(current.copy(clocks = if (enabled) clocks + ClockActivity.sample(kind) else clocks))
                }, index, ClockKind.entries.size + 1, if (kind == ClockKind.Timer) Symbols.Bolt else Symbols.GraphicEq)
            }
            val callLabel = when (current.call?.phase) {
                CallPhase.Ringing -> stringResource(R.string.end_incoming_call_preview)
                CallPhase.Ongoing -> stringResource(R.string.end_remote_call_preview)
                else -> stringResource(R.string.test_calls)
            }
            SegmentedActionItem(
                callLabel, "", null, false,
                onClick = {
                    val call = current.call
                    val now = android.os.SystemClock.elapsedRealtime()
                    val next = when (call?.phase) {
                        CallPhase.Ringing, CallPhase.Ongoing -> call.finish(now, outsideIsland = true)
                        else -> CallActivity.sample(now)
                    }
                    show(current.copy(call = next, charging = current.charging.takeUnless { next.phase == CallPhase.Ringing }))
                },
                index = ClockKind.entries.size, count = ClockKind.entries.size + 1, icon = Symbols.Call,
            )
        }
        val timer = current.clocks.firstOrNull { it.kind == ClockKind.Timer }
        if (timer != null && !timer.finished) {
            SegmentedActionItem(
                stringResource(R.string.show_timer_finished), "", null, false,
                onClick = {
                    val finished = timer.copy(running = false, valueMs = 0L, finished = true)
                    show(current.copy(clocks = current.clocks.map { if (it.key == timer.key) finished else it }))
                }, index = 0, count = 1, icon = Symbols.CheckCircle,
            )
        }
    }
}
