package jp.bulud.island

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun IslandState.activities() = tools.filter { it.camera != null } + live + tools.filter { it.camera == null }
private fun IslandState.firstActivity() = tools.firstOrNull { it.camera != null } ?: live.firstOrNull() ?: tools.firstOrNull()

@Composable internal fun LiveIcon(state: IslandState, size: Dp) {
    val item = state.firstActivity() ?: return
    Text(item.kind.mark, color = Color(0xFFB3EBD7), fontSize = size.value.sp, maxLines = 1)
}

@Composable internal fun LiveReading(state: IslandState) {
    val item = state.firstActivity() ?: return
    val count = state.live.size + state.tools.size
    val label = stringArrayResource(R.array.live_short)[item.kind.ordinal]
    val text = item.percent?.let { "$it%" } ?: when {
        item.kind in listOf(LiveKind.Sports, LiveKind.Weather) && item.text.length in 1..6 -> item.text
        count > 1 -> "×$count"
        else -> label
    }
    Text(text, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 52.dp))
}

private fun Context.activate(item: LiveItem, error: String) {
    if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
    runCatching {
        when {
            item.camera != null -> getSystemService(CameraManager::class.java).setTorchMode(item.camera, false)
            item.action != null -> item.action.send()
            else -> startActivity(requireNotNull(packageManager.getLaunchIntentForPackage(item.source))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }.onFailure { Toast.makeText(this, error, Toast.LENGTH_SHORT).show() }
}

@Composable internal fun LivePanel(state: IslandState) {
    val ctx = LocalContext.current
    val labels = stringArrayResource(R.array.live_labels)
    val ui = stringArrayResource(R.array.live_ui)
    val activities = remember(state.live, state.tools) { state.activities() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(activities) { item ->
            val name = remember(item.source) {
                val pm = ctx.packageManager
                runCatching { pm.getApplicationLabel(pm.getApplicationInfo(item.source, 0)).toString() }
                    .getOrDefault(item.source)
            }
            Row(Modifier.fillMaxWidth().background(Color(0xFF222627), RoundedCornerShape(20.dp))
                .clickable { ctx.activate(item, ui[7]) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(item.kind.mark, color = Color(0xFFB3EBD7), fontSize = 20.sp)
                Column(Modifier.weight(1f)) {
                    Text(if (item.kind == LiveKind.Shortcut) name else labels[item.kind.ordinal],
                        color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val detail = when (item.kind) {
                        LiveKind.Torch -> ui[6]
                        LiveKind.Shortcut -> ""
                        else -> item.text.ifBlank { name }
                    }
                    if (detail.isNotEmpty()) Text(detail, color = Color.LightGray, fontSize = 12.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    item.percent?.let {
                        LinearProgressIndicator(progress = { it / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 5.dp))
                    }
                }
                Text(item.percent?.let { "$it%" } ?: "›", color = Color.White)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun LiveSettings() {
    val ctx = LocalContext.current
    val prefs = remember(ctx) { ctx.getSharedPreferences("island", 0) }
    val labels = stringArrayResource(R.array.live_labels)
    val ui = stringArrayResource(R.array.live_ui)
    var page by remember { mutableIntStateOf(-1) }
    var revision by remember { mutableIntStateOf(0) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        prefs.edit().putBoolean(LiveKind.Torch.key, granted).apply()
        revision++
    }
    val title = stringResource(R.string.live_island)
    SegmentedActionItem(title, "", null, false, { page = 0 }, 0, 1, Symbols.Layers)
    if (page < 0) return
    ModalBottomSheet(onDismissRequest = { page = -1 },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        key(page) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (page != 0) TextButton(onClick = { page = 0 }) { Text(ui[5]) }
                    SettingsHeading(if (page == 0) title else ui[page])
                }
                Spacer(Modifier.height(12.dp))
                when (page) {
                    0 -> LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp),
                        contentPadding = PaddingValues(bottom = 28.dp)) {
                        item { Text(ui[8], style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 12.dp)) }
                        items(3) { index ->
                            SegmentedActionItem(ui[index + 1], if (index == 2) ui[9] else "", null, false,
                                { page = index + 1 }, index, 3, Symbols.ChevronRight)
                        }
                        item { Spacer(Modifier.height(10.dp)) }
                        val kinds = LiveKind.values().filter { it != LiveKind.Shortcut }
                        items(kinds.size + 1) { index ->
                            val kind = kinds.getOrNull(index)
                            val pref = kind?.key ?: "live_low"
                            val checked = remember(revision, pref) { prefs.getBoolean(pref, false) }
                            SegmentedSwitchItem(if (kind == null) ui[4] else labels[kind.ordinal],
                                if (kind == LiveKind.Torch) ui[10] else "", checked, { enabled ->
                                    if (enabled && kind == LiveKind.Torch &&
                                        ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                                        camera.launch(Manifest.permission.CAMERA)
                                    } else {
                                        prefs.edit().putBoolean(pref, enabled).apply()
                                        revision++
                                    }
                                }, index, kinds.size + 1)
                            if (checked && kind != null && kind.supportsText) {
                                val showText = remember(revision, kind.textKey) { prefs.getBoolean(kind.textKey, false) }
                                SegmentedSwitchItem(stringResource(R.string.live_show_text, labels[kind.ordinal]),
                                    "", showText, { on ->
                                        prefs.edit().putBoolean(kind.textKey, on).apply()
                                        revision++
                                    }, 0, 1)
                            }
                        }
                    }
                    1 -> {
                        val features = IslandFeature.values().filter { it != IslandFeature.Charging }
                        val order = remember(revision) {
                            val names = prefs.getString("tools_order", "").orEmpty().split(",")
                            features.sortedBy { names.indexOf(it.name).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }
                        }
                        LazyColumn {
                            items(order.size) { i ->
                                fun move(to: Int) {
                                    val next = order.toMutableList()
                                    next.add(to, next.removeAt(i))
                                    prefs.edit().putString("tools_order", next.joinToString(",") { it.name }).apply()
                                    revision++
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(order[i].labelRes), Modifier.weight(1f))
                                    IconButton({ move(i - 1) }, enabled = i > 0) { Icon(Symbols.ExpandLess, ui[11]) }
                                    IconButton({ move(i + 1) }, enabled = i < order.lastIndex) { Icon(Symbols.ExpandMore, ui[12]) }
                                }
                            }
                        }
                    }
                    else -> {
                        val pref = if (page == 2) "live_block" else "tools_apps"
                        val selected = remember(revision) { prefs.getStringSet(pref, emptySet()).orEmpty() }
                        val blocking = page == 2
                        val apps by produceState<List<Pair<String, String>>?>(null, ctx, blocking) {
                            value = withContext(Dispatchers.IO) {
                                val pm = ctx.packageManager
                                val candidates = if (blocking) {
                                    val visible = pm.getInstalledApplications(0).associate { it.packageName to it.loadLabel(pm).toString() }
                                    val sources = IslandBus.state.value.live.map { it.source } + selected
                                    (sources.associateWith { it } + visible).toList()
                                } else {
                                    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                                        .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                                }
                                candidates
                                    .filter { it.first != ctx.packageName }.distinctBy { it.first }.sortedBy { it.second }
                            }
                        }
                        if (apps == null) CircularProgressIndicator()
                        val list = apps.orEmpty()
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            items(list.size) { i ->
                                val (pkg, name) = list[i]
                                SegmentedSwitchItem(name, pkg, pkg in selected, { on ->
                                    prefs.edit().putStringSet(pref, if (on) selected + pkg else selected - pkg).apply()
                                    revision++
                                }, i, list.size)
                            }
                        }
                    }
                }
            }
        }
    }
}
