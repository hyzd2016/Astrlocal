package com.astrlocal.ai.core

import java.security.SecureRandom

/**
 * 配对码：让同一局域网里的另一台手机（或朋友）把本机当成「云端模型」加进来。
 *
 * 流程：
 *  1. 本机在「模型 → 添加模型 → 配对码」里生成 6 位码（默认 10 分钟有效，一次性）；
 *  2. 对方输入码 + 本机地址，调用 `POST /pair/claim`；
 *  3. 校验通过后本机发一个新 API Key 给对方，对方把它存成一条 RemoteEndpoint；
 *  4. 对方请求带着这个 Key 走 /v1/chat/completions，和用云端服务一模一样。
 */
class Pairing(private val store: SettingsStore) {

    data class Ticket(val code: String, val expiresAt: Long) {
        val secondsLeft: Long get() = ((expiresAt - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
        val expired: Boolean get() = System.currentTimeMillis() >= expiresAt
    }

    private val random = SecureRandom()
    @Volatile private var ticket: Ticket? = null

    /** 生成（或复用仍有效的）配对码。 */
    @Synchronized
    fun issue(minutes: Int = 10): Ticket {
        val cur = ticket
        if (cur != null && !cur.expired) return cur
        val code = (0 until 6).joinToString("") { random.nextInt(10).toString() }
        val t = Ticket(code, System.currentTimeMillis() + minutes * 60_000L)
        ticket = t
        return t
    }

    @Synchronized
    fun current(): Ticket? = ticket?.takeIf { !it.expired }

    @Synchronized
    fun revoke() {
        ticket = null
    }

    /**
     * 校验配对码；成功则发一把新 Key 并作废当前码（一次性）。
     * 返回 null 表示码不对或已过期。
     */
    @Synchronized
    fun claim(code: String): String? {
        val t = ticket ?: return null
        if (t.expired) {
            ticket = null
            return null
        }
        if (code.trim() != t.code) return null
        val key = store.addKey()
        ticket = null
        return key
    }
}