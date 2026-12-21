package com.boyraz.tarayici

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** TV kumandası için ekranda gezen imleç (fare oku yerine sarı halka). */
class CursorView(ctx: Context, attrs: AttributeSet?) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    var cx = -1f
        private set
    var cy = -1f
        private set
    private var pressed = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC7B88FF.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0B1026.toInt(); style = Paint.Style.STROKE; strokeWidth = 3 * d
    }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x88FFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 6 * d
    }
    private val fade = Runnable { animate().alpha(0f).setDuration(400).start() }

    init {
        isFocusable = false
        isClickable = false
    }

    fun place(x: Float, y: Float) {
        cx = x.coerceIn(0f, (width - 1).coerceAtLeast(1).toFloat())
        cy = y.coerceIn(0f, (height - 1).coerceAtLeast(1).toFloat())
        wake()
        invalidate()
    }

    /** İmleç ekranda görünmüyor mu (hiç kullanılmadı ya da kayboldu)? */
    fun faded(): Boolean = cx < 0 || visibility != VISIBLE || alpha < 0.5f

    fun centerIfUnset() {
        if (cx < 0 && width > 0) place(width / 2f, height / 2f)
    }

    fun setPressed2(p: Boolean) {
        pressed = p
        wake()
        invalidate()
    }

    /** Hareket edince görünür, 4 sn hareketsiz kalınca (video izlerken) kaybolur. */
    fun wake() {
        removeCallbacks(fade)
        animate().cancel()
        alpha = 1f
        postDelayed(fade, 4000)
    }

    override fun onDraw(c: Canvas) {
        if (cx < 0) return
        val r = (if (pressed) 9 else 12) * d
        c.drawCircle(cx, cy, r + 2 * d, halo)
        c.drawCircle(cx, cy, r, fill)
        c.drawCircle(cx, cy, r, ring)
    }
}
