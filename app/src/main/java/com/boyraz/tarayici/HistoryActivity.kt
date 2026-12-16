package com.boyraz.tarayici

import android.app.Activity
import android.app.AlertDialog
import android.app.UiModeManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Chrome'daki gibi tam ekran geçmiş: arama, günlere göre gruplar, tek tek silme. */
class HistoryActivity : Activity() {

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_MODE = "mode"   // "cur", "new", "priv"
        /** true ise geçmiş yerine "Kaydettiğim sayfalar" gösterilir. */
        const val EXTRA_SAVED = "saved"
    }

    private val tr = Locale("tr", "TR")
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * d).toInt()
    private var isTv = false
    private var saved = false

    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private lateinit var empty: TextView
    private lateinit var font: Typeface
    private lateinit var fontBold: Typeface

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = getSystemService(UI_MODE_SERVICE) as UiModeManager
        isTv = ui.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        saved = intent.getBooleanExtra(EXTRA_SAVED, false)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        font = resources.getFont(R.font.inter_medium)
        fontBold = resources.getFont(R.font.inter_xbold)

        val side = if (isTv) dp(96) else dp(16)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundResource(R.drawable.home_bg)
        }

        // Üst çubuk: geri, başlık, temizle
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(side - dp(6), dp(if (isTv) 26 else 10), side, dp(10))
        }
        top.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            setBackgroundResource(R.drawable.btn_plain)
            contentDescription = "Geri"
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(52), dp(52)))
        top.addView(TextView(this).apply {
            text = if (saved) "Kaydettiğim sayfalar" else "Geçmiş"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            typeface = fontBold
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isTv) 28f else 24f)
            setPadding(dp(10), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(TextView(this).apply {
            text = "Verileri temizle"
            typeface = fontBold
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(getColor(R.color.accent_soft))
            setBackgroundResource(R.drawable.btn_plain)
            isFocusable = true
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { clearDialog() }
            if (saved) visibility = View.GONE
        })
        root.addView(top)

        // Arama kutusu
        search = EditText(this).apply {
            hint = if (saved) "Kaydettiklerinde ara" else "Geçmişte ara"
            setBackgroundResource(R.drawable.search_bg)
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
            compoundDrawablePadding = dp(12)
            setPadding(dp(20), 0, dp(20), 0)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = font
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = render()
            })
        }
        root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)).apply {
            setMargins(side, dp(4), side, dp(10))
        })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(side - dp(8), 0, side - dp(8), dp(32))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        empty = TextView(this).apply {
            setTextColor(getColor(R.color.muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(80), dp(24), dp(24))
            visibility = View.GONE
        }
        col.addView(list)
        col.addView(empty)
        scroll.addView(col)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        render()
        if (isTv) list.post { firstRow()?.requestFocus() }
    }

    private fun firstRow(): View? {
        for (i in 0 until list.childCount) {
            val v = list.getChildAt(i)
            if (v.isFocusable) return v
        }
        return null
    }

    // ------------------------------------------------------------ liste

    private fun dayKey(t: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = t
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun dayLabel(day: Long): String {
        val today = dayKey(System.currentTimeMillis())
        val date = SimpleDateFormat("d MMMM yyyy, EEEE", tr).format(Date(day))
        val l = when (day) {
            today -> "Bugün · $date"
            dayKey(today - 12 * 3600_000L) -> "Dün · $date"
            else -> date
        }
        return if (saved) "Kaydedildi: $l" else l
    }

    private fun render() {
        list.removeAllViews()
        val q = search.text.toString().trim().lowercase(tr)
        val items = (if (saved) Saved.load(this) else History.load(this)).filter {
            q.isEmpty() || it.title.lowercase(tr).contains(q) || it.url.lowercase(tr).contains(q)
        }
        if (items.isEmpty()) {
            empty.visibility = View.VISIBLE
            empty.text = when {
                q.isNotEmpty() -> "“$q” için sonuç yok."
                saved -> "Henüz kaydettiğin sayfa yok.\nBir sayfadayken ⋮ menüden “Bu sayfayı kaydet”e dokun."
                else -> "Henüz geçmiş yok.\nGezdiğin sayfalar burada görünür."
            }
            return
        }
        empty.visibility = View.GONE
        val hm = SimpleDateFormat("HH:mm", tr)
        var lastDay = -1L
        items.forEach { v ->
            val day = dayKey(v.time)
            if (day != lastDay) {
                lastDay = day
                list.addView(header(dayLabel(day)))
            }
            list.addView(row(v, hm.format(Date(v.time))))
        }
    }

    private fun header(label: String) = TextView(this).apply {
        text = label
        typeface = fontBold
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(getColor(R.color.accent_soft))
        setPadding(dp(14), dp(22), dp(14), dp(8))
    }

    private val palette = intArrayOf(
        0xFF5B6CFF.toInt(), 0xFFE5487A.toInt(), 0xFF22B59A.toInt(),
        0xFFF2A33A.toInt(), 0xFF8E5BFF.toInt(), 0xFF2F9BEA.toInt(),
    )

    private fun row(v: Visit, time: String): View {
        val host = History.host(v.url)
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.row_bg)
            isFocusable = true
            isClickable = true
            setPadding(dp(14), dp(10), dp(6), dp(10))
            setOnClickListener { open(v.url, "cur") }
            setOnLongClickListener { rowMenu(v); true }
        }
        // Sitenin baş harfi, renkli yuvarlak içinde
        val letter = host.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "•"
        r.addView(TextView(this).apply {
            text = letter
            typeface = fontBold
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette[Math.floorMod(host.hashCode(), palette.size)])
            }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(8), 0)
        }
        texts.addView(TextView(this).apply {
            text = History.cleanTitle(v)
            typeface = font
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        texts.addView(TextView(this).apply {
            text = "$host · $time"
            setTextColor(getColor(R.color.muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        })
        r.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        r.addView(TextView(this).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setBackgroundResource(R.drawable.btn_plain)
            isFocusable = true
            contentDescription = if (saved) "Kaydedilenlerden çıkar" else "Geçmişten sil"
            setOnClickListener { remove(v, r) }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        return r
    }

    private fun remove(v: Visit, r: View) {
        val i = list.indexOfChild(r)
        drop(v.url)
        render()
        // TV'de odak kaybolmasın: aynı sıradaki satıra geç
        if (isTv) {
            var j = i.coerceAtMost(list.childCount - 1)
            while (j >= 0 && !list.getChildAt(j).isFocusable) j--
            (if (j >= 0) list.getChildAt(j) else firstRow() ?: search).requestFocus()
        }
    }

    private fun rowMenu(v: Visit) {
        val acts = listOf<Pair<String, () -> Unit>>(
            "Aç" to { open(v.url, "cur") },
            "Yeni sekmede aç" to { open(v.url, "new") },
            "Gizli sekmede aç" to { open(v.url, "priv") },
            "Bağlantıyı kopyala" to {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("adres", v.url))
                Toast.makeText(this, "Kopyalandı", Toast.LENGTH_SHORT).show()
            },
            (if (saved) "Kaydedilenlerden çıkar" else "Geçmişten sil") to { drop(v.url); render() },
        )
        AlertDialog.Builder(this, R.style.Dialog_Boyraz)
            .setTitle(History.cleanTitle(v))
            .setItems(acts.map { it.first }.toTypedArray()) { _, i -> acts[i].second() }
            .show()
    }

    private fun drop(url: String) = if (saved) Saved.remove(this, url) else History.remove(this, url)

    private fun clearDialog() {
        val now = System.currentTimeMillis()
        val opts = listOf(
            "Son 1 saat" to now - 3600_000L,
            "Son 24 saat" to now - 24 * 3600_000L,
            "Son 7 gün" to now - 7 * 24 * 3600_000L,
            "Tüm zamanlar" to 0L,
        )
        AlertDialog.Builder(this, R.style.Dialog_Boyraz)
            .setTitle("Geçmişi temizle")
            .setItems(opts.map { it.first }.toTypedArray()) { _, i ->
                History.clearSince(this, opts[i].second)
                render()
                Toast.makeText(this, "Geçmiş temizlendi", Toast.LENGTH_SHORT).show()
                if (isTv) (firstRow() ?: search).requestFocus()
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    private fun open(url: String, mode: String) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_URL, url).putExtra(EXTRA_MODE, mode))
        finish()
    }
}
