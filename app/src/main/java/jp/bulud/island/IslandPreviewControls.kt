@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun IslandPreviewControls(active: IslandPreview?, onPreview: (IslandPreview?) -> Unit) {
    val current = active ?: IslandPreview()
    val map = current.navigation
    fun show(preview: IslandPreview) = onPreview(preview.activeOrNull())

    Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsHeading("コンパクト表示", Modifier.padding(bottom = 5.dp))
            SegmentedSwitchItem("音楽", "", current.music != null, { enabled ->
                show(current.copy(music = if (enabled) IslandPreview.Music() else null))
            }, 0, 3, Symbols.MusicNote)
            SegmentedSwitchItem("マップ", "", map != null, { enabled ->
                show(current.copy(navigation = if (enabled) NavigationParser.demoState() else null))
            }, 1, 3, Symbols.Layers)
            SegmentedSwitchItem("充電", "", current.charging != null, { enabled ->
                show(current.copy(charging = if (enabled) ChargingBanner(watts = 18.4) else null))
            }, 2, 3, Symbols.Bolt)
        }

        if (map != null) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsHeading("マップの移動手段")
                    val routes = listOf("徒歩", "電車", "新幹線", "車", "飛行機")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        routes.forEachIndexed { index, label ->
                            val selected = index == map.demoVariant ||
                                (index == 3 && map.demoVariant == 5) || (index == 1 && map.demoVariant == 6)
                            FilterChip(
                                selected = selected,
                                onClick = { show(current.copy(navigation = NavigationParser.demoState(index))) },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                    when (map.demoVariant) {
                        3, 5 -> {
                            val roadVariant = if (map.demoVariant == 3) 5 else 3
                            TextButton(
                                onClick = { show(current.copy(navigation = NavigationParser.demoState(roadVariant))) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(if (roadVariant == 5) "県道の標識を表示" else "国道の標識を表示") }
                        }
                        1, 6 -> {
                            val trainVariant = if (map.demoVariant == 1) 6 else 1
                            TextButton(
                                onClick = { show(current.copy(navigation = NavigationParser.demoState(trainVariant))) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(if (trainVariant == 6) "地下鉄を表示" else "山手線を表示") }
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsHeading("時計と通話", Modifier.padding(bottom = 5.dp))
            ClockKind.entries.forEachIndexed { index, kind ->
                SegmentedSwitchItem(kind.label, "", current.clocks.any { it.kind == kind }, { enabled ->
                    val clocks = current.clocks.filterNot { it.kind == kind }
                    show(current.copy(clocks = if (enabled) clocks + ClockActivity.sample(kind) else clocks))
                }, index, ClockKind.entries.size + 1, if (kind == ClockKind.Timer) Symbols.Bolt else Symbols.GraphicEq)
            }
            val callLabel = when (current.call?.phase) {
                CallPhase.Ringing -> "応答せず着信終了"
                CallPhase.Ongoing -> "相手側から通話終了"
                else -> "着信・通話をテスト"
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
                "タイマー終了時を表示", "", null, false,
                onClick = {
                    val finished = timer.copy(running = false, valueMs = 0L, finished = true)
                    show(current.copy(clocks = current.clocks.map { if (it.key == timer.key) finished else it }))
                }, index = 0, count = 1, icon = Symbols.CheckCircle,
            )
        }
    }
}
