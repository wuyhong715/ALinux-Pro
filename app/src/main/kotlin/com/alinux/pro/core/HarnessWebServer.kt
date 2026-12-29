package com.alinux.pro.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/** Small loopback-only web shell used for the local full-screen harness surface. */
class HarnessWebServer(private val statusProvider: () -> String) {
  companion object { const val CONTROL_PORT = 8088 }
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var job: Job? = null
  @Volatile private var serverSocket: ServerSocket? = null
  @Volatile var running: Boolean = false
    private set

  fun start(port: Int = CONTROL_PORT) {
    if (job?.isActive == true) return
    job = scope.launch {
      try {
        ServerSocket(port, 50, InetAddress.getByName("127.0.0.1")).use { server ->
          serverSocket = server
          server.soTimeout = 1000
          running = true
          while (isActive) {
            try { launch { handle(server.accept()) } } catch (_: SocketTimeoutException) { }
          }
        }
      } catch (_: Exception) {
        running = false
      } finally {
        serverSocket = null
        running = false
      }
    }
  }

  private fun handle(socket: Socket) {
    socket.use {
      val reader = BufferedReader(InputStreamReader(it.getInputStream()))
      val request = reader.readLine().orEmpty()
      while (reader.readLine()?.isNotEmpty() == true) { /* headers */ }
      val path = request.split(' ').getOrNull(1).orEmpty()
      val (status, type, body) = when (path) {
        "/api/status" -> Triple("200 OK", "application/json", "{\"status\":${json(statusProvider())}}")
        "/health" -> Triple("200 OK", "text/plain", "ok")
        else -> Triple("200 OK", "text/html; charset=utf-8", page())
      }
      val bytes = body.toByteArray()
      val response = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
      it.getOutputStream().apply { write(response.toByteArray()); write(bytes); flush() }
    }
  }

  private fun json(value: String): String = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")}\""

  private fun page(): String = """
    <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
    <title>ALinux-Pro · DeepSeek Harness</title><style>
    :root{color-scheme:dark}body{margin:0;background:#081015;color:#e8f4f2;font:16px system-ui,sans-serif}
    main{max-width:980px;margin:auto;padding:32px}header{display:flex;justify-content:space-between;align-items:center;border-bottom:1px solid #24434a;padding-bottom:18px}
    h1{font-size:28px;letter-spacing:.04em}section{margin-top:28px;border:1px solid #24434a;border-radius:18px;padding:24px;background:#0d1b21}
    .dot{display:inline-block;width:10px;height:10px;background:#4dd7a8;border-radius:50%;margin-right:8px}.muted{color:#8ea6a7}pre{white-space:pre-wrap;background:#061015;border-radius:12px;padding:18px;min-height:90px}
    </style></head><body><main><header><h1>ALinux-Pro</h1><span><i class="dot"></i>local harness</span></header>
    <section><h2>DeepSeek Harness</h2><p class="muted">本地控制页已打开。Harness 进程由 root chroot 用户空间管理，默认监听 8089。</p><pre id="status">正在读取运行状态…</pre><p><a href="http://127.0.0.1:8089" style="color:#7cd8ff">打开 Harness 进程 →</a></p></section>
    <section><h2>GPU 通道</h2><p class="muted">GPU 设备由 Android 主机驱动提供，具体能力取决于内核与用户空间驱动。</p></section>
    </main><script>fetch('/api/status').then(r=>r.json()).then(x=>document.querySelector('#status').textContent=x.status).catch(e=>document.querySelector('#status').textContent=e)</script></body></html>
  """.trimIndent()

  fun stop() {
    job?.cancel()
    serverSocket?.close()
    job = null
    running = false
  }
}
