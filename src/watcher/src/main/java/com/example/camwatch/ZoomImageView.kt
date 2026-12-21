package com.example.camwatch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ImageView

/** Картинка с увеличением щипком, перетаскиванием и двойным касанием. */
class ZoomImageView(ctx: Context) : ImageView(ctx) {
    private val m = Matrix()
    private val v = FloatArray(9)
    private var scale = 1f          // относительный масштаб: 1 — картинка вписана в экран

    private val sg = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoomBy(d.scaleFactor, d.focusX, d.focusY)
            return true
        }
    })

    private val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            m.postTranslate(-dx, -dy)
            fix()
            imageMatrix = m
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scale > 1.05f) reset() else zoomBy(3f, e.x, e.y)
            return true
        }
    })

    init { scaleType = ScaleType.MATRIX }

    override fun setImageBitmap(bm: Bitmap?) {
        super.setImageBitmap(bm)
        post { reset() }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        reset()
    }

    private fun reset() {
        val d = drawable ?: return
        if (width == 0 || height == 0) return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        val base = minOf(width / dw, height / dh)
        m.reset()
        m.postScale(base, base)
        m.postTranslate((width - dw * base) / 2f, (height - dh * base) / 2f)
        scale = 1f
        imageMatrix = m
    }

    private fun zoomBy(f: Float, px: Float, py: Float) {
        val target = (scale * f).coerceIn(1f, 10f)
        val real = target / scale
        m.postScale(real, real, px, py)
        scale = target
        fix()
        imageMatrix = m
    }

    /** Не даём увести картинку за край. */
    private fun fix() {
        val d = drawable ?: return
        m.getValues(v)
        val s = v[Matrix.MSCALE_X]
        val tx = v[Matrix.MTRANS_X]
        val ty = v[Matrix.MTRANS_Y]
        val w = d.intrinsicWidth * s
        val h = d.intrinsicHeight * s
        val nx = if (w <= width) (width - w) / 2f else tx.coerceIn(width - w, 0f)
        val ny = if (h <= height) (height - h) / 2f else ty.coerceIn(height - h, 0f)
        m.postTranslate(nx - tx, ny - ty)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        sg.onTouchEvent(e)
        if (!sg.isInProgress) gd.onTouchEvent(e)
        return true
    }
}
