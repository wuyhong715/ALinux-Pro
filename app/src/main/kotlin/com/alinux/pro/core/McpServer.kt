package com.alinux.pro.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/** Minimal MCP-compatible JSON-RPC server. It is loopback-only and always requires a bearer token. */
class McpServer(
  private val runtime: ChrootRuntime,
  private val token: String,
  private val harnessUrl: () -> String
) {
  companion object { const val DEFAULT_PORT = 8765 }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var job: Job? = null
  @Volatile private var serverSocket: ServerSocket? = null
  @Volatile var running: Boolean = false
    private set

  fun start(port: Int = DEFAULT_PORT) {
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

  private suspend fun handle(socket: Socket) {
    socket.use {
      it.soTimeout = 10_000
      val reader = BufferedReader(InputStreamReader(it.getInputStream()))
      val requestLine = reader.readLine().orEmpty()
      if (requestLine.isBlank()) return
      val headers = linkedMapOf<String, String>()
      while (true) {
        val line = reader.readLine() ?: break
        if (line.isEmpty()) break
        line.split(':', limit = 2).takeIf { it.size == 2 }?.let { pair -> headers[pair[0].trim().lowercase()] = pair[1].trim() }
      }
      val length = headers["content-length"]?.toIntOrNull() ?: 0
      val body = CharArray(length)
      var read = 0
      while (read < length) {
        val count = reader.read(body, read, length - read)
        if (count <= 0) break
        read += count
      }
      val path = requestLine.split(' ').getOrNull(1).orEmpty()
      if (path == "/health") {
        respond(it, 200, "{\"ok\":true,\"service\":\"ALinux-Pro MCP\"}")
        return
      }
      val auth = headers["authorization"].orEmpty()
      val supplied = auth.removePrefix("Bearer ").trim().ifBlank { headers["x-alinux-token"].orEmpty() }
      if (supplied != token) {
        respond(it, 401, "{\"error\":\"unauthorized\"}")
        return
      }
      if (requestLine.startsWith("POST") && path == "/mcp") {
        val request = try {
          JSONObject(String(body, 0, read))
        } catch (_: Exception) {
          respond(it, 400, errorJson(null, -32700, "Invalid JSON"))
          return
        }
        val response = dispatch(request)
        respond(it, if (response.isEmpty()) 202 else 200, response)
      } else {
        respond(it, 404, "{\"error\":\"not found\"}")
      }
    }
  }

  private suspend fun dispatch(request: JSONObject): String {
    val id = request.opt("id").takeUnless { it == null } ?: JSONObject.NULL
    return when (request.optString("method")) {
      "initialize" -> rpc(id, JSONObject().apply {
        put("protocolVersion", "2025-06-18")
        put("capabilities", JSONObject().put("tools", JSONObject()))
        put("serverInfo", JSONObject().put("name", "ALinux-Pro").put("version", "1.0.0"))
      })
      "notifications/initialized" -> ""
      "tools/list" -> rpc(id, JSONObject().put("tools", tools()))
      "tools/call" -> callTool(id, request.optJSONObject("params") ?: JSONObject())
      else -> errorJson(id, -32601, "Method not found")
    }
  }

  private fun tools(): JSONArray = JSONArray().apply {
    put(JSONObject().put("name", "linux.exec").put("description", "在已启动的 chroot Linux 用户空间中执行命令").put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject().put("command", JSONObject().put("type", "string"))).put("required", JSONArray().put("command"))))
    put(JSONObject().put("name", "linux.status").put("description", "读取 root、chroot 与 GPU 通道状态").put("inputSchema", JSONObject().put("type", "object")))
    put(JSONObject().put("name", "linux.start").put("description", "挂载 proc、sys、dev 并验证 rootfs").put("inputSchema", JSONObject().put("type", "object")))
    put(JSONObject().put("name", "harness.open").put("description", "返回 DeepSeek Harness 的本地界面地址").put("inputSchema", JSONObject().put("type", "object")))
  }

  private suspend fun callTool(id: Any?, params: JSONObject): String {
    val name = params.optString("name")
    val args = params.optJSONObject("arguments") ?: JSONObject()
    val result = when (name) {
      "linux.exec" -> {
        val command = args.optString("command")
        if (command.isBlank()) JSONObject().put("isError", true).put("content", textContent("command is required"))
        else {
          val output = runtime.executeInLinux(command)
          JSONObject().put("isError", !output.isSuccess).put("content", textContent(output.output.ifBlank { "(no output)" }))
        }
      }
      "linux.status" -> {
        val status = runtime.inspect()
        JSONObject().put("content", textContent(JSONObject().apply {
          put("rootAvailable", status.rootAvailable); put("chrootReady", status.chrootReady)
          put("gpuDriver", status.gpuDriver); put("rootfs", status.rootfs); put("detail", status.detail)
        }.toString()))
      }
      "linux.start" -> {
        val output = runtime.prepare()
        JSONObject().put("isError", !output.isSuccess).put("content", textContent(output.output.ifBlank { "chroot runtime prepared" }))
      }
      "harness.open" -> JSONObject().put("content", textContent(harnessUrl()))
      else -> JSONObject().put("isError", true).put("content", textContent("Unknown tool: $name"))
    }
    return rpc(id, result)
  }

  private fun textContent(text: String) = JSONArray().put(JSONObject().put("type", "text").put("text", text))
  private fun rpc(id: Any?, result: JSONObject): String = JSONObject().put("jsonrpc", "2.0").put("id", id ?: JSONObject.NULL).put("result", result).toString()
  private fun errorJson(id: Any?, code: Int, message: String): String = JSONObject().put("jsonrpc", "2.0").put("id", id ?: JSONObject.NULL).put("error", JSONObject().put("code", code).put("message", message)).toString()

  private fun respond(socket: Socket, code: Int, body: String) {
    val bytes = body.toByteArray()
    val output = socket.getOutputStream()
    val reason = when (code) {
      200 -> "OK"
      202 -> "Accepted"
      400 -> "Bad Request"
      401 -> "Unauthorized"
      404 -> "Not Found"
      else -> "Error"
    }
    output.write("HTTP/1.1 $code $reason\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
    output.write(bytes)
    output.flush()
  }

  fun stop() {
    job?.cancel()
    serverSocket?.close()
    job = null
    running = false
  }
}
