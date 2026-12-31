package com.boyraz.tarayici

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator

/** TV kumandasıyla gezen fare imleci (ok). Ucu [cx],[cy] noktasındadır. */
class CursorView(ctx: Context, attrs: AttributeSet?) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    var cx = -1f
        private set
    var cy = -1f
        private set

    /** Kayarken varacağı yer; art arda basışta sonraki adım buradan hesaplanır. */
    var hx = -1f
        private set
    var hy = -1f
        private set

    /** Tam ekran video: hareketsiz kalınca kaybolur. Sayfada hep görünür. */
    var uyusun = false
    private var pressed = false
    private var anim: ValueAnimator? = null

    // 12 x 19 birimlik bilinen fare oku.
    private val ok = Path().apply {
        val b = 1.55f * d
        val n = floatArrayOf(0f, 0f, 0f, 17f, 3.9f, 13.4f, 6.5f, 19.4f, 9.2f, 18.2f, 6.7f, 12.4f, 12f, 12.4f)
        moveTo(n[0] * b, n[1] * b)
        for (i in 2 until n.size step 2) lineTo(n[i] * b, n[i + 1] * b)
        close()
    }
    private val golge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x40000000; style = Paint.Style.STROKE; strokeWidth = 6 * d; strokeJoin = Paint.Join.ROUND
    }
    private val kenar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF14161F.toInt(); style = Paint.Style.STROKE; strokeWidth = 3 * d; strokeJoin = Paint.Join.ROUND
    }
    private val ic = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val fade = Runnable { animate().alpha(0f).setDuration(300).start() }

    init {
        isFocusable = false
        isClickable = false
    }

    private fun koy(x: Float, y: Float) {
        cx = x.coerceIn(0f, (width - 1).coerceAtLeast(1).toFloat())
        cy = y.coerceIn(0f, (height - 1).coerceAtLeast(1).toFloat())
        invalidate()
    }

    fun place(x: Float, y: Float) {
        durdur()
        koy(x, y)
        hx = cx
        hy = cy
        wake()
    }

    /** Noktaya kısa bir kayışla gider. */
    fun glide(x: Float, y: Float, bitti: () -> Unit) {
        durdur()
        wake()
        hx = x
        hy = y
        val x0 = cx
        val y0 = cy
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 110
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                val f = it.animatedValue as Float
                koy(x0 + (x - x0) * f, y0 + (y - y0) * f)
                if (f >= 1f) bitti()
            }
            start()
        }
    }

    fun durdur() {
        anim?.cancel()
        anim = null
        hx = cx
        hy = cy
    }

    /** Animasyon sürerken OK'a basılırsa varacağı yere basılsın. */
    fun var_() { if (anim?.isRunning == true) place(hx, hy) }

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

    fun wake() {
        removeCallbacks(fade)
        animate().cancel()
        alpha = 1f
        if (uyusun) postDelayed(fade, 3000)
    }

    /** Tam ekran açıldı: hemen çekilir, yukarı/aşağı basınca döner. */
    fun gizle() {
        uyusun = true
        removeCallbacks(fade)
        animate().cancel()
        alpha = 0f
    }

    override fun onDraw(c: Canvas) {
        if (cx < 0) return
        c.save()
        c.translate(cx, cy)
        if (pressed) c.scale(0.84f, 0.84f)
        c.drawPath(ok, golge)
        c.drawPath(ok, kenar)
        c.drawPath(ok, ic)
        c.restore()
    }
}
