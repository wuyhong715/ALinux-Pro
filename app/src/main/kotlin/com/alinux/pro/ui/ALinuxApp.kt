package com.alinux.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alinux.pro.AppTab
import com.alinux.pro.AppUiState
import com.alinux.pro.AppViewModel
import com.alinux.pro.LogLine
import kotlinx.coroutines.flow.StateFlow

private val Mint = Color(0xFF54E0B2)
private val Cyan = Color(0xFF7CD8FF)
private val Deep = Color(0xFF071116)

@Composable
fun ALinuxApp(
  state: StateFlow<AppUiState>,
  viewModel: AppViewModel,
  openHarness: () -> Unit,
  openAnlandDisplay: () -> Unit,
  modifier: Modifier = Modifier
) {
  val ui by state.collectAsStateWithLifecycle()
  Column(
    modifier = modifier.fillMaxSize().background(Deep).safeDrawingPadding(),
    verticalArrangement = Arrangement.spacedBy(0.dp)
  ) {
    Header(ui)
    HorizontalDivider(color = Color(0xFF1E343C))
    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      when (ui.tab) {
        AppTab.OVERVIEW -> OverviewScreen(ui, viewModel)
        AppTab.TERMINAL -> TerminalScreen(ui, viewModel)
        AppTab.HARNESS -> HarnessScreen(ui, viewModel, openHarness, openAnlandDisplay)
        AppTab.MCP -> McpScreen(ui, viewModel)
      }
    }
    BottomTabs(ui.tab, viewModel::selectTab)
  }
}

@Composable
private fun Header(ui: AppUiState) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text("ALinux-Pro", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
      Text("ROOT / CHROOT / GPU", color = Color(0xFF8EA6A7), fontSize = 11.sp, letterSpacing = 1.7.sp)
    }
    StatusPill(if (ui.runtime.rootAvailable) "ROOT 已授权" else "ROOT 未授权", ui.runtime.rootAvailable)
  }
}

@Composable
private fun OverviewScreen(ui: AppUiState, viewModel: AppViewModel) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 18.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item {
      Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF10242B)), shape = RoundedCornerShape(22.dp)) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("Linux 用户空间控制台", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
          Text("通过 root 在真实 chroot 环境运行 Linux 命令，Android 主机的 EGL/Vulkan 驱动状态会在这里同步。Mesa bridge 会把设备节点映射进 rootfs。", color = Color(0xFFB6C9C9), lineHeight = 21.sp)
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = viewModel::prepareChroot, colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF062019))) { Text("准备 chroot + Mesa") }
            OutlinedButton(onClick = viewModel::refresh) { Text("刷新状态") }
          }
        }
      }
    }
    item {
      Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B21)), shape = RoundedCornerShape(18.dp)) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Mesa GPU bundle", color = Color.White, fontWeight = FontWeight.SemiBold)
          Text("从 lfdevs/mesa-for-android-container 的 ARM64 release 安装 Mesa 用户空间，再由 chroot 映射设备节点。默认包面向 Ubuntu Noble arm64 rootfs。", color = Color(0xFFB6C9C9), fontSize = 12.sp, lineHeight = 18.sp)
          OutlinedTextField(value = ui.mesaUrl, onValueChange = viewModel::setMesaUrl, modifier = Modifier.fillMaxWidth(), label = { Text("Mesa bundle URL") }, minLines = 2)
          Button(onClick = viewModel::installMesaBundle, enabled = !ui.deployBusy, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D4852))) { Text(if (ui.deployBusy) "安装中…" else "安装并启用 Mesa GPU") }
        }
      }
    }
    item { StatusGrid(ui) }
    item {
      Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B21)), shape = RoundedCornerShape(18.dp)) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("运行摘要", color = Color.White, fontWeight = FontWeight.SemiBold)
          Text(ui.runtime.detail, color = Color(0xFFAEC1C2))
          Text("rootfs  ${ui.runtime.rootfs}", color = Color(0xFF7F999C), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
          Text("MCP  ${if (ui.mcpRunning) "127.0.0.1:8765 在线" else "未启动"}   ·   Web  ${if (ui.webRunning) "127.0.0.1:8088 在线" else "未启动"}", color = Cyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
      }
    }
  }
}

