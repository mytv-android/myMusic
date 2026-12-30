package com.github.mytv.music.harness.mcp

import com.github.mytv.music.AppLog
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.harness.HarnessMcpSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

data class McpServerStatus(
    val running: Boolean = false,
    val port: Int = HarnessMcpSettings.DEFAULT_PORT,
    val endpoints: List<String> = emptyList(),
    val error: String = "",
)

/**
 * 跟随 [HarnessMcpSettings] 自动启停 [McpHttpServer] 的应用级控制器。
 */
class McpServerController(
    private val app: MyMusicApp,
    private val scope: CoroutineScope,
) {
    private val _status = MutableStateFlow(McpServerStatus())
    val status: StateFlow<McpServerStatus> = _status.asStateFlow()

    private val lock = Any()
    private var server: McpHttpServer? = null
    private var activePort: Int = -1

    private val executor by lazy {
        HarnessMcpToolExecutor(
            app = app,
            permissionLevelProvider = { app.harnessStore.settings.value.mcp.permissionLevel },
        )
    }

    private val protocol by lazy {
        val version = runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
        }.getOrDefault("1.0")
        McpProtocolHandler(
            serverName = "myMusic",
            serverVersion = version.ifBlank { "1.0" },
            executor = executor,
        )
    }

    fun startObserving() {
        scope.launch(Dispatchers.IO) {
            app.harnessStore.settings
                .map { it.mcp }
                .distinctUntilChanged()
                .collect { settings ->
                    sync(settings)
                }
        }
    }

    fun refreshEndpoints() {
        val current = _status.value
        if (!current.running) return
        _status.value = current.copy(endpoints = discoverEndpoints(current.port))
    }

    private fun sync(settings: HarnessMcpSettings) {
        synchronized(lock) {
            if (!settings.enabled) {
                stopLocked()
                _status.value = McpServerStatus(running = false, port = settings.port)
                return
            }

            if (server != null && activePort == settings.port) {
                _status.value = McpServerStatus(
                    running = true,
                    port = settings.port,
                    endpoints = discoverEndpoints(settings.port),
                )
                return
            }

            stopLocked()
            runCatching {
                app.harnessStore.ensureMcpToken()
                val next = McpHttpServer(
                    bindHost = null,
                    port = settings.port,
                    tokenProvider = { app.harnessStore.mcpToken() },
                    handler = protocol,
                )
                next.start(SOCKET_TIMEOUT_MS, true)
                val actualPort = next.listeningPort
                server = next
                activePort = actualPort
                val urls = discoverEndpoints(actualPort)
                _status.value = McpServerStatus(running = true, port = actualPort, endpoints = urls)
                AppLog.i(TAG, "MCP 服务已启动 port=$actualPort endpoints=${urls.size}")
            }.onFailure { error ->
                stopLocked()
                val msg = error.message?.takeIf { it.isNotBlank() } ?: "启动失败"
                _status.value = McpServerStatus(running = false, port = settings.port, error = msg)
                AppLog.w(TAG, "MCP 服务启动失败 port=${settings.port}: $msg")
            }
        }
    }

    private fun stopLocked() {
        runCatching { server?.stop() }
        server = null
        activePort = -1
    }

    private fun discoverEndpoints(port: Int): List<String> = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
        val urls = LinkedHashSet<String>()
        for (net in Collections.list(interfaces)) {
            if (!net.isUp || net.isLoopback) continue
            for (addr in Collections.list(net.inetAddresses)) {
                if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                val ip = addr.hostAddress ?: continue
                if (McpHttpServer.isTrustedLanAddress(ip)) {
                    urls += "http://$ip:$port${McpHttpServer.MCP_PATH}"
                }
            }
        }
        urls.toList()
    }.getOrDefault(emptyList())

    companion object {
        private const val TAG = "McpServer"
        private const val SOCKET_TIMEOUT_MS = 20_000
    }
}
