package com.alinux.pro

import android.app.Application
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alinux.pro.core.ChrootRuntime
import com.alinux.pro.core.HarnessWebServer
import com.alinux.pro.core.McpServer
import com.alinux.pro.core.RootShell
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

private const val PREFS = "alinux-pro"
private const val TOKEN_KEY = "mcp-token"
private const val DEFAULT_HARNESS_URL = "https://github.com/deepseek-ai/deepseek-harness/archive/refs/heads/master.tar.gz"

enum class AppTab(val title: String) { OVERVIEW("概览"), TERMINAL("终端"), HARNESS("Harness"), MCP("MCP") }

data class LogLine(val value: String, val error: Boolean = false)

data class AppUiState(
  val tab: AppTab = AppTab.OVERVIEW,
  val runtime: ChrootRuntime.Status = ChrootRuntime.Status(),
  val terminalInput: String = "",
  val terminalLines: List<LogLine> = listOf(LogLine("ALinux-Pro terminal · root/chroot backend")),
  val harnessUrl: String = DEFAULT_HARNESS_URL,
  val mesaUrl: String = ChrootRuntime.DEFAULT_MESA_BUNDLE,
  val deployBusy: Boolean = false,
  val deployMessage: String = "等待部署。请先准备 rootfs。",
  val mcpToken: String = "",
  val mcpRunning: Boolean = false,
  val webRunning: Boolean = false
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
  private val rootShell = RootShell()
  private val runtime = ChrootRuntime(application, rootShell)
  private val prefs = application.getSharedPreferences(PREFS, Application.MODE_PRIVATE)
  private val _state = MutableStateFlow(AppUiState(mcpToken = loadToken()))
  val state: StateFlow<AppUiState> = _state.asStateFlow()
  private val webServer = HarnessWebServer { statusText() }
  private var mcpServer = createMcp(_state.value.mcpToken)

  init {
    webServer.start()
    mcpServer.start()
    _state.update { it.copy(mcpRunning = mcpServer.running, webRunning = webServer.running) }
    refresh()
  }

  fun selectTab(tab: AppTab) { _state.update { it.copy(tab = tab) } }
  fun setTerminalInput(value: String) { _state.update { it.copy(terminalInput = value) } }
  fun setHarnessUrl(value: String) { _state.update { it.copy(harnessUrl = value) } }
  fun setMesaUrl(value: String) { _state.update { it.copy(mesaUrl = value) } }

  fun refresh() {
    viewModelScope.launch {
      val status = runtime.inspect()
      _state.update { it.copy(runtime = status, mcpRunning = mcpServer.running, webRunning = webServer.running) }
    }
  }

  fun prepareChroot() {
    viewModelScope.launch {
      appendLog("$ su -c prepare-chroot")
      val result = runtime.prepare()
      appendLog(result.output.ifBlank { if (result.isSuccess) "proc / sys / dev 已挂载" else "prepare failed" }, !result.isSuccess)
      if (result.isSuccess) {
        val gpu = runtime.enableMesaGpu()
        appendLog(gpu.output.ifBlank { if (gpu.isSuccess) "Mesa GPU bridge 已启用" else "Mesa GPU bridge 配置失败" }, !gpu.isSuccess)
      }
      refresh()
    }
  }

  fun executeTerminal() {
    val command = _state.value.terminalInput.trim()
    if (command.isBlank()) return
    _state.update { it.copy(terminalInput = "") }
    viewModelScope.launch {
      appendLog("$ $command")
      val result = runtime.executeInLinux(command)
      appendLog(result.output.ifBlank { "(no output)" }, !result.isSuccess)
    }
  }

  fun clearTerminal() { _state.update { it.copy(terminalLines = emptyList()) } }

  fun installMesaBundle() {
    val url = _state.value.mesaUrl.trim()
    viewModelScope.launch {
      _state.update { it.copy(deployBusy = true, deployMessage = "正在下载 Mesa Android GPU bundle…") }
      appendLog("$ install mesa-gpu-bundle")
      val result = runtime.installMesaBundle(url)
      val message = result.output.ifBlank { if (result.isSuccess) "Mesa bundle 已安装" else "Mesa bundle 安装失败" }
      appendLog(message, !result.isSuccess)
      _state.update { it.copy(deployBusy = false, deployMessage = message) }
      refresh()
    }
  }

  fun deployHarness() {
    val url = _state.value.harnessUrl.trim()
    if (url.isBlank()) {
      _state.update { it.copy(deployMessage = "请填写 Harness 下载地址") }
      return
    }
    viewModelScope.launch {
      _state.update { it.copy(deployBusy = true, deployMessage = "正在通过 root 下载并部署…") }
      appendLog("$ deploy deepseek-harness")
      val result = runtime.deployHarness(url)
      val message = result.output.ifBlank { if (result.isSuccess) "部署命令已启动" else "部署失败" }
      appendLog(message, !result.isSuccess)
      _state.update { it.copy(deployBusy = false, deployMessage = message, webRunning = webServer.running) }
      refresh()
    }
  }

  fun openHarness() {
    webServer.start()
    _state.update { it.copy(webRunning = webServer.running) }
  }

  fun regenerateToken() {
    val token = newToken()
    prefs.edit { putString(TOKEN_KEY, token) }
    mcpServer.stop()
    mcpServer = createMcp(token)
    mcpServer.start()
    _state.update { it.copy(mcpToken = token, mcpRunning = mcpServer.running) }
  }

  private fun appendLog(value: String, error: Boolean = false) {
    _state.update { it.copy(terminalLines = (it.terminalLines + LogLine(value, error)).takeLast(250)) }
  }

  private fun statusText(): String {
    val current = _state.value.runtime
    return "root=${current.rootAvailable}; chroot=${current.chrootReady}; gpu=${current.gpuDriver}; web=${webServer.running}"
  }

  private fun createMcp(token: String) = McpServer(runtime, token) { "http://127.0.0.1:8088" }
  private fun loadToken(): String = prefs.getString(TOKEN_KEY, null) ?: newToken().also { prefs.edit { putString(TOKEN_KEY, it) } }
  private fun newToken(): String = "alx_" + UUID.randomUUID().toString().replace("-", "")

  override fun onCleared() {
    mcpServer.stop()
    webServer.stop()
    super.onCleared()
  }
}
