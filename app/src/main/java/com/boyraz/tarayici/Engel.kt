package com.boyraz.tarayici

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * TV'nin hafif reklam engeli. uBO Lite kurallarının derlenmiş hâlini (assets/engel/engel.bin,
 * araclar/kurallar.mjs üretir) belleğe açmadan, dosyanın içinde arayarak okur.
 */
class Engel(b: ByteBuffer) {
    companion object {
        const val MAIN = 1
        const val FRAME = 2
        const val CSS = 4
        const val SCRIPT = 8
        const val IMAGE = 16
        const val FONT = 32
        const val XHR = 128
        const val PING = 256
        const val MEDIA = 512
        const val OTHER = 2048

        const val ALLOW = -1
        const val BLOCK = -2

        fun hash(s: String, from: Int = 0, to: Int = s.length): Long {
            var h = -0x340d631b7bdddcdbL
            for (i in from until to) h = (h xor s[i].code.toLong()) * 0x100000001b3L
            return h and Long.MAX_VALUE
        }

        private fun hashAdd(h: Long, c: Char): Long = (h xor c.code.toLong()) * 0x100000001b3L

        fun hostOf(url: String): String {
            val a = url.indexOf("://")
            if (a < 0) return ""
            var s = a + 3
            var e = s
            while (e < url.length && url[e] != '/' && url[e] != '?' && url[e] != '#') e++
            val at = url.lastIndexOf('@', e - 1)
            if (at in s until e) s = at + 1
            val colon = url.indexOf(':', s)
            if (colon in s until e) e = colon
            return url.substring(s, e).lowercase()
        }
    }

    private val d: ByteBuffer = b.duplicate().order(ByteOrder.LITTLE_ENDIAN)
    private fun head(i: Int) = d.getInt(8 + 4 * i)

    private val psl = head(0)
    private val any = head(1)
    private val third = head(2)
    private val rules = head(3) + 8
    private val byToken = head(4)
    private val byReq = head(5)
    private val byInit = head(6)
    private val loose = head(7)
    private val cssHost = head(8)
    private val cssRegex = head(9)
    private val genMap = head(10)
    private val genHigh = head(11)
    private val genExc = head(12)
    private val fnTable = head(13)
    private val calls = head(14)
    private val callHost = head(15)
    private val callRegex = head(16)
    private val war = head(17)

    /** Listenin derlendiği an (1970'ten beri dakika); yenisini eskisinden ayırmak için. */
    val tarih = head(18)

    init {
        require(d.getInt(0) == 0x31474e45 && d.getInt(4) == 1) { "engel.bin tanınmadı" }
    }

    // ------------------------------------------------ dosya okuma

    private fun str(p: Int): String {
        val n = d.getInt(p)
        val a = ByteArray(n)
        val c = d.duplicate()
        c.position(p + 4)
        c.get(a)
        return String(a, Charsets.UTF_8)
    }

    /** Sıralı özet dizisinde arar; yoksa -1. */
    private fun find(base: Int, n: Int, key: Long): Int {
        var l = 0
        var r = n - 1
        while (l <= r) {
            val m = (l + r) ushr 1
            val v = d.getLong(base + 8 * m)
            if (v == key) return m
            if (v < key) l = m + 1 else r = m - 1
        }
        return -1
    }

    private fun inSet(p: Int, key: Long) = find(p + 8, d.getInt(p), key) >= 0

    private inline fun each(idx: Int, key: Long, f: (Int) -> Unit) {
        val n = d.getInt(idx)
        val i = find(idx + 8, n, key)
        if (i < 0) return
        val starts = idx + 8 + 8 * n
        val vals = starts + 4 * (n + 1)
        for (k in d.getInt(starts + 4 * i) until d.getInt(starts + 4 * i + 4)) f(d.getInt(vals + 4 * k))
    }

    /** a.b.c → özetleri [a.b.c, b.c, c]. */
    private fun suffixes(h: String): LongArray {
        if (h.isEmpty()) return LongArray(0)
        var n = 1
        for (c in h) if (c == '.') n++
        val out = LongArray(n)
        var from = 0
        for (i in 0 until n) {
            out[i] = hash(h, from)
            from = h.indexOf('.', from) + 1
        }
        return out
    }

