package com.alinux.pro

import android.content.Context
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout

/**
 * A viewport for a Linux desktop whose surface can be larger than the phone.
 * The child keeps its virtual pixel size while this container applies a
 * hardware-friendly scale and translation for inspection on the physical
 * display.
 */
class VirtualDesktopViewport @JvmOverloads constructor(
  context: Context,
  attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {
  companion object {
    private const val MIN_SCALE = 0.35f
    private const val MAX_SCALE = 4f
  }

  private var content: View? = null
  private var virtualWidth = 1
  private var virtualHeight = 1
  private var scale = 1f
  private var offsetX = 0f
  private var offsetY = 0f
  private var activePointerId = MotionEvent.INVALID_POINTER_ID
  private var lastX = 0f
  private var lastY = 0f
  private var hasCentered = false

  var onTransformChanged: ((scale: Float, offsetX: Float, offsetY: Float) -> Unit)? = null

  private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
    override fun onScale(detector: ScaleGestureDetector): Boolean {
      val oldScale = scale
      val newScale = (scale * detector.scaleFactor).coerceIn(MIN_SCALE, MAX_SCALE)
      if (newScale == oldScale) return true
      val focusX = detector.focusX
      val focusY = detector.focusY
      offsetX = focusX - (focusX - offsetX) * (newScale / oldScale)
      offsetY = focusY - (focusY - offsetY) * (newScale / oldScale)
      scale = newScale
      clampOffsets()
      applyTransform()
      return true
    }
  })

  private val tapDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
    override fun onDown(event: MotionEvent): Boolean = true

    override fun onDoubleTap(event: MotionEvent): Boolean {
      resetViewport()
      return true
    }
  })

  fun setVirtualContent(view: View, width: Int, height: Int) {
    content = view
    virtualWidth = width.coerceAtLeast(1)
    virtualHeight = height.coerceAtLeast(1)
    removeAllViews()
    view.pivotX = 0f
    view.pivotY = 0f
    addView(view, LayoutParams(virtualWidth, virtualHeight))
    hasCentered = false
    requestLayout()
  }

  fun resetViewport() {
    scale = 1f
    centerContent()
    applyTransform()
  }

  override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
    super.onSizeChanged(width, height, oldWidth, oldHeight)
    if (!hasCentered && width > 0 && height > 0) {
      centerContent()
      hasCentered = true
      applyTransform()
    } else {
      clampOffsets()
      applyTransform()
    }
  }

  override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
    // Keep all pointers in this view so SurfaceView never consumes a gesture.
    return true
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    tapDetector.onTouchEvent(event)
    scaleDetector.onTouchEvent(event)
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        activePointerId = event.getPointerId(0)
        lastX = event.x
        lastY = event.y
      }
      MotionEvent.ACTION_MOVE -> {
        if (!scaleDetector.isInProgress && event.pointerCount == 1 && activePointerId != MotionEvent.INVALID_POINTER_ID) {
          val index = event.findPointerIndex(activePointerId)
          if (index >= 0) {
            offsetX += event.getX(index) - lastX
            offsetY += event.getY(index) - lastY
            lastX = event.getX(index)
            lastY = event.getY(index)
            clampOffsets()
            applyTransform()
          }
        }
      }
      MotionEvent.ACTION_POINTER_UP -> {
        val pointerIndex = event.actionIndex
        if (event.getPointerId(pointerIndex) == activePointerId) {
          val replacement = if (pointerIndex == 0) 1 else 0
          if (replacement < event.pointerCount) {
            activePointerId = event.getPointerId(replacement)
            lastX = event.getX(replacement)
            lastY = event.getY(replacement)
          } else {
            activePointerId = MotionEvent.INVALID_POINTER_ID
          }
        }
      }
      MotionEvent.ACTION_UP -> {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        performClick()
      }
      MotionEvent.ACTION_CANCEL -> {
        activePointerId = MotionEvent.INVALID_POINTER_ID
      }
    }
    return true
  }

  override fun performClick(): Boolean {
    super.performClick()
    return true
  }

  private fun centerContent() {
    offsetX = (width - virtualWidth * scale) / 2f
    offsetY = (height - virtualHeight * scale) / 2f
    clampOffsets()
  }

  private fun clampOffsets() {
    val scaledWidth = virtualWidth * scale
    val scaledHeight = virtualHeight * scale
    offsetX = if (scaledWidth <= width) {
      (width - scaledWidth) / 2f
    } else {
      offsetX.coerceIn(width - scaledWidth, 0f)
    }
    offsetY = if (scaledHeight <= height) {
      (height - scaledHeight) / 2f
    } else {
      offsetY.coerceIn(height - scaledHeight, 0f)
    }
  }

  private fun applyTransform() {
    val view = content ?: return
    view.scaleX = scale
    view.scaleY = scale
    view.translationX = offsetX
    view.translationY = offsetY
    onTransformChanged?.invoke(scale, offsetX, offsetY)
  }
}
