package com.astrlocal.ai.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import androidx.core.content.edit

/**
 * AstrLocal 账号。
 *
 * 账号统一显示为「AstrLocal账号」。注册 / 登录用邮箱 + 密码，
 * 用户数据（邮箱、密码哈希、用户名、头像）保存在 AstrLocal 的香港服务器
 * （astrlocal.zly.l.cd/account.php，SQLite）。头像和用户名可在网页版账号页设置：
 * https://astrlocal.zly.l.cd/account.html#token=…
 */
data class AccountState(
    val email: String = "",
    val loggedIn: Boolean = false,
    val since: Long = 0L,
    val token: String = "",
    val name: String = "",
    val avatarUrl: String = "",
    val avatarPath: String = ""
) {
    val displayName: String get() = name.ifBlank { "AstrLocal账号" }

    val webUrl: String
        get() = WEB_URL + if (token.isNotBlank()) "#token=$token" else ""

    private companion object {
        const val WEB_URL = "https://astrlocal.zly.l.cd/account.html"
    }
}

class AccountStore(context: Context) {

    private val app = context.applicationContext
    private val sp = app.getSharedPreferences("astr_account", Context.MODE_PRIVATE)
    private val avatarFile = File(app.filesDir, "account_avatar.bin")
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AccountState> = _state.asStateFlow()
    val value: AccountState get() = _state.value

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder().addInterceptor(CleartextPolicy.interceptor)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private fun load(): AccountState = AccountState(
        email = sp.getString("email", "").orEmpty(),
        loggedIn = sp.getBoolean("loggedIn", false),
        since = sp.getLong("since", 0L),
        token = sp.getString("token", "").orEmpty(),
        name = sp.getString("name", "").orEmpty(),
        avatarUrl = sp.getString("avatarUrl", "").orEmpty(),
        avatarPath = if (avatarFile.exists()) avatarFile.absolutePath else ""
    )

    private fun save(s: AccountState) {
        _state.value = s
        sp.edit {
            putString("email", s.email)
                .putBoolean("loggedIn", s.loggedIn)
                .putLong("since", s.since)
                .putString("token", s.token)
                .putString("name", s.name)
                .putString("avatarUrl", s.avatarUrl)
        }
    }

    /** 注册：POST {"action":"register","email":…,"password":…}，成功即登录。 */
    suspend fun register(email: String, password: String): Result<String> = submit("register", email, password)

    /** 登录：POST {"action":"login","email":…,"password":…}。 */
    suspend fun login(email: String, password: String): Result<String> = submit("login", email, password)

    private suspend fun submit(action: String, email: String, password: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("action", action)
                    put("email", email.trim())
                    put("password", password)
                }.toString()
                val obj = postJson(payload)
                val ok = obj.optBoolean("ok", false)
                val msg = obj.optString("msg").orEmpty().ifBlank { "网络错误" }
                if (!ok) throw IllegalStateException(msg)
                val fresh = AccountState(
                    email = email.trim(),
                    loggedIn = true,
                    since = System.currentTimeMillis(),
                    token = obj.optString("token").orEmpty(),
                    name = obj.optString("name").orEmpty(),
                    avatarUrl = obj.optString("avatar").orEmpty()
                )
                save(applyAvatar(fresh))
                msg
            }
        }

    /** 用本机 token 拉一次最新资料（用户名 / 头像），网页版改完头像后调它同步。 */
    suspend fun refresh(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val s = value
            if (!s.loggedIn || s.token.isBlank()) throw IllegalStateException("未登录")
            val payload = JSONObject().apply {
                put("action", "me")
                put("token", s.token)
            }.toString()
            val obj = postJson(payload)
            val ok = obj.optBoolean("ok", false)
            val msg = obj.optString("msg").orEmpty().ifBlank { "同步失败" }
            if (!ok) throw IllegalStateException(msg)
            val updated = s.copy(
                name = obj.optString("name").orEmpty(),
                avatarUrl = obj.optString("avatar").orEmpty()
            )
            save(applyAvatar(updated))
            msg
        }
    }

    /** 头像：把 avatarUrl 的图片下载到本机文件，返回带 avatarPath 的新状态。 */
    private fun applyAvatar(s: AccountState): AccountState {
        if (s.avatarUrl.isBlank()) {
            if (avatarFile.exists()) avatarFile.delete()
            return s.copy(avatarPath = "")
        }
        if (s.avatarUrl == value.avatarUrl && avatarFile.exists()) {
            return s.copy(avatarPath = avatarFile.absolutePath)
        }
        val path = runCatching {
            val request = Request.Builder().url(s.avatarUrl).build()
            http.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body.bytes()
                if (bytes.isEmpty()) null else {
                    avatarFile.writeBytes(bytes)
                    avatarFile.absolutePath
                }
            }
        }.getOrNull()
        return s.copy(avatarPath = path ?: if (avatarFile.exists()) avatarFile.absolutePath else "")
    }

    /** 退出登录：清本机状态和头像缓存。 */
    fun logout() {
        save(AccountState())
        if (avatarFile.exists()) avatarFile.delete()
    }

    private fun postJson(payload: String): JSONObject {
        val request = Request.Builder()
            .url(ENDPOINT)
            .post(payload.toRequestBody(JSON_MEDIA))
            .header("Accept", "application/json")
            .build()
        http.newCall(request).execute().use { resp ->
            val text = runCatching { resp.body.string() }.getOrNull().orEmpty()
            val obj = runCatching { JSONObject(text) }.getOrNull()
                ?: throw IllegalStateException("HTTP ${resp.code}")
            if (!resp.isSuccessful) {
                throw IllegalStateException(obj.optString("msg").orEmpty().ifBlank { "HTTP ${resp.code}" })
            }
            return obj
        }
    }

    private companion object {
        const val ENDPOINT = "https://astrlocal.zly.l.cd/account.php"
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
