package com.hcode91.stableandroid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.min

/**
 * Interactive pinch-to-zoom, pan, and double-tap zoom image viewer for output previews.
 */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var bitmap: Bitmap? = null
        set(value) {
            field = value
            updateMatrix()
        }

    var onZoomChanged: ((Float) -> Unit)? = null

    val currentScale: Float
        get() = userScale

    private val matrix = Matrix()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var userScale = 1f
    private var panX = 0f
    private var panY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var dragging = false

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val old = userScale
                userScale = (userScale * d.scaleFactor).coerceIn(1f, 8f)
                val f = userScale / old
                panX = d.focusX - (d.focusX - panX) * f
                panY = d.focusY - (d.focusY - panY) * f
                if (userScale <= 1.01f) {
                    userScale = 1f
                    panX = 0f
                    panY = 0f
                }
                updateMatrix()
                return true
            }
        })

    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (bitmap == null) return false
                if (userScale > 1.2f) {
                    resetZoom()
                } else {
                    val target = 2.5f
                    val f = target / userScale
                    userScale = target
                    panX = e.x - (e.x - panX) * f
                    panY = e.y - (e.y - panY) * f
                    updateMatrix()
                }
                return true
            }
        })

    fun resetZoom() {
        userScale = 1f
        panX = 0f
        panY = 0f
        updateMatrix()
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateMatrix()
    }

    private fun clampPan() {
        val bmp = bitmap ?: run {
            panX = 0f
            panY = 0f
            return
        }
        if (width <= 0 || height <= 0 || userScale <= 1.01f) {
            panX = 0f
            panY = 0f
            return
        }
        val fit = min(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        val baseW = bmp.width * fit
        val baseH = bmp.height * fit
        val baseDx = (width - baseW) / 2f
        val baseDy = (height - baseH) / 2f
        val scaledLeft = baseDx * userScale
        val scaledTop = baseDy * userScale
        val scaledW = baseW * userScale
        val scaledH = baseH * userScale

        val minPanX = min(0f, width - (scaledLeft + scaledW))
        val maxPanX = maxOf(0f, -scaledLeft)
        val minPanY = min(0f, height - (scaledTop + scaledH))
        val maxPanY = maxOf(0f, -scaledTop)

        panX = if (scaledW <= width) {
            (width - scaledW) / 2f - scaledLeft
        } else {
            panX.coerceIn(minPanX, maxPanX)
        }
        panY = if (scaledH <= height) {
            (height - scaledH) / 2f - scaledTop
        } else {
            panY.coerceIn(minPanY, maxPanY)
        }
    }

    private fun updateMatrix() {
        val bmp = bitmap
        matrix.reset()
        if (bmp != null && width > 0 && height > 0) {
            clampPan()
            val fit = min(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
            val dx = (width - bmp.width * fit) / 2f
            val dy = (height - bmp.height * fit) / 2f
            matrix.postScale(fit, fit)
            matrix.postTranslate(dx, dy)
            matrix.postScale(userScale, userScale)
            matrix.postTranslate(panX, panY)
        }
        onZoomChanged?.invoke(userScale)
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (bitmap == null) return false
        if (event.pointerCount > 1 || userScale > 1.01f) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        gestureDetector.onTouchEvent(event)
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                lastX = event.x
                lastY = event.y
                dragging = true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging && !scaleDetector.isInProgress && userScale > 1.01f) {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        val x = event.getX(idx)
                        val y = event.getY(idx)
                        panX += x - lastX
                        panY += y - lastY
                        lastX = x
                        lastY = y
                        updateMatrix()
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val pIdx = event.actionIndex
                if (event.getPointerId(pIdx) == activePointerId) {
                    val newIdx = if (pIdx == 0) 1 else 0
                    if (newIdx < event.pointerCount) {
                        activePointerId = event.getPointerId(newIdx)
                        lastX = event.getX(newIdx)
                        lastY = event.getY(newIdx)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                activePointerId = MotionEvent.INVALID_POINTER_ID
                if (userScale <= 1.01f) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        canvas.drawBitmap(bmp, matrix, paint)
    }
}
