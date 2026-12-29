package com.alinux.pro

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.alinux.pro.core.ChrootRuntime
import com.alinux.pro.core.DisplayModeController
import com.alinux.pro.core.RootShell
import kotlinx.coroutines.launch

/**
 * Android Surface endpoint for the Anland display path.
 *
 * The Surface is owned by SurfaceFlinger. After the Surface exists, the app
 * asks the root-side launcher to bind the host Anland V3 daemon socket into the
 * chroot and start a matching Anland producer. The native Android consumer and
 * daemon are supplied by the Anland release or root manager module.
 */
@SuppressLint("SetTextI18n")
class AnlandDisplayActivity : ComponentActivity() {
  companion object {
    const val EXTRA_VIRTUAL_WIDTH = "com.alinux.pro.extra.VIRTUAL_WIDTH"
    const val EXTRA_VIRTUAL_HEIGHT = "com.alinux.pro.extra.VIRTUAL_HEIGHT"
    private const val MIN_VIRTUAL_DIMENSION = 1024
    private const val MAX_VIRTUAL_DIMENSION = 8192
  }

  private val rootShell = RootShell()
  private val runtime by lazy { ChrootRuntime(this, rootShell) }
  private val displayModes by lazy { DisplayModeController(this) }
  private val virtualWidth by lazy {
    intent.getIntExtra(EXTRA_VIRTUAL_WIDTH, DisplayModeController.VIRTUAL_DESKTOP_WIDTH)
      .coerceIn(MIN_VIRTUAL_DIMENSION, MAX_VIRTUAL_DIMENSION)
  }
  private val virtualHeight by lazy {
    intent.getIntExtra(EXTRA_VIRTUAL_HEIGHT, DisplayModeController.VIRTUAL_DESKTOP_HEIGHT)
      .coerceIn(MIN_VIRTUAL_DIMENSION, MAX_VIRTUAL_DIMENSION)
  }
  private lateinit var surfaceView: SurfaceView
  private lateinit var viewport: VirtualDesktopViewport
  private lateinit var status: TextView
  private lateinit var viewportHint: TextView
  private var guiLaunchStarted = false
  private val displayHandler = Handler(Looper.getMainLooper())

  private val displayListener = object : DisplayManager.DisplayListener {
    override fun onDisplayAdded(displayId: Int) = Unit

    override fun onDisplayRemoved(displayId: Int) = Unit

    override fun onDisplayChanged(displayId: Int) {
      if (displayId == android.view.Display.DEFAULT_DISPLAY && ::surfaceView.isInitialized) {
        applyMode(surfaceView.holder.takeIf { it.surface.isValid })
      }
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    enableEdgeToEdge()
    WindowInsetsControllerCompat(window, window.decorView).apply {
      hide(WindowInsetsCompat.Type.systemBars())
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    surfaceView = SurfaceView(this).apply {
      holder.addCallback(surfaceCallback)
      holder.setFormat(PixelFormat.RGBA_8888)
      holder.setFixedSize(virtualWidth, virtualHeight)
      setZOrderOnTop(false)
      setBackgroundColor(Color.BLACK)
    }
    viewport = VirtualDesktopViewport(this).apply {
      setBackgroundColor(Color.BLACK)
      setVirtualContent(surfaceView, virtualWidth, virtualHeight)
    }
    status = TextView(this).apply {
      setTextColor(Color.WHITE)
      setTextSize(12f)
      setBackgroundColor(0xB5081419.toInt())
      setPadding(20, 14, 20, 14)
      typeface = android.graphics.Typeface.MONOSPACE
      text = "正在选择物理显示模式 3168×1440 @ 120Hz…\nLinux 虚拟桌面 ${virtualWidth}×${virtualHeight}"
    }
    viewportHint = TextView(this).apply {
      setTextColor(Color.WHITE)
      setTextSize(12f)
      setBackgroundColor(0xB5081419.toInt())
      setPadding(18, 12, 18, 12)
      typeface = android.graphics.Typeface.MONOSPACE
      text = "100% · 单指平移 · 双指缩放 · 双击重置"
    }
    val root = FrameLayout(this).apply {
      setBackgroundColor(Color.BLACK)
      addView(viewport, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
      ))
      addView(status, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.TOP or Gravity.START
      ).apply { topMargin = 20; leftMargin = 20 })
      addView(viewportHint, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.BOTTOM or Gravity.START
      ).apply { bottomMargin = 20; leftMargin = 20 })
    }
    viewport.onTransformChanged = { scale, _, _ ->
      viewportHint.text = "${"%.0f".format(scale * 100f)}% · 单指平移 · 双指缩放 · 双击重置"
    }
    setContentView(root)
    applyMode(null)
  }

  override fun onStart() {
    super.onStart()
    getSystemService(DisplayManager::class.java)?.registerDisplayListener(displayListener, displayHandler)
  }

  override fun onStop() {
    getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displayListener)
    super.onStop()
  }

  private val surfaceCallback = object : SurfaceHolder.Callback {
    override fun surfaceCreated(holder: SurfaceHolder) {
      applyMode(holder)
      if (!guiLaunchStarted) {
        guiLaunchStarted = true
        lifecycleScope.launch {
          val profile = displayModes.inspect()
          val viewportWidth = maxOf(profile.physicalWidth, profile.physicalHeight).takeIf { it > 0 }
            ?: DisplayModeController.TARGET_WIDTH
          val viewportHeight = minOf(profile.physicalWidth, profile.physicalHeight).takeIf { it > 0 }
            ?: DisplayModeController.TARGET_HEIGHT
          val compositorRefresh = profile.refreshRate.takeIf { it > 0f }
            ?: DisplayModeController.TARGET_REFRESH_HZ
          val result = runtime.startWaylandGui(
            width = virtualWidth,
            height = virtualHeight,
            refreshRate = compositorRefresh,
            modeId = profile.modeId,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight
          )
          val detail = result.output.ifBlank {
            if (result.isSuccess) "Anland + Wayland GUI 已启动" else "Anland GUI 启动失败"
          }
          status.text = "${profile.summary}\n${detail.takeLast(900)}"
        }
      }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
      applyMode(holder)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
  }

  private fun applyMode(holder: SurfaceHolder?) {
    val surface = holder?.surface
    val profile = displayModes.apply(window, surface)
    status.text = "${profile.summary}\n${profile.detail}"
  }
}
