package jp.bulud.island

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbPairingRequiredException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.ConnectException
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class LocalAdbState(
    val busy: Boolean = false,
    val pairingPort: Int? = null,
    val message: String = "未接続",
    val errorType: String = "",
    val paired: Boolean = false,
    val complete: Boolean = false,
)

/** Simple on-device wireless ADB client for launching the status-bar bridge. */
internal object LocalAdb {
    private const val AutoEnableWirelessPreference = "adb_auto_enable_wireless"
    private const val DisconnectedPreference = "adb_manually_disconnected"
    private val mutable = MutableStateFlow(LocalAdbState())
    val state = mutable.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val operation = Mutex()
    private var pairingDiscovery: LocalAdbDiscovery? = null
    private var manager: Manager? = null
    private var activeJob: Job? = null
    private var autoConnectJob: Job? = null
    @Volatile private var lastAutoConnectAt = 0L
    @Volatile var identityReady = false
        private set

    private class Manager(context: Context) : AbsAdbConnectionManager() {
        private val identity = AdbIdentity(File(context.noBackupFilesDir, "adb"))
        init {
            setApi(Build.VERSION.SDK_INT)
            setHostAddress("127.0.0.1")
            setTimeout(12, TimeUnit.SECONDS)
        }
        override fun getPrivateKey() = identity.key
        override fun getCertificate() = identity.certificate
        override fun getDeviceName() = "Island Expressive"
    }

    private fun manager(context: Context): Manager =
        manager ?: Manager(context.applicationContext).also { manager = it }

    fun prepare(context: Context) {
        scope.launch {
            operation.withLock {
                try {
                    manager(context)
                    org.conscrypt.Conscrypt.checkAvailability()
                    identityReady = true
                } catch (e: Exception) {
                    initializationFailed(e)
                } catch (e: LinkageError) {
                    initializationFailed(e)
                }
            }
        }
    }

    private fun initializationFailed(e: Throwable) {
        val names = generateSequence(e) { it.cause }.map { it.javaClass.simpleName }.joinToString("/")
        mutable.value = mutable.value.copy(
            errorType = names,
            message = "ペアリングの準備に失敗しました。アプリを再起動してください",
        )
    }

    fun isPaired(context: Context): Boolean =
        mutable.value.paired || context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean("adb_paired", false)

    fun hasWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun isAutoEnableWirelessEnabled(context: Context): Boolean =
        context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean(AutoEnableWirelessPreference, false)

