package com.abd.underwater

import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

/** جلب الـ IP العام الحقيقي عبر مسار الشبكة المطابق لإعداد التبويب.
 * يعيد الـ IP نصاً أو null عند الفشل — ولا يخترع رقماً أبداً. */
object IpCheck {
    private const val URL_IP = "https://api.ipify.org"
    private const val TIMEOUT_MS = 10000

    fun fetchDirect(): String? = fetch(null)

    fun fetchViaSocks(host: String, port: Int): String? {
        if (host.isBlank() || port <= 0) return null
        return fetch(Proxy(Proxy.Type.SOCKS, InetSocketAddress(host, port)))
    }

    fun fetchForTab(tab: TabRecord): String? = when (tab.proxyMode) {
        ProxyMode.TOR -> fetchViaSocks("127.0.0.1", tabTorPort(tab.id))
        // الاحترافي: البروكسي هو Tor أيضاً (VPN طبقة تحته على مستوى
        // النظام) — فالـ IP الظاهر للمواقع هو IP خروج Tor، وهذا ما نفحصه.
        ProxyMode.PROFESSIONAL -> fetchViaSocks("127.0.0.1", tabTorPort(tab.id))
        ProxyMode.SOCKS5 -> fetchViaSocks(tab.socksHost, tab.socksPort)
        else -> fetchDirect()
    }

    private fun fetch(proxy: Proxy?): String? {
        return try {
            val conn = if (proxy == null) {
                URL(URL_IP).openConnection() as HttpURLConnection
            } else {
                URL(URL_IP).openConnection(proxy) as HttpURLConnection
            }
            conn.apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", "Underwater/1.0")
            }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader().readText().trim()
            conn.disconnect()
            body.takeIf { it.matches(Regex("[0-9a-fA-F:.]{7,45}")) }
        } catch (e: Exception) {
            null
        }
    }
}