    /** Sitenin ana adı: m.haber.com.tr → haber.com.tr */
    fun site(h: String): String {
        if (h.isEmpty() || h[0] == '[' || h.last().isDigit()) return h
        val p = h.split('.')
        for (i in 0 until p.size - 1) {
            val rest = p.subList(i + 1, p.size).joinToString(".")
            if (!rest.contains('.') || inSet(psl, hash(rest))) return p.subList(i, p.size).joinToString(".")
            val up = p.subList(i + 2, p.size).joinToString(".")
            if (up.isNotEmpty() && inSet(psl, hash("$up/*"))) return p.subList(i, p.size).joinToString(".")
        }
        return h
    }

    // ------------------------------------------------ ağ istekleri

    private class Req(
        val url: String, val low: String, val hostAt: Int, val hostEnd: Int, val types: Int,
        val met: Int, val third: Boolean, val req: LongArray, val init: LongArray,
    )

    private val patterns = ConcurrentHashMap<Int, Pattern>()
    private val never = Pattern.compile("(?!)")

    /**
     * @param types olası istek türleri (tam bilinmiyorsa birden çok bit)
     * @param from isteği yapan sayfa/çerçeve ve üstteki sayfanın alan adları
     * @return ALLOW, BLOCK ya da yerine konacak dosyanın numarası (0 ve üstü)
     */
    fun check(url: String, types: Int, from: List<String>, method: String = "GET"): Int {
        val host = hostOf(url)
        if (host.isEmpty()) return ALLOW
        val low = url.lowercase()
        val at = low.indexOf("://") + 3
        val s = site(host)
        val by = from.filter { it.isNotEmpty() }
        val q = Req(
            url, low, at, (at + host.length).coerceAtMost(low.length), types,
            when (method) { "GET" -> 1; "POST" -> 2; else -> 4 },
            by.isNotEmpty() && site(by[0]) != s,
            suffixes(host),
            by.flatMap { suffixes(it).asList() }.toLongArray(),
        )
        var best = 0 // öncelik * 4 + sıra (izin 2, engel 1, yönlendirme 0)
        var ans = ALLOW
        if (types and MAIN.inv() != 0) for (h in q.req) {
            if (inSet(any, h) || q.third && inSet(third, h)) { best = 41; ans = BLOCK; break }
        }
        fun tryRule(i: Int) {
            val p = rules + 32 * i
            val act = d.get(p).toInt()
            val score = d.get(p + 1).toInt() * 4 + (if (act == 1) 2 else if (act == 0) 1 else 0)
            if (score <= best || !match(p, i, q)) return
            best = score
            ans = when (act) { 1 -> ALLOW; 0 -> BLOCK; else -> d.getInt(p + 8) }
        }
        for (h in q.req) each(byReq, h) { tryRule(it) }
        for (h in q.init) each(byInit, h) { tryRule(it) }
        for (k in 0 until d.getInt(loose)) tryRule(d.getInt(loose + 4 + 4 * k))
        // Adresin parçaları (harf/rakam dizileri) → o parçayı içeren kurallar.
        var h = 0L
        var on = false
        for (i in at..low.length) {
            val c = if (i < low.length) low[i] else ' '
            if (c in 'a'..'z' || c in '0'..'9' || c == '%') {
                if (!on) { on = true; h = -0x340d631b7bdddcdbL }
                h = hashAdd(h, c)
            } else if (on) {
                on = false
                each(byToken, h and Long.MAX_VALUE) { tryRule(it) }
            }
        }
        return ans
    }

    private fun anyIn(listAt: Int, a: LongArray): Boolean = a.any { inSet(listAt, it) }