@Composable
private fun StatusGrid(ui: AppUiState) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    StatusCard("ROOT", if (ui.runtime.rootAvailable) "READY" else "LOCKED", ui.runtime.rootAvailable, Modifier.weight(1f))
    StatusCard("CHROOT", if (ui.runtime.chrootReady) "READY" else "PENDING", ui.runtime.chrootReady, Modifier.weight(1f))
    StatusCard("GPU", if (ui.runtime.gpuDriver == "检测中") "SCAN" else "LINKED", ui.runtime.gpuDriver != "检测中", Modifier.weight(1f))
    StatusCard("MESA", if (ui.runtime.mesaReady) "READY" else "PENDING", ui.runtime.mesaReady, Modifier.weight(1f))
  }
}

@Composable
private fun StatusCard(label: String, value: String, ok: Boolean, modifier: Modifier = Modifier) {
  Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B21)), shape = RoundedCornerShape(16.dp)) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
      Text(label, color = Color(0xFF7F999C), fontSize = 11.sp, letterSpacing = 1.2.sp)
      Text(value, color = if (ok) Mint else Color(0xFFF0B36A), fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
    }
  }
}

@Composable
private fun TerminalScreen(ui: AppUiState, viewModel: AppViewModel) {
  Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Column(modifier = Modifier.weight(1f)) {
        Text("ROOT TERMINAL", color = Color.White, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        Text("命令在 chroot rootfs 内以 root 执行", color = Color(0xFF8EA6A7), fontSize = 12.sp)
      }
      TextButton(onClick = viewModel::clearTerminal) { Text("清空") }
    }
    Card(modifier = Modifier.weight(1f).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF050B0E)), shape = RoundedCornerShape(16.dp)) {
      LazyColumn(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(ui.terminalLines) { line -> TerminalLine(line) }
      }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("$", color = Mint, fontFamily = FontFamily.Monospace, fontSize = 18.sp)
      OutlinedTextField(
        value = ui.terminalInput,
        onValueChange = viewModel::setTerminalInput,
        modifier = Modifier.weight(1f),
        singleLine = true,
        placeholder = { Text("uname -a") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
      )
      Button(onClick = viewModel::executeTerminal, colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF062019))) { Text("执行") }
    }
  }
}

@Composable
private fun TerminalLine(line: LogLine) {
  Text(line.value, color = if (line.error) Color(0xFFFF8D8D) else Color(0xFFB8EBD8), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
private fun HarnessScreen(
  ui: AppUiState,
  viewModel: AppViewModel,
  openHarness: () -> Unit,
  openAnlandDisplay: () -> Unit
) {
  Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Text("DEEPSEEK HARNESS", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Text("将压缩包下载到 rootfs，解包后以 chroot 用户空间启动。官方 Harness 需要 Node.js 24 与 pnpm，下载地址也可替换为你自己的构建产物。", color = Color(0xFFB6C9C9), lineHeight = 21.sp)
    OutlinedTextField(value = ui.harnessUrl, onValueChange = viewModel::setHarnessUrl, modifier = Modifier.fillMaxWidth(), label = { Text("Harness 下载地址") }, minLines = 2)
    Button(onClick = viewModel::deployHarness, enabled = !ui.deployBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF062019))) { Text(if (ui.deployBusy) "部署中…" else "一键下载并部署") }
    if (ui.deployBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Mint)
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B21)), shape = RoundedCornerShape(18.dp)) {
      Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("部署状态", color = Color.White, fontWeight = FontWeight.SemiBold)
        Text(ui.deployMessage, color = Color(0xFFB6C9C9))
        Text("本地界面  http://127.0.0.1:8088", color = Cyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        Button(onClick = { viewModel.openHarness(); openHarness() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D4852))) { Text("打开全屏本地界面") }
      }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF10242B)), shape = RoundedCornerShape(18.dp)) {
      Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ANLAND HIGH-PERFORMANCE GUI", color = Color.White, fontWeight = FontWeight.SemiBold)
        Text(
          "手机物理视口请求 3168×1440@120Hz，Linux 默认使用独立的 3840×2160 虚拟桌面。上游 Anland V3 consumer/daemon 通过 SCM_RIGHTS、dma-buf 和 fence 传输帧，视口支持单指平移、双指缩放和双击重置。",
          color = Color(0xFFB6C9C9),
          fontSize = 12.sp,
          lineHeight = 18.sp
        )
        Button(
          onClick = openAnlandDisplay,
          colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF062019))
        ) { Text("启动 3168×1440 @ 120Hz GUI") }
        Text(
          "启动条件：宿主需要 /data/local/tmp/display_daemon.sock，rootfs 需要匹配的 Anland consumer 和 producer。普通 headless Weston 不满足协议。物理显示模式和 Linux 虚拟画布分别配置，应用会把两者写入 /etc/alinux/anland.conf。",
          color = Color(0xFF8EA6A7),
          fontSize = 11.sp,
          lineHeight = 17.sp
        )
      }
    }
    Text("Mesa GPU 说明", color = Color.White, fontWeight = FontWeight.SemiBold)
    Text("集成源：lfdevs/mesa-for-android-container · 分支 test/panvk-kbase-26.3.1。该分支提供 Mesa Android 用户空间构建配置，实际库需放入 rootfs/opt/mesa。应用会映射 /dev/dri、KGSL 或 Mali 节点，并注入 EGL/Vulkan 环境变量。GPU 是否可用仍取决于设备内核和对应驱动。", color = Color(0xFF8EA6A7), fontSize = 12.sp, lineHeight = 18.sp)
  }
}

