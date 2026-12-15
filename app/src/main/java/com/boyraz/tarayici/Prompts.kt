package com.boyraz.tarayici

import android.app.Activity
import android.app.AlertDialog
import android.widget.EditText
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

/** Sitelerin uyarı, onay ve açılır liste (select) pencereleri. */
class Prompts(private val a: Activity) : PromptDelegate {

    private fun dialog() = AlertDialog.Builder(a, R.style.Dialog_Boyraz)

    override fun onAlertPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.AlertPrompt,
    ): GeckoResult<PromptResponse> {
        val r = GeckoResult<PromptResponse>()
        dialog().setTitle(prompt.title).setMessage(prompt.message)
            .setPositiveButton("Tamam", null)
            .setOnDismissListener { r.complete(prompt.dismiss()) }
            .show()
        return r
    }

    override fun onButtonPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.ButtonPrompt,
    ): GeckoResult<PromptResponse> {
        val r = GeckoResult<PromptResponse>()
        var done = false
        dialog().setTitle(prompt.title).setMessage(prompt.message)
            .setPositiveButton("Tamam") { _, _ ->
                done = true; r.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE))
            }
            .setNegativeButton("Vazgeç") { _, _ ->
                done = true; r.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE))
            }
            .setOnDismissListener { if (!done) r.complete(prompt.dismiss()) }
            .show()
        return r
    }

    override fun onTextPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.TextPrompt,
    ): GeckoResult<PromptResponse> {
        val r = GeckoResult<PromptResponse>()
        val input = EditText(a).apply { setText(prompt.defaultValue ?: "") }
        var done = false
        dialog().setTitle(prompt.title).setMessage(prompt.message).setView(input)
            .setPositiveButton("Tamam") { _, _ ->
                done = true; r.complete(prompt.confirm(input.text.toString()))
            }
            .setNegativeButton("Vazgeç", null)
            .setOnDismissListener { if (!done) r.complete(prompt.dismiss()) }
            .show()
        return r
    }

    override fun onBeforeUnloadPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.BeforeUnloadPrompt,
    ): GeckoResult<PromptResponse> = GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))

    override fun onRepostConfirmPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.RepostConfirmPrompt,
    ): GeckoResult<PromptResponse> = GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))

    override fun onChoicePrompt(
        session: GeckoSession,
        prompt: PromptDelegate.ChoicePrompt,
    ): GeckoResult<PromptResponse> {
        val r = GeckoResult<PromptResponse>()
        // Gruplu listeleri (optgroup) düzleştir
        val flat = mutableListOf<PromptDelegate.ChoicePrompt.Choice>()
        fun walk(items: Array<PromptDelegate.ChoicePrompt.Choice>?) {
            items?.forEach { c ->
                if (c.items != null) walk(c.items) else if (!c.separator && !c.disabled) flat.add(c)
            }
        }
        walk(prompt.choices)
        val labels = flat.map { it.label }.toTypedArray()
        var done = false
        val b = dialog().setTitle(prompt.title ?: prompt.message)
        if (prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
            val checked = BooleanArray(flat.size) { flat[it].selected }
            b.setMultiChoiceItems(labels, checked) { _, i, on -> checked[i] = on }
                .setPositiveButton("Tamam") { _, _ ->
                    done = true
                    r.complete(prompt.confirm(flat.filterIndexed { i, _ -> checked[i] }.map { it.id }.toTypedArray()))
                }
                .setNegativeButton("Vazgeç", null)
        } else {
            val sel = flat.indexOfFirst { it.selected }
            b.setSingleChoiceItems(labels, sel) { d, i ->
                done = true
                r.complete(prompt.confirm(flat[i].id))
                d.dismiss()
            }
        }
        b.setOnDismissListener { if (!done) r.complete(prompt.dismiss()) }.show()
        return r
    }
}
