package com.alinux.pro.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Executes commands through the device's root provider. No shell is started without an explicit command. */
class RootShell {
  data class Result(val exitCode: Int, val output: String) {
    val isSuccess: Boolean get() = exitCode == 0
  }

  suspend fun execute(command: String, timeoutSeconds: Long = 30): Result = withContext(Dispatchers.IO) {
    try {
      val process = ProcessBuilder("su", "-c", command)
        .redirectErrorStream(true)
        .start()
      val output = StringBuilder()
      val reader = thread(start = true, isDaemon = true, name = "alinux-su-reader") {
        process.inputStream.bufferedReader().use { output.append(it.readText()) }
      }
      val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
      if (!finished) {
        process.destroyForcibly()
        reader.join(1_000)
        Result(124, "${output.toString().trim()}\ncommand timed out after ${timeoutSeconds}s".trim())
      } else {
        reader.join(1_000)
        Result(process.exitValue(), output.toString().trim())
      }
    } catch (error: Exception) {
      Result(127, error.message ?: error.javaClass.simpleName)
    }
  }

  suspend fun isRootAvailable(): Boolean {
    val result = execute("id")
    return result.isSuccess && Regex("uid=0(?:\\(|\\s)").containsMatchIn(result.output)
  }

  fun quote(value: String): String = "'${value.replace("'", "'\"'\"'")}'"
}