@Composable
private fun McpScreen(ui: AppUiState, viewModel: AppViewModel) {
  val clipboard = LocalClipboardManager.current
  Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Text("MODEL CONTEXT PROTOCOL", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Text("外部 agent 可通过本机回环地址调用 Linux 工具。服务默认不监听局域网，所有请求都需要 Bearer token。", color = Color(0xFFB6C9C9), lineHeight = 21.sp)
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B21)), shape = RoundedCornerShape(18.dp)) {
      Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Text("Endpoint", color = Color(0xFF7F999C), fontSize = 12.sp)
        Text("http://127.0.0.1:8765/mcp", color = Cyan, fontFamily = FontFamily.Monospace)
        Text("Bearer token", color = Color(0xFF7F999C), fontSize = 12.sp)
        Text(ui.mcpToken, color = Color(0xFFB8EBD8), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(onClick = { clipboard.setText(AnnotatedString(ui.mcpToken)) }) { Text("复制令牌") }
          OutlinedButton(onClick = viewModel::regenerateToken) { Text("重新生成") }
        }
      }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B21)), shape = RoundedCornerShape(18.dp)) {
      Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("可用工具", color = Color.White, fontWeight = FontWeight.SemiBold)
        ToolRow("linux.exec", "在 chroot Linux 中执行命令")
        ToolRow("linux.status", "读取 root、chroot 和 GPU 状态")
        ToolRow("linux.start", "准备 proc / sys / dev 挂载")
        ToolRow("harness.open", "返回本地 Harness 界面地址")
      }
    }
    Text("提示：linux.exec 拥有 root 权限。仅把令牌交给你信任的 agent。", color = Color(0xFFF0B36A), fontSize = 12.sp)
  }
}

@Composable
private fun ToolRow(name: String, description: String) {
  Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(name, color = Mint, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.width(118.dp))
    Text(description, color = Color(0xFFB6C9C9), fontSize = 13.sp)
  }
}

@Composable
private fun BottomTabs(selected: AppTab, onSelect: (AppTab) -> Unit) {
  NavigationBar(containerColor = Color(0xFF09171C), modifier = Modifier.navigationBarsPadding()) {
    AppTab.entries.forEach { tab ->
      NavigationBarItem(selected = selected == tab, onClick = { onSelect(tab) }, icon = { Text(tab.title.take(1), fontWeight = FontWeight.Bold) }, label = { Text(tab.title, fontSize = 11.sp) })
    }
  }
}

@Composable
private fun StatusPill(label: String, ok: Boolean) {
  Surface(color = if (ok) Color(0xFF123D34) else Color(0xFF3E2B1D), shape = RoundedCornerShape(50)) {
    Row(modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
      Box(modifier = Modifier.size(7.dp).background(if (ok) Mint else Color(0xFFF0B36A), RoundedCornerShape(50)))
      Spacer(modifier = Modifier.width(7.dp))
      Text(label, color = if (ok) Mint else Color(0xFFF0B36A), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
  }
}
