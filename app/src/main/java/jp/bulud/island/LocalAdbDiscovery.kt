package jp.bulud.island

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.net.InetAddress
import java.net.NetworkInterface
import java.io.Closeable

/** DNS-SD discovery with modern multi-address updates and same-device filtering. */
internal class LocalAdbDiscovery(context: Context, private val pairing: Boolean, private val found: (Int) -> Unit, private val failed: (Int) -> Unit = {}) : Closeable {
    private val application = context.applicationContext
    private val nsd = application.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var closed = false
    private var started = false
    private val callbacks = mutableListOf<NsdManager.ServiceInfoCallback>()
    private val type = if (pairing) "_adb-tls-pairing._tcp." else "_adb-tls-connect._tcp."
    private val discovery = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(type: String) { main.post { started = true; if (closed) stop() } }
        override fun onDiscoveryStopped(type: String) { started = false }
        override fun onStartDiscoveryFailed(type: String, error: Int) { if (!closed) failed(error) }
        override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        override fun onServiceFound(info: NsdServiceInfo) { main.post { if (!closed) resolve(info) } }
        override fun onServiceLost(info: NsdServiceInfo) = Unit
    }
    init { main.post { if (!closed) runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, discovery) }.onFailure { failed(-1) } } }
    private fun resolve(info: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= 34) {
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(error: Int) { if (!closed) failed(error) }
                override fun onServiceInfoCallbackUnregistered() = Unit
                override fun onServiceLost() = Unit
                override fun onServiceUpdated(value: NsdServiceInfo) { accept(value.hostAddresses, value.port) }
            }
            callbacks += callback
            runCatching { nsd.registerServiceInfoCallback(info, application.mainExecutor, callback) }.onFailure { failed(-2) }
        } else {
            @Suppress("DEPRECATION")
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(value: NsdServiceInfo, error: Int) { if (!closed) failed(error) }
                @Suppress("DEPRECATION")
                override fun onServiceResolved(value: NsdServiceInfo) { accept(listOfNotNull(value.host), value.port) }
            })
        }
    }
    private fun accept(addresses: List<InetAddress>, port: Int) {
        if (closed || port !in 1..65535) return
        val own = runCatching { NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() } }.getOrDefault(emptyList())
        if (addresses.any { host -> host.isLoopbackAddress || own.any { it.address.contentEquals(host.address) } }) found(port)
    }
    private fun stop() {
        if (started) { runCatching { nsd.stopServiceDiscovery(discovery) }; started = false }
        if (Build.VERSION.SDK_INT >= 34) callbacks.forEach { runCatching { nsd.unregisterServiceInfoCallback(it) } }
        callbacks.clear()
    }
    override fun close() { closed = true; main.post { stop() } }
}

internal data class PairingReply(val port: Int, val code: String)
internal fun parsePairingReply(reply: String, detectedPort: Int?): PairingReply? {
    val value = reply.trim()
    if (value.matches(Regex("[0-9]{6}")) && detectedPort in 1..65535) return PairingReply(detectedPort!!, value)
    val match = Regex("([0-9]{1,5})[\\s,:]+([0-9]{6})").matchEntire(value) ?: return null
    val port = match.groupValues[1].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    return PairingReply(port, match.groupValues[2])
}