    private fun match(p: Int, i: Int, q: Req): Boolean {
        if (d.getShort(p + 2).toInt() and q.types == 0) return false
        val party = d.get(p + 4).toInt()
        if (party == 1 && q.third || party == 2 && !q.third) return false
        val met = d.get(p + 6).toInt()
        if (met != 0 && met and q.met == 0) return false
        var l = d.getInt(p + 16)
        if (l != 0 && !anyIn(l, q.init)) return false
        l = d.getInt(p + 20)
        if (l != 0 && anyIn(l, q.init)) return false
        l = d.getInt(p + 24)
        if (l != 0 && !anyIn(l, q.req)) return false
        l = d.getInt(p + 28)
        if (l != 0 && anyIn(l, q.req)) return false
        val fl = d.get(p + 5).toInt()
        if (fl and 32 == 0) return true
        val pat = d.getInt(p + 12)
        if (fl and 8 != 0) {
            val re = patterns.getOrPut(i) {
                try { Pattern.compile(str(pat), if (fl and 16 != 0) 0 else Pattern.CASE_INSENSITIVE) }
                catch (_: Exception) { never }
            }
            return re.matcher(q.url).find()
        }
        val u = if (fl and 16 != 0) q.url else q.low
        val a = pat + 4
        val e = a + d.getInt(pat)
        val toEnd = fl and 4 != 0
        if (fl and 2 != 0) return glob(u, 0, a, e, toEnd)
        if (fl and 1 != 0) {
            // "||": alan adının başı ya da bir noktadan sonrası
            var s = q.hostAt
            while (true) {
                if (glob(u, s, a, e, toEnd)) return true
                val dot = u.indexOf('.', s)
                if (dot < 0 || dot >= q.hostEnd) return false
                s = dot + 1
            }
        }
        val first = d.get(a).toInt().toChar()
        for (s in u.indices) {
            if ((first == '^' || u[s] == first) && glob(u, s, a, e, toEnd)) return true
        }
        return false
    }

    /** Kalıbı adresin s konumundan başlayarak dener: "*" her şey, "^" ayraç ya da adresin sonu. */
    private fun glob(u: String, s0: Int, a: Int, e: Int, toEnd: Boolean): Boolean {
        var s = s0
        var p = a
        var starP = -1
        var starS = 0
        while (true) {
            if (p == e) {
                if (!toEnd || s >= u.length) return true
            } else {
                val c = d.get(p).toInt().toChar()
                if (c == '*') { starP = ++p; starS = s; continue }
                if (s < u.length) {
                    if (c == u[s] || c == '^' && isSep(u[s])) { p++; s++; continue }
                } else if (c == '^') { p++; continue }
            }
            if (starP < 0 || ++starS > u.length) return false
            p = starP
            s = starS
        }
    }

