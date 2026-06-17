package com.remotedesktop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs

/**
 * Displays the remote screen bitmap and translates touch gestures into
 * remote mouse/keyboard events.
 *
 * Gesture mappings:
 *   Single finger drag  → mousemove (+ mousedown/up for drags)
 *   Single tap          → left click
 *   Double tap          → double click
 *   Long press          → right click
 *   Two-finger scroll   → scroll wheel
 *   Pinch               → Ctrl+scroll (zoom)
 */
class RemoteDesktopView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var wsManager: WebSocketManager? = null

    private var frameBitmap: Bitmap? = null
    private val drawMatrix = Matrix()
    private val srcRect = RectF()
    private val dstRect = RectF()

    // Paint for "no signal" text
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 48f
        textAlign = Paint.Align.CENTER
    }

    // Track finger-down position to distinguish tap vs drag
    private var pointerDownX = 0f
    private var pointerDownY = 0f
    private var isDragging = false
    private val DRAG_THRESHOLD_PX = 10f

    // Two-pointer tracking for scroll
    private var prevTwoFingerY = 0f
    private var twoFingerActive = false

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val (nx, ny) = viewToNorm(e.x, e.y)
            wsManager?.sendClick(nx, ny)
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            val (nx, ny) = viewToNorm(e.x, e.y)
            wsManager?.sendDoubleClick(nx, ny)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val (nx, ny) = viewToNorm(e.x, e.y)
            wsManager?.sendRightClick(nx, ny)
        }
    })

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            // pinch → ctrl+scroll to zoom on remote
            val factor = detector.scaleFactor
            val clicks = if (factor > 1f) 3 else -3
            wsManager?.sendScroll(clicks)
            return true
        }
    })

    // ── Public API ────────────────────────────────────────────────────────────

    fun updateFrame(bitmap: Bitmap) {
        val old = frameBitmap
        frameBitmap = bitmap
        old?.recycle()
        invalidate()
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = frameBitmap
        if (bmp == null || bmp.isRecycled) {
            canvas.drawColor(Color.BLACK)
            canvas.drawText("Connecting…", width / 2f, height / 2f, textPaint)
            return
        }

        // Scale-to-fit preserving aspect ratio
        srcRect.set(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat())
        val viewAspect  = width.toFloat() / height
        val frameAspect = bmp.width.toFloat() / bmp.height

        val dstW: Float
        val dstH: Float
        if (frameAspect > viewAspect) {
            dstW = width.toFloat()
            dstH = width / frameAspect
        } else {
            dstH = height.toFloat()
            dstW = height * frameAspect
        }
        val left = (width - dstW) / 2f
        val top  = (height - dstH) / 2f
        dstRect.set(left, top, left + dstW, top + dstH)

        drawMatrix.setRectToRect(srcRect, dstRect, Matrix.ScaleToFit.FILL)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(bmp, drawMatrix, null)
    }

    // ── Touch handling ────────────────────────────────────────────────────────

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)

        val pointerCount = event.pointerCount

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointerDownX = event.x
                pointerDownY = event.y
                isDragging = false
                twoFingerActive = false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (pointerCount == 2) {
                    twoFingerActive = true
                    prevTwoFingerY = (event.getY(0) + event.getY(1)) / 2f
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (pointerCount == 2 && twoFingerActive) {
                    // Two-finger → scroll
                    val midY = (event.getY(0) + event.getY(1)) / 2f
                    val delta = midY - prevTwoFingerY
                    if (abs(delta) > 15f) {
                        wsManager?.sendScroll(if (delta > 0) 3 else -3)
                        prevTwoFingerY = midY
                    }
                } else if (pointerCount == 1) {
                    val dx = abs(event.x - pointerDownX)
                    val dy = abs(event.y - pointerDownY)
                    if (!isDragging && (dx > DRAG_THRESHOLD_PX || dy > DRAG_THRESHOLD_PX)) {
                        isDragging = true
                        val (nx, ny) = viewToNorm(pointerDownX, pointerDownY)
                        wsManager?.sendMouseDown(nx, ny)
                    }
                    if (isDragging) {
                        val (nx, ny) = viewToNorm(event.x, event.y)
                        wsManager?.sendMouseMove(nx, ny)
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    val (nx, ny) = viewToNorm(event.x, event.y)
                    wsManager?.sendMouseUp(nx, ny)
                    isDragging = false
                }
                twoFingerActive = false
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount <= 2) twoFingerActive = false
            }
        }

        return true
    }

    // ── Coordinate mapping ────────────────────────────────────────────────────

    /** Maps a view-space point to normalised [0,1] remote-screen coordinates. */
    private fun viewToNorm(vx: Float, vy: Float): Pair<Float, Float> {
        val bmp = frameBitmap ?: return Pair(0f, 0f)

        val frameAspect = bmp.width.toFloat() / bmp.height
        val viewAspect  = width.toFloat() / height

        val dstW: Float
        val dstH: Float
        if (frameAspect > viewAspect) {
            dstW = width.toFloat()
            dstH = width / frameAspect
        } else {
            dstH = height.toFloat()
            dstW = height * frameAspect
        }
        val left = (width - dstW) / 2f
        val top  = (height - dstH) / 2f

        val nx = ((vx - left) / dstW).coerceIn(0f, 1f)
        val ny = ((vy - top)  / dstH).coerceIn(0f, 1f)
        return Pair(nx, ny)
    }
}
