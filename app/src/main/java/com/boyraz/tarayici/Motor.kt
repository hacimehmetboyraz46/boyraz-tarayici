package com.boyraz.tarayici

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.ScreenLength
import org.mozilla.geckoview.WebExtension

/**
 * Bir sekmenin sayfa motoru. Telefonda Firefox (GeckoMotor), TV'de cihazın kendi motoru (WebMotor):
 * Firefox'un altı ayrı süreci TV'nin işlemcisine ve belleğine ağır geliyor, sayfa açılmadan takılıyordu.
 */
interface Motor {
    val view: View
    val isOpen: Boolean
    var ua: String?
    fun open()
    fun close()
    fun show(box: ViewGroup)
    fun hide(box: ViewGroup)
    fun setActive(on: Boolean)
    fun loadUri(u: String)
    fun reload()
    fun goBack()
    fun goForward()
    fun exitFullScreen()
    /** Kayıtlı sayfa geçmişini geri yükler; kayıt bu motora ait değilse false. */
    fun restore(state: String, url: String): Boolean
    fun state(): String?
    fun scrollBy(dx: Float, dy: Float)
    fun touch(ev: MotionEvent)
    fun hover(ev: MotionEvent)
    /** Sayfadaki yardımcı betiğe komut; yardımcı yoksa false. */
    fun post(o: JSONObject): Boolean
}

class GeckoMotor(val s: GeckoSession, private val gv: GeckoView, private val rt: () -> GeckoRuntime) : Motor {
    var port: WebExtension.Port? = null
    /** Motorun bildirdiği son sayfa geçmişi. */
    var last: String? = null

    override val view: View get() = gv
    override val isOpen: Boolean get() = s.isOpen
    override var ua: String?
        get() = s.settings.userAgentOverride
        set(v) { s.settings.userAgentOverride = v }

    override fun open() { s.open(rt()) }
    override fun close() = s.close()

    override fun show(box: ViewGroup) {
        if (gv.parent == null) box.addView(gv, 0, ViewGroup.LayoutParams(-1, -1))
        if (gv.session === s) return
        try { gv.releaseSession() } catch (_: Exception) {}
        gv.setSession(s)
    }

    override fun hide(box: ViewGroup) {
        if (gv.session === s) try { gv.releaseSession() } catch (_: Exception) {}
    }

    override fun setActive(on: Boolean) = s.setActive(on)
    override fun loadUri(u: String) = s.loadUri(u)
    override fun reload() = s.reload()
    override fun goBack() = s.goBack()
    override fun goForward() = s.goForward()
    override fun exitFullScreen() = s.exitFullScreen()

    override fun restore(state: String, url: String): Boolean {
        val st = try { GeckoSession.SessionState.fromString(state) } catch (_: Exception) { null } ?: return false
        s.restoreState(st)
        return true
    }

    override fun state(): String? = last

    override fun scrollBy(dx: Float, dy: Float) = s.panZoomController.scrollBy(
        ScreenLength.fromPixels(dx.toDouble()), ScreenLength.fromPixels(dy.toDouble())
    )

    override fun touch(ev: MotionEvent) { s.panZoomController.onTouchEvent(ev) }
    override fun hover(ev: MotionEvent) { s.panZoomController.onMotionEvent(ev) }

    override fun post(o: JSONObject): Boolean {
        val p = port ?: return false
        return try { p.postMessage(o); true } catch (_: Exception) { false }
    }
}
