package jp.bulud.island

import android.content.*
import android.os.BatteryManager
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Date
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

private object SystemStatusCache {
    var battery: Int = -1
    var charging: Boolean = false
}

@Composable internal fun SystemStatusRow(context: Context, modifier: Modifier = Modifier) {
    var clock by remember { mutableStateOf(DateFormat.getTimeFormat(context).format(Date())) }
    var battery by remember { mutableIntStateOf(SystemStatusCache.battery) }
    var charging by remember { mutableStateOf(SystemStatusCache.charging) }
    LaunchedEffect(context) {
        delay(80)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                clock = DateFormat.getTimeFormat(context).format(Date())
                if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    val nextBattery = if (level >= 0 && scale > 0) (100f * level / scale).toInt().coerceIn(0, 100) else -1
                    val nextCharging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                    SystemStatusCache.battery = nextBattery
                    SystemStatusCache.charging = nextCharging
                    battery = nextBattery
                    charging = nextCharging
                }
            }
        }
        val filter = IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_BATTERY_CHANGED) }
        val sticky = if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED) else context.registerReceiver(receiver, filter)
        sticky?.let { receiver.onReceive(context, it) }
        try {
            awaitCancellation()
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
    val timeDescription = stringResource(R.string.time_description, clock)
    val batteryDescription = if (battery >= 0) {
        if (charging) stringResource(R.string.battery_charging_description, battery)
        else stringResource(R.string.battery_description, battery)
    } else ""
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(clock, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, modifier = Modifier.semantics { contentDescription = timeDescription })
        if (battery >= 0) Text("$battery%${if (charging) " ＋" else ""}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium,
            modifier = Modifier.semantics { contentDescription = batteryDescription })
    }
}
