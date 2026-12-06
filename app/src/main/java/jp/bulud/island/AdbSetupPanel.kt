@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package jp.bulud.island

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

internal object AdbSettings {
    fun open(context: Context) {
        LocalAdb.enableWirelessDebuggingIfPermitted(context)
        runCatching {
            context.startActivity(Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(":settings:fragment_args_key", "toggle_adb_wireless"),
                )
            }.onFailure {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

@Composable
internal fun LocalAdbPanel() {
    val context = LocalContext.current
    val state by LocalAdb.state.collectAsState()
    val island by IslandBus.state.collectAsState()
    val paired = state.paired || LocalAdb.isPaired(context)
    var showAdvanced by remember { mutableStateOf(false) }
    var pairingPort by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var connectionPort by remember { mutableStateOf("") }
    var wireless by remember { mutableStateOf(LocalAdb.wirelessEnabled(context)) }
    var autoEnableWireless by remember { mutableStateOf(LocalAdb.isAutoEnableWirelessEnabled(context)) }
    var confirmUnlink by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(state.pairingPort) {
        val detected = state.pairingPort
        if (detected != null && pairingPort.isEmpty()) {
            pairingPort = detected.toString()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (paired) LocalAdb.enableWirelessDebuggingIfPermitted(context)
                wireless = LocalAdb.wirelessEnabled(context)
                if (paired && !island.statusBarConnected) LocalAdb.autoConnect(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun startNotificationPairing() {
        LocalAdb.prepare(context)
        context.startForegroundService(Intent(context, LocalAdbService::class.java))
        AdbSettings.open(context)
    }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startNotificationPairing() else AdbSettings.open(context)
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (Build.VERSION.SDK_INT < 30) {
                Text("端末内ADBにはAndroid 11以降が必要です。", style = MaterialTheme.typography.bodyMedium)
                return@Column
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("ステータスバー連携", style = MaterialTheme.typography.titleMediumEmphasized)
                StatusPill(
                    text = when {
                        island.statusBarConnected -> "連携中"
                        state.busy -> "接続中"
                        paired -> "未接続"
                        else -> "未ペアリング"
                    },
                    active = island.statusBarConnected,
                )
            }

            if (state.busy) {
                Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            when {
                island.statusBarConnected -> {
                    SegmentedSwitchItem(
                        title = "ワイヤレスデバッグを自動でオンにする",
                        description = "Wi-Fi接続中に自動で再連携するため、ワイヤレスデバッグを自動で有効化します",
                        checked = autoEnableWireless,
                        onCheckedChange = {
                            autoEnableWireless = it
                            LocalAdb.setAutoEnableWirelessEnabled(context, it)
                        },
                        index = 0,
                        count = 1,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { LocalAdb.disconnectBridge(context) },
                            shapes = ButtonDefaults.shapes(),
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        ) { Text("一時的に切断") }
                        OutlinedButton(
                            onClick = { confirmUnlink = true },
                            shapes = ButtonDefaults.shapes(),
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        ) { Text("連携を完全解除") }
                    }
                }

                !paired -> {
                    Text(
                        "ワイヤレスデバッグのペア設定コードを入力",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= 33 &&
                                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                startNotificationPairing()
                            }
                        },
                        shapes = ButtonDefaults.shapes(),
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("通知を出して設定を開く") }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = pairingPort,
                            onValueChange = { pairingPort = it.filter(Char::isDigit).take(5) },
                            label = { Text("ポート") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = !state.busy,
                            modifier = Modifier.weight(0.9f),
                        )
                        OutlinedTextField(
                            value = pairingCode,
                            onValueChange = { pairingCode = it.filter(Char::isDigit).take(6) },
                            label = { Text("6桁コード") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = !state.busy,
                            modifier = Modifier.weight(1.1f),
                        )
                    }
                    val targetPort = pairingPort.toIntOrNull() ?: state.pairingPort
                    FilledTonalButton(
                        onClick = {
                            val entered = pairingCode
                            pairingCode = ""
                            LocalAdb.pair(context, entered, targetPort)
                        },
                        shapes = ButtonDefaults.shapes(),
                        enabled = !state.busy && pairingCode.length == 6 && targetPort in 1..65535,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    ) { Text("ペアリングして連携") }
                }

                else -> {
                    if (!LocalAdb.isWifiConnected(context)) {
                        Text("Wi-Fi接続時に自動再連携", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (wireless == false) {
                        Text("ワイヤレスデバッグを有効にしてください", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val connectInteraction = remember { MutableInteractionSource() }
                    val settingsInteraction = remember { MutableInteractionSource() }
                    ButtonGroup(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { LocalAdb.connect(context, connectionPort.toIntOrNull()) },
                            shapes = ButtonDefaults.shapes(),
                            enabled = !state.busy && (connectionPort.isEmpty() || connectionPort.toIntOrNull() in 1..65535),
                            interactionSource = connectInteraction,
                            modifier = Modifier.weight(1f).animateWidth(connectInteraction).heightIn(min = 48.dp),
                        ) { Text("連携を開始") }
                        FilledTonalButton(
                            onClick = { AdbSettings.open(context) },
                            shapes = ButtonDefaults.shapes(),
                            interactionSource = settingsInteraction,
                            modifier = Modifier.animateWidth(settingsInteraction).heightIn(min = 48.dp),
                        ) { Text("設定を開く") }
                    }
                    TextButton(onClick = { showAdvanced = !showAdvanced }, shapes = ButtonDefaults.shapes()) {
                        Text(if (showAdvanced) "詳細を閉じる" else "ポート指定・再ペアリング")
                    }
                    if (showAdvanced) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SegmentedSwitchItem(
                                title = "ワイヤレスデバッグを自動でオンにする",
                                description = "明示的にオンにした場合のみ、再接続時に自動で有効化します",
                                checked = autoEnableWireless,
                                onCheckedChange = {
                                    autoEnableWireless = it
                                    LocalAdb.setAutoEnableWirelessEnabled(context, it)
                                },
                                index = 0,
                                count = 1,
                            )
                            OutlinedTextField(
                                value = connectionPort,
                                onValueChange = { connectionPort = it.filter(Char::isDigit).take(5) },
                                label = { Text("接続用ポート（空欄で自動検出）") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedButton(
                                onClick = { confirmUnlink = true },
                                shapes = ButtonDefaults.shapes(),
                                enabled = !state.busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("連携を完全に解除（鍵と権限を削除）") }
                        }
                    }
                }
            }

            if (state.busy) {
                LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick = {
                    LocalAdb.cancel()
                    context.stopService(Intent(context, LocalAdbService::class.java))
                }) { Text("中止") }
            }
            if (state.errorType.isNotEmpty()) {
                Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else if (!state.busy && state.message.isNotBlank() && state.message != "未接続" && state.message != "連携中") {
                Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (confirmUnlink) {
        AlertDialog(
            onDismissRequest = { confirmUnlink = false },
            title = { Text("ADB連携を完全に解除しますか？") },
            text = { Text("ステータスバーを復元し、ADBブリッジを停止して認証鍵とWRITE_SECURE_SETTINGS権限を削除します。次回利用時は再ペアリングが必要です。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnlink = false
                    autoEnableWireless = false
                    LocalAdb.unlinkCompletely(context)
                }) { Text("完全に解除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnlink = false }) { Text("キャンセル") }
            },
        )
    }
}
