package com.alinux.pro.core

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.Window
import kotlin.math.abs

/**
 * Selects and applies the physical display mode requested by the Anland path.
 * The mode id is used for resolution, while Surface.setFrameRate supplies the
 * frame-rate hint for SurfaceFlinger on Android 11 and newer.
 */
class DisplayModeController(context: Context) {
  companion object {
    // Physical Android display target. The Linux desktop canvas is independent.
    const val TARGET_WIDTH = 3168
    const val TARGET_HEIGHT = 1440
    const val TARGET_REFRESH_HZ = 120f
    // Default virtual desktop canvas. It intentionally exceeds the phone
    // viewport and can be changed through AnlandDisplayActivity intent extras.
    const val VIRTUAL_DESKTOP_WIDTH = 3840
    const val VIRTUAL_DESKTOP_HEIGHT = 2160
    private const val DIMENSION_TOLERANCE = 0
  }

  private val displayManager = context.getSystemService(DisplayManager::class.java)

  data class Profile(
    val requestedWidth: Int = TARGET_WIDTH,
    val requestedHeight: Int = TARGET_HEIGHT,
    val requestedRefreshRate: Float = TARGET_REFRESH_HZ,
    val modeId: Int? = null,
    val physicalWidth: Int = 0,
    val physicalHeight: Int = 0,
    val refreshRate: Float = 0f,
    val exact: Boolean = false,
    val detail: String = "尚未检测"
  ) {
    val summary: String
      get() = if (modeId == null) {
        "目标 ${requestedWidth}×${requestedHeight} @ ${requestedRefreshRate.toInt()}Hz · 未找到匹配模式"
      } else {
        val marker = if (exact) "精确匹配" else "最接近模式"
        "${physicalWidth}×${physicalHeight} @ ${"%.2f".format(refreshRate)}Hz · $marker · modeId=$modeId"
      }
  }

  fun inspect(displayId: Int = Display.DEFAULT_DISPLAY): Profile {
    val display = displayManager?.getDisplay(displayId)
      ?: return Profile(detail = "找不到 Android 默认显示器")
    val modes = display.supportedModes
    val exact = modes.firstOrNull(::isExact)
    val selected = exact ?: modes.minWithOrNull(
      compareBy<Display.Mode> {
        dimensionPenalty(it)
      }.thenBy {
        abs(it.refreshRate - TARGET_REFRESH_HZ)
      }
    )
    if (selected == null) return Profile(detail = "设备没有可用 Display.Mode")
    val exactMatch = isExact(selected)
    return Profile(
      modeId = selected.modeId,
      physicalWidth = selected.physicalWidth,
      physicalHeight = selected.physicalHeight,
      refreshRate = selected.refreshRate,
      exact = exactMatch,
      detail = if (exactMatch) {
        "SurfaceFlinger 支持目标分辨率和刷新率"
      } else {
        "设备没有同时提供 3168×1440 与 120Hz，已选择最接近模式"
      }
    )
  }

  fun apply(window: Window, surface: Surface?, displayId: Int = Display.DEFAULT_DISPLAY): Profile {
    val profile = inspect(displayId)
    profile.modeId?.let { id ->
      val attributes = window.attributes
      attributes.preferredDisplayModeId = id
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        attributes.preferredRefreshRate = profile.refreshRate.takeIf { it > 0f } ?: TARGET_REFRESH_HZ
      }
      window.attributes = attributes
    }
    if (surface != null && surface.isValid && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      // This is a graphics surface, so DEFAULT is the correct compatibility hint.
      val requestedRate = profile.refreshRate.takeIf { it > 0f } ?: TARGET_REFRESH_HZ
      surface.setFrameRate(
        requestedRate,
        Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
        Surface.CHANGE_FRAME_RATE_ALWAYS
      )
    } else if (surface != null && surface.isValid && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      surface.setFrameRate(
        profile.refreshRate.takeIf { it > 0f } ?: TARGET_REFRESH_HZ,
        Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
      )
    }
    return profile
  }

  private fun isExact(mode: Display.Mode): Boolean {
    val direct = mode.physicalWidth == TARGET_WIDTH && mode.physicalHeight == TARGET_HEIGHT
    val rotated = mode.physicalWidth == TARGET_HEIGHT && mode.physicalHeight == TARGET_WIDTH
    return (direct || rotated) && abs(mode.refreshRate - TARGET_REFRESH_HZ) < 0.5f
  }

  private fun dimensionPenalty(mode: Display.Mode): Int {
    val direct = abs(mode.physicalWidth - TARGET_WIDTH) + abs(mode.physicalHeight - TARGET_HEIGHT)
    val rotated = abs(mode.physicalWidth - TARGET_HEIGHT) + abs(mode.physicalHeight - TARGET_WIDTH)
    return minOf(direct, rotated) + DIMENSION_TOLERANCE
  }
}