    private fun isSep(c: Char) =
        !(c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-' || c == '.' || c == '%')

    /** Engellenen dosyanın yerine konacak zararsız içerik: tür ve veri. */
    fun substitute(n: Int): Pair<String, ByteArray> =
        str(d.getInt(war + 4 + 8 * n)) to str(d.getInt(war + 8 + 8 * n)).toByteArray(Charsets.ISO_8859_1)

    // ------------------------------------------------ görünüm

    /** Alan adının uBO'daki bütün yazılışları: tam ad, üst adlar, "*" ve "site.*" biçimleri. */
    private fun names(host: String): List<Long> {
        val out = ArrayList<Long>()
        suffixes(host).forEach { out.add(it) }
        out.add(hash("*"))
        val p = host.split('.')
        for (i in p.indices) for (j in i + 1 until p.size) out.add(hash(p.subList(i, j).joinToString(".") + ".*"))
        return out
    }

    private fun split(l: Iterable<String>): String {
        val hide = l.filter { it.isNotEmpty() && it[0] != '\u0001' }
        val rules = l.filter { it.isNotEmpty() && it[0] == '\u0001' }.map { it.substring(1) }
        // Tek bozuk seçici bütün kuralı düşürmesin diye küçük öbekler.
        return hide.chunked(20).joinToString("\n") { it.joinToString(",") + "{display:none!important}" } +
            "\n" + rules.joinToString("\n")
    }

    private fun exceptions(host: String): Set<String> {
        val s = HashSet<String>()
        for (h in names(host)) each(genExc, h) { p -> s.addAll(str(p).split('\n')) }
        return s
    }

    private fun minus(sel: String, exc: Set<String>): List<String> =
        sel.split(",\n").filter { it !in exc }

    /** Sayfa açılırken eklenecek stil: siteye özel gizlemeler + her sitede geçerli olanlar. */
    fun css(host: String): String {
        val add = LinkedHashSet<Int>()
        val del = HashSet<Int>()
        fun ref(n: Int) { if (n > 0) add.add(n) else del.add(-n) }
        for (h in names(host)) each(cssHost, h) { ref(it) }
        var p = cssRegex + 4
        repeat(d.getInt(cssRegex)) {
            val n = d.getInt(p + 8)
            if (host.contains(str(d.getInt(p))) && find(str(d.getInt(p + 4)), host)) {
                for (k in 0 until n) ref(d.getInt(p + 12 + 4 * k))
            }
            p += 12 + 4 * n
        }
        add.removeAll(del)
        val exc = exceptions(host)
        val high = (0 until d.getInt(genHigh)).flatMap { minus(str(d.getInt(genHigh + 4 + 4 * it)), exc) }
        return split(add.map { str(it) } + high)
    }

    /** Sayfada görülen sınıf/kimlik özetlerine karşılık gelen genel gizlemeler. */
    fun generic(host: String, hashes: IntArray): String {
        val exc = exceptions(host)
        val out = ArrayList<String>()
        for (h in hashes) each(genMap, h.toLong()) { p -> out.addAll(minus(str(p), exc)) }
        return if (out.isEmpty()) "" else split(out)
    }

    private fun find(re: String, s: String) = try { Pattern.compile(re).matcher(s).find() } catch (_: Exception) { false }

    // ------------------------------------------------ siteye özel betikler

    /** Bu sitede çalışacak uBO betikleri (YouTube reklamlarını kesenler gibi); yoksa boş. */
    fun script(host: String, path: String): String {
        val run = LinkedHashSet<Int>()
        val del = HashSet<Int>()
        fun ref(n: Int) { if (n > 0) run.add(n) else del.add(-n) }
        for (h in names(host)) each(callHost, h) { ref(it) }
        var p = callRegex + 4
        repeat(d.getInt(callRegex)) {
            val pn = d.getInt(p + 8)
            val n = d.getInt(p + 12)
            if (host.contains(str(d.getInt(p))) && find(str(d.getInt(p + 4)), host) && (pn == 0 || find(str(pn), path))) {
                for (k in 0 until n) ref(d.getInt(p + 16 + 4 * k))
            }
            p += 16 + 4 * n
        }
        run.removeAll(del)
        if (run.isEmpty()) return ""
        val fnN = d.getInt(fnTable)
        val deps = fnTable + 4 + 16 * fnN
        val use = arrayOf(java.util.TreeSet<Int>(), java.util.TreeSet<Int>())
        val body = arrayOf(StringBuilder(), StringBuilder())
        val names = HashMap<Int, String>()
        fun need(f: Int) {
            val r = fnTable + 4 + 16 * f
            if (!use[d.getInt(r + 4)].add(f)) return
            val a = d.getInt(r + 8)
            for (k in a until a + d.getInt(r + 12)) need(d.getInt(deps + 4 * k))
        }
        for (c in run) {
            val f = d.getInt(calls + 4 + 8 * (c - 1))
            if (f < 0) continue
            need(f)
            val r = fnTable + 4 + 16 * f
            val name = names.getOrPut(f) { Regex("(?:function|class) ([\\w$]+)").find(str(d.getInt(r)))!!.groupValues[1] }
            body[d.getInt(r + 4)].append("try{").append(name).append('(')
                .append(str(d.getInt(calls + 8 + 8 * (c - 1)))).append(")}catch(e){}\n")
        }
        return buildString {
            for (w in 0..1) if (use[w].isNotEmpty()) {
                append("(function(){const scriptletGlobals={};\n")
                use[w].forEach { append(str(d.getInt(fnTable + 4 + 16 * it))).append('\n') }
                append(body[w]).append("})();\n")
            }
        }
    }
}
