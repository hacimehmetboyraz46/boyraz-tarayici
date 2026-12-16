package com.boyraz.tarayici

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URL

/**
 * Telefondan TV'ye adres gönderme. TV ev ağında "_boyraz._tcp" adıyla görünür ve küçük bir
 * HTTP kapısı açar; telefon TV'yi bulur ve adresi oraya yollar. İnternete hiçbir şey gitmez.
 */
object Cast {
    private const val TYPE = "_boyraz._tcp."
    private const val PORT = 48765
    private const val MAX_URL = 4096
    private val main = Handler(Looper.getMainLooper())

    data class Tv(val name: String, val host: String, val port: Int)

    // ------------------------------------------------------------------ TV tarafı

    private var server: ServerSocket? = null
    private var reg: NsdManager.RegistrationListener? = null

    fun startServer(ctx: Context, onUrl: (String) -> Unit) {
        if (server != null) return
        val ss = try {
            ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PORT)) }
        } catch (e: Exception) {
            try { ServerSocket(0) } catch (e2: Exception) { return }
        }
        server = ss
        Thread {
            while (!ss.isClosed) {
                val sock = try { ss.accept() } catch (e: Exception) { break }
                Thread {
                    try {
                        sock.soTimeout = 5000
                        val url = readUrl(BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8)))
                        val ok = url != null
                        val body = if (ok) "ok" else "hata"
                        sock.getOutputStream().write(
                            ("HTTP/1.1 ${if (ok) "200 OK" else "400 Bad Request"}\r\n" +
                                "Content-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.length}\r\n" +
                                "Connection: close\r\n\r\n$body").toByteArray()
                        )
                        if (url != null) main.post { onUrl(url) }
                    } catch (_: Exception) {
                    } finally {
                        try { sock.close() } catch (_: Exception) {}
                    }
                }.start()
            }
        }.start()

        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        val info = NsdServiceInfo().apply {
            serviceName = "Boyraz TV (${Build.MODEL})"
            serviceType = TYPE
            port = ss.localPort
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) {}
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        reg = l
        try { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) } catch (_: Exception) {}
    }

    fun stopServer(ctx: Context) {
        reg?.let {
            try { (ctx.getSystemService(Context.NSD_SERVICE) as NsdManager).unregisterService(it) } catch (_: Exception) {}
        }
        reg = null
        try { server?.close() } catch (_: Exception) {}
        server = null
    }

    /** "POST /ac" isteğinin gövdesindeki adresi okur; yalnızca http/https kabul edilir. */
    private fun readUrl(r: BufferedReader): String? {
        val first = r.readLine() ?: return null
        if (!first.startsWith("POST /ac")) return null
        var len = 0
        while (true) {
            val h = r.readLine() ?: return null
            if (h.isEmpty()) break
            val i = h.indexOf(':')
            if (i > 0 && h.substring(0, i).trim().equals("Content-Length", true)) {
                len = h.substring(i + 1).trim().toIntOrNull() ?: 0
            }
        }
        if (len <= 0 || len > MAX_URL) return null
        val buf = CharArray(len)
        var got = 0
        while (got < len) {
            val n = r.read(buf, got, len - got)
            if (n < 0) break
            got += n
        }
        val url = String(buf, 0, got).trim()
        return if (url.startsWith("http://") || url.startsWith("https://")) url else null
    }

    // ------------------------------------------------------------------ telefon tarafı

    /** Ağdaki TV'leri [ms] milisaniye boyunca arar, bulduklarını ana iş parçacığında verir. */
    fun findTvs(ctx: Context, ms: Long = 3500, done: (List<Tv>) -> Unit) {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        val found = LinkedHashMap<String, Tv>()
        var finished = false
        val disc = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onServiceFound(i: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                nsd.resolveService(i, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, e: Int) {}
                    override fun onServiceResolved(i: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val h = i.host?.hostAddress ?: return
                        synchronized(found) { found[i.serviceName] = Tv(i.serviceName, h, i.port) }
                    }
                })
            }
        }
        try {
            nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, disc)
        } catch (e: Exception) {
            done(emptyList()); return
        }
        main.postDelayed({
            if (finished) return@postDelayed
            finished = true
            try { nsd.stopServiceDiscovery(disc) } catch (_: Exception) {}
            done(synchronized(found) { found.values.toList() })
        }, ms)
    }

    /** Adresi TV'ye yollar; sonucu ana iş parçacığında verir. */
    fun send(tv: Tv, url: String, done: (Boolean) -> Unit) {
        Thread {
            val ok = try {
                val host = if (tv.host.contains(':')) "[${tv.host.substringBefore('%')}]" else tv.host
                val c = URL("http://$host:${tv.port}/ac").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.connectTimeout = 4000
                c.readTimeout = 4000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                val b = url.toByteArray(Charsets.UTF_8)
                c.setFixedLengthStreamingMode(b.size)
                c.outputStream.use { it.write(b) }
                val code = c.responseCode
                c.disconnect()
                code == 200
            } catch (e: Exception) {
                false
            }
            main.post { done(ok) }
        }.start()
    }

    /** Paylaşılan metnin içinden ilk web adresini çıkarır ("Şu videoya bak https://youtu.be/..."). */
    fun extractUrl(text: String?): String? =
        text?.let { Regex("https?://\\S+").find(it)?.value?.trimEnd('.', ',', ')', '"', '\'') }
}
