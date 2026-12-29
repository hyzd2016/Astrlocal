package com.astrlocal.ai.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.Request
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 明文 HTTP 策略：收窄到「本机 / 局域网 / 链路本地」。
 *
 * network_security_config 里全局开了 cleartextTrafficPermitted（局域网设备 IP 不固定，
 * 系统又没有 CIDR 白名单能力，只能这样），但应用层在 OkHttp 拦截器里把关：
 * 非本机/局域网的 http://（含 ws://）一律拒绝，公网必须走 https。
 */
object CleartextPolicy {
    private val v4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    /** 是否本机/局域网地址：回环、私有网段、链路本地、mDNS .local、无点主机名（局域网短名）。 */
    fun isLocalHost(host: String): Boolean {
        val h = host.trim().lowercase().removeSurrounding("[", "]")
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".localhost")) return true
        if (h == "::1" || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd")) return true
        val m = v4.find(h) ?: return !h.contains('.')
        val a = m.groupValues[1].toIntOrNull() ?: return false
        val b = m.groupValues[2].toIntOrNull() ?: return false
        return a == 10 || a == 127 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) ||
            (a == 169 && b == 254)
    }

    /** OkHttp 拦截器：拒绝非本机/局域网的明文请求。 */
    val interceptor: Interceptor = Interceptor { chain ->
        val req = chain.request()
        if (!req.url.isHttps && !isLocalHost(req.url.host)) {
            throw IOException("明文 HTTP 只允许本机/局域网地址：${req.url.host}（公网请用 https）")
        }
        chain.proceed(req)
    }
}

object Net {

    /** First non-loopback IPv4 that is up — usually the Wi-Fi address phones use. */
    fun localIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress }
            ?.hostAddress
    }.getOrNull()

    fun isWifiLike(iface: NetworkInterface): Boolean {
        val n = iface.name.lowercase()
        return n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("eth")
    }

    /** Public egress address, used only to show the user what the outside world sees. */
    suspend fun publicIpv4(): String? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://api.ipify.org").build()
        runCatching {
            ModelScope.http.newCall(req).execute().use { r ->
                if (r.isSuccessful) r.body.string().trim().takeIf { it.length in 7..45 } else null
            }
        }.getOrNull()
    }
}
