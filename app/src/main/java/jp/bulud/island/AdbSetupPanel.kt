@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package jp.bulud.island

import androidx.compose.ui.res.stringResource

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
internal fun LocalAdbPanel(duringOnboarding: Boolean = false) {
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
                Text(stringResource(R.string.adb_requires_android_11), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.status_bar_connection), style = MaterialTheme.typography.titleMediumEmphasized)
                StatusPill(
                    text = when {
                        island.statusBarConnected -> stringResource(R.string.connected)
                        state.busy -> stringResource(R.string.connecting)
                        paired -> stringResource(R.string.not_connected)
                        else -> stringResource(R.string.not_paired)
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
                        title = stringResource(R.string.enable_wireless_debugging_automatically),
                        description = stringResource(R.string.wireless_debugging_when_on_wifi),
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
                        SettingsPress(PressKind.FilledTonalButton,
                            onClick = { LocalAdb.disconnectBridge(context) },
                            shapes = ButtonDefaults.shapes(),
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        ) { Text(stringResource(R.string.disconnect_temporarily)) }
                        SettingsPress(PressKind.OutlinedButton,
                            onClick = { confirmUnlink = true },
                            shapes = ButtonDefaults.shapes(),
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        ) { Text(stringResource(R.string.unlink)) }
                    }
                }

                !paired -> {
                    Text(
                        stringResource(R.string.enter_wireless_pairing_code),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SettingsPress(PressKind.Button,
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
                    ) { Text(stringResource(R.string.notify_and_open_settings)) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = pairingPort,
                            onValueChange = { pairingPort = it.filter(Char::isDigit).take(5) },
                            label = { Text(stringResource(R.string.port)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = !state.busy,
                            modifier = Modifier.weight(0.9f),
                        )
                        OutlinedTextField(
                            value = pairingCode,
                            onValueChange = { pairingCode = it.filter(Char::isDigit).take(6) },
                            label = { Text(stringResource(R.string.six_digit_code)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = !state.busy,
                            modifier = Modifier.weight(1.1f),
                        )
                    }
                    val targetPort = pairingPort.toIntOrNull() ?: state.pairingPort
                    SettingsPress(PressKind.FilledTonalButton,
                        onClick = {
                            val entered = pairingCode
                            pairingCode = ""
                            LocalAdb.pair(context, entered, targetPort)
                        },
                        shapes = ButtonDefaults.shapes(),
                        enabled = !state.busy && pairingCode.length == 6 && targetPort in 1..65535,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    ) { Text(stringResource(R.string.pair_and_connect)) }
                }

                else -> {
                    if (!LocalAdb.isWifiConnected(context)) {
                        Text(stringResource(R.string.reconnect_on_wifi), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (wireless == false) {
                        Text(stringResource(R.string.enable_wireless_debugging), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val connectInteraction = remember { MutableInteractionSource() }
                    val settingsInteraction = remember { MutableInteractionSource() }
                    ButtonGroup(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingsPress(PressKind.Button,
                            onClick = { LocalAdb.connect(context, connectionPort.toIntOrNull()) },
                            shapes = ButtonDefaults.shapes(),
                            enabled = !state.busy && (connectionPort.isEmpty() || connectionPort.toIntOrNull() in 1..65535),
                            interactionSource = connectInteraction,
                            modifier = Modifier.weight(1f).animateWidth(connectInteraction).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.start_connection)) }
                        SettingsPress(PressKind.FilledTonalButton,
                            onClick = { AdbSettings.open(context) },
                            shapes = ButtonDefaults.shapes(),
                            interactionSource = settingsInteraction,
                            modifier = Modifier.animateWidth(settingsInteraction).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.open_settings)) }
                    }
                    TextButton(onClick = { showAdvanced = !showAdvanced }, shapes = ButtonDefaults.shapes()) {
                        Text(if (showAdvanced) stringResource(R.string.hide_details) else stringResource(R.string.port_and_repair))
                    }
                    if (showAdvanced) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = connectionPort,
                                onValueChange = { connectionPort = it.filter(Char::isDigit).take(5) },
                                label = { Text(stringResource(R.string.connection_port)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SettingsPress(PressKind.OutlinedButton,
                                onClick = { confirmUnlink = true },
                                shapes = ButtonDefaults.shapes(),
                                enabled = !state.busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.unlink_remove_keys_and_permission)) }
                        }
                    }
                }
            }

            if (paired && (duringOnboarding || showAdvanced)) {
                SegmentedSwitchItem(
                    title = stringResource(R.string.enable_wireless_debugging_automatically),
                    description = stringResource(R.string.enable_wireless_debugging_on_reconnect),
                    checked = autoEnableWireless,
                    onCheckedChange = {
                        autoEnableWireless = it
                        LocalAdb.setAutoEnableWirelessEnabled(context, it)
                    },
                    index = 0,
                    count = 1,
                )
            }

            if (state.busy) {
                LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick = {
                    LocalAdb.cancel(context)
                    context.stopService(Intent(context, LocalAdbService::class.java))
                }) { Text(stringResource(R.string.abort)) }
            }
            val notConnectedText = stringResource(R.string.not_connected)
            val connectedText = stringResource(R.string.connected)
            if (state.errorType.isNotEmpty()) {
                Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else if (!state.busy && state.message.isNotBlank() && state.message != notConnectedText && state.message != connectedText) {
                Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (confirmUnlink) {
        AlertDialog(
            onDismissRequest = { confirmUnlink = false },
            title = { Text(stringResource(R.string.confirm_unlink_adb)) },
            text = { Text(stringResource(R.string.unlink_adb_description)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnlink = false
                    autoEnableWireless = false
                    LocalAdb.unlinkCompletely(context)
                }) { Text(stringResource(R.string.confirm_unlink)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnlink = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