    fun setAutoEnableWirelessEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences("island", Context.MODE_PRIVATE)
            .edit().putBoolean(AutoEnableWirelessPreference, enabled).apply()
    }

    private fun isManuallyDisconnected(context: Context): Boolean =
        context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean(DisconnectedPreference, false)

    private fun setManuallyDisconnected(context: Context, disconnected: Boolean) {
        context.getSharedPreferences("island", Context.MODE_PRIVATE)
            .edit().putBoolean(DisconnectedPreference, disconnected).apply()
    }

    private fun setPaired(context: Context, paired: Boolean) {
        context.getSharedPreferences("island", Context.MODE_PRIVATE).edit().putBoolean("adb_paired", paired).apply()
        mutable.value = mutable.value.copy(paired = paired)
    }

    /** Temporary disconnect: stops the bridge and restores the status bar while keeping pairing & keys for easy reconnect. */
    fun disconnectBridge(context: Context) {
        val appContext = context.applicationContext
        cancel()
        setManuallyDisconnected(appContext, true)
        scope.launch {
            operation.withLock {
                StatusBarControl.shutdownBridge(appContext, revokePermission = false)
                StatusBarControl.restore(appContext)
                mutable.value = LocalAdbState(
                    paired = isPaired(appContext),
                    message = "一時的に切断しました（再接続できます）",
                )
            }
        }
    }

    /** Full unlink: stops the bridge, revokes WRITE_SECURE_SETTINGS when possible, removes ADB keys, and clears opt-in prefs. */
    fun unlinkCompletely(context: Context) {
        val appContext = context.applicationContext
        stopDiscovery()
        activeJob?.cancel()
        activeJob = null
        autoConnectJob?.cancel()
        autoConnectJob = null
        setAutoEnableWirelessEnabled(appContext, false)
        setManuallyDisconnected(appContext, false)
        mutable.value = mutable.value.copy(busy = true, message = "ADB連携を完全に解除中…", errorType = "")
        scope.launch {
            operation.withLock {
                StatusBarControl.restore(appContext)
                val (_, revokedViaBridge) = StatusBarControl.shutdownBridge(appContext, revokePermission = true)
                StatusBarControl.restore(appContext)
                runCatching { manager?.disconnect() }
                manager = null
                identityReady = false
                AdbIdentity.clear(File(appContext.noBackupFilesDir, "adb"))
                setPaired(appContext, false)
                val stillHasSecure = !revokedViaBridge && hasWriteSecureSettings(appContext)
                mutable.value = LocalAdbState(
                    paired = false,
                    message = if (stillHasSecure) {
                        "鍵を削除しました。ブリッジ未接続のため、WRITE_SECURE_SETTINGSは開発者オプションの「USBデバッグの承認を取り消す」または再接続後に取り消せます"
                    } else {
                        "ADB連携と認証鍵・権限をすべて解除しました"
                    },
                )
            }
        }
    }

    fun resetPairing(context: Context) = unlinkCompletely(context)

    fun isWifiConnected(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        return cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    fun wirelessEnabled(context: Context): Boolean? = runCatching {
        Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) != 0
    }.getOrNull()

    fun enableWirelessDebuggingIfPermitted(context: Context): Boolean {
        if (!isAutoEnableWirelessEnabled(context)) return false
        if (wirelessEnabled(context) == true) return true
        if (!hasWriteSecureSettings(context)) {
            return false
        }
        val devOn = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0
        }.getOrDefault(false)
        if (!devOn || !isWifiConnected(context)) return false
        return runCatching {
            Settings.Global.putInt(context.contentResolver, "adb_wifi_enabled", 1)
            wirelessEnabled(context) == true
        }.getOrDefault(false)
    }

    fun discoverPairing(context: Context) {
        if (pairingDiscovery != null) return
        mutable.value = LocalAdbState(
            paired = isPaired(context),
            message = "設定で「ペア設定コードによるデバイスのペア設定」を開いてください",
        )
        pairingDiscovery = LocalAdbDiscovery(
            context,
            pairing = true,
            found = { port ->
                mutable.value = mutable.value.copy(
                    pairingPort = port,
                    message = "ポート $port を検出しました。6桁のコードを入力してください",
                    errorType = "",
                )
            },
            failed = { error ->
                mutable.value = mutable.value.copy(
                    errorType = "NSD:$error",
                    message = "設定に表示されたポートと6桁のコードを入力してください",
                )
            },
        )
    }

    fun stopDiscovery() {
        pairingDiscovery?.close()
        pairingDiscovery = null
    }

    fun invalidReply() {
        mutable.value = mutable.value.copy(message = "「37123 012345」のようにポートと6桁のコードを入力してください")
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
        mutable.value = mutable.value.copy(busy = false, message = "中止しました")
        scope.launch { runCatching { manager?.disconnect() } }
    }

    fun pair(context: Context, code: String, explicitPort: Int? = null, finished: (Boolean) -> Unit = {}) {
        val port = explicitPort ?: mutable.value.pairingPort
        if (!code.matches(Regex("[0-9]{6}")) || port !in 1..65535) {
            mutable.value = mutable.value.copy(message = "6桁のコードとペア設定用ポートを確認してください")
            finished(false)
            return
        }
        runOperation(context, "ペアリング中…", finished) {
            setManuallyDisconnected(context, false)
            check(manager(context).pair("127.0.0.1", port!!, code)) { "コードを確認してやり直してください" }
            currentCoroutineContext().ensureActive()
            setPaired(context, true)
            stopDiscovery()
            mutable.value = mutable.value.copy(paired = true, message = "ペアリング完了。連携を開始中…")
            startBridge(context, null)
        }
    }

    fun connect(context: Context, port: Int? = null) {
        setManuallyDisconnected(context, false)
        mutable.value = mutable.value.copy(paired = isPaired(context))
        enableWirelessDebuggingIfPermitted(context)
        val waitingForWireless = wirelessEnabled(context) == false
        val initialMessage = if (waitingForWireless) "設定でワイヤレス デバッグをオンにしてください" else "端末内ADBに接続中…"
        runOperation(context, initialMessage) {
            startBridge(context, port, if (waitingForWireless) 45000 else 12000)
        }
    }

    fun autoConnect(context: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val appContext = context.applicationContext
        if (!isPaired(appContext) || isManuallyDisconnected(appContext) || StatusBarControl.hasStatusBarSyncBridge) return
        if (mutable.value.busy || operation.isLocked || autoConnectJob?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastAutoConnectAt < 10_000L) return
        lastAutoConnectAt = now
        autoConnectJob = scope.launch {
            if (!isWifiConnected(appContext)) return@launch
            val wasWirelessOn = wirelessEnabled(appContext) == true
            enableWirelessDebuggingIfPermitted(appContext)
            if (wirelessEnabled(appContext) == false) return@launch
            if (!wasWirelessOn) delay(700)
            operation.withLock {
                if (StatusBarControl.hasStatusBarSyncBridge) return@withLock
                mutable.value = mutable.value.copy(busy = true, paired = true, message = "自動接続中…", errorType = "", complete = false)
                try {
                    startBridge(appContext, null, 12000)
                    mutable.value = mutable.value.copy(busy = false, pairingPort = null, message = "連携中", complete = true)
                } catch (e: CancellationException) {
                    mutable.value = mutable.value.copy(busy = false)
                    throw e
                } catch (_: AdbPairingRequiredException) {
                    setPaired(appContext, false)
                    mutable.value = mutable.value.copy(busy = false, errorType = "AdbPairingRequiredException", message = "再ペアリングが必要です")
                } catch (_: Exception) {
                    mutable.value = mutable.value.copy(busy = false, errorType = "", message = "未接続")
                } catch (e: LinkageError) {
                    initializationFailed(e)
                    mutable.value = mutable.value.copy(busy = false)
                } finally {
                    runCatching { manager?.disconnect() }
                }
            }
        }
    }

    private fun runOperation(
        context: Context,
        message: String,
        finished: (Boolean) -> Unit = {},
        block: suspend () -> Unit,
    ) {
        if (mutable.value.busy) return
        mutable.value = mutable.value.copy(busy = true, message = message, errorType = "", complete = false)
        activeJob = scope.launch {
            operation.withLock {
                val success = try {
                    block()
                    mutable.value = mutable.value.copy(busy = false, pairingPort = null, message = "連携中", complete = true)
                    true
                } catch (_: TimeoutCancellationException) {
                    mutable.value = mutable.value.copy(
                        busy = false,
                        errorType = "AdbTimeout",
                        message = "接続がタイムアウトしました。ワイヤレス デバッグとポートを確認してください",
                    )
                    false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is AdbPairingRequiredException) setPaired(context, false)
                    mutable.value = mutable.value.copy(
                        busy = false,
                        errorType = generateSequence<Throwable>(e) { it.cause }.map { it.javaClass.simpleName }.joinToString("/"),
                        message = when (e) {
                            is ConnectException -> "ワイヤレス デバッグをオンにして接続用ポートを確認してください"
                            is AdbPairingRequiredException -> "先にペアリングしてください"
                            else -> if (mutable.value.paired) "接続できませんでした。ポート指定や再ペアリングをお試しください" else "ペアリングできませんでした。新しいコードを確認してください"
                        },
                    )
                    false
                } catch (e: LinkageError) {
                    initializationFailed(e)
                    mutable.value = mutable.value.copy(busy = false)
                    false
                } finally {
                    runCatching { manager?.disconnect() }
                }
                withContext(Dispatchers.Main) { finished(success) }
            }
        }
    }

    private suspend fun startBridge(context: Context, port: Int?, discoveryTimeout: Long = 12000) {
        currentCoroutineContext().ensureActive()
        val connection = manager(context)
        if (!connection.isConnected) {
            val targetPort = if (port != null) {
                require(port in 1..65535)
                port
            } else {
                mutable.value = mutable.value.copy(
                    message = if (discoveryTimeout > 12000) "設定でワイヤレス デバッグをオンにしてください" else "接続先を検出中…",
                )
                val detected = CompletableDeferred<Int>()
                val discovery = LocalAdbDiscovery(context, pairing = false, found = { detected.complete(it) })
                try {
                    withTimeout(discoveryTimeout) { detected.await() }
                } finally {
                    discovery.close()
                }
            }
            mutable.value = mutable.value.copy(message = "端末内ADBを認証中…")
            withTimeout(15000) { runInterruptible { check(connection.connect("127.0.0.1", targetPort)) } }
        }
        currentCoroutineContext().ensureActive()
        mutable.value = mutable.value.copy(message = "ADBを確認中…")
        check(shell(connection, "id -u").trim() == "2000") { "同じ端末のADBではありません" }
        if (!StatusBarControl.hasStatusBarSyncBridge) {
            mutable.value = mutable.value.copy(message = "ブリッジを起動中…")
            val uid = Process.myUid()
            val processes = shell(
                connection,
                "ps -A -o PID,ARGS | awk '\$2 == \"app_process\" && \$3 == \"/system/bin\" && \$4 == \"jp.bulud.island.bridge.StatusBarBridge\" && \$5 == $uid { print }'",
            )
            val pattern = Regex("^\\s*(\\d+)\\s+app_process /system/bin jp\\.bulud\\.island\\.bridge\\.StatusBarBridge $uid\\s*$")
            for (line in processes.lineSequence()) {
                pattern.matchEntire(line)?.let { shell(connection, "kill ${it.groupValues[1]}") }
            }
            val bytes = context.assets.open("island-statusbar.jar").use { it.readBytes() }
            currentCoroutineContext().ensureActive()
            val result = shell(connection, AdbBootstrap.script(bytes, uid))
            check(result.contains("ISLAND_BRIDGE_STARTED")) { "連携の起動を確認できませんでした" }
        }
        repeat(40) {
            if (StatusBarControl.hasStatusBarSyncBridge) return
            delay(100)
        }
        error("ブリッジが応答しませんでした")
    }

    private suspend fun shell(manager: Manager, command: String): String = withTimeout(10000) {
        runInterruptible {
            val marker = "ISLAND_DONE_" + UUID.randomUUID().toString().replace("-", "")
            val framed = "(\n$command\n)\nisland_exit=$?\nprintf '\\n$marker:%s\\n' \"\$island_exit\"\n"
            manager.openStream("shell:$framed").use { stream ->
                stream.openInputStream().bufferedReader().use { reader ->
                    val result = StringBuilder()
                    val buffer = CharArray(1024)
                    while (true) {
                        val n = try {
                            reader.read(buffer)
                        } catch (e: java.io.IOException) {
                            if (stream.isClosed) -1 else throw e
                        }
                        if (n < 0) error("ADBの応答が途中で終了しました")
                        check(result.length + n <= 16384)
                        result.append(buffer, 0, n)
                        val completed = Regex("\\r?\\n$marker:([0-9]+)\\r?\\n").find(result)
                        if (completed != null) {
                            check(completed.groupValues[1] == "0") { "ADBコマンドが失敗しました" }
                            return@runInterruptible result.substring(0, completed.range.first)
                        }
                    }
                }
            }
            error("ADBの応答がありません")
        }
    }
}

internal object AdbBootstrap {
    fun script(payload: ByteArray, uid: Int): String {
        require(uid >= 10000 && payload.isNotEmpty() && payload.size <= 65536)
        val base64 = Base64.getEncoder().encodeToString(payload)
        return """
            set -e
            umask 077
            base64 -d > /data/local/tmp/island-statusbar.jar <<'ISLAND_PAYLOAD'
            $base64
            ISLAND_PAYLOAD
            pm grant jp.bulud.island android.permission.WRITE_SECURE_SETTINGS
            CLASSPATH=/data/local/tmp/island-statusbar.jar setsid nohup app_process /system/bin jp.bulud.island.bridge.StatusBarBridge $uid >/data/local/tmp/island-statusbar.log 2>&1 </dev/null &
            echo ISLAND_BRIDGE_STARTED
        """.trimIndent()
    }
}
