package com.astrlocal.ai.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.astrlocal.ai.core.AccountState
import com.astrlocal.ai.core.AppContainer
import com.astrlocal.ai.ui.components.AccountAvatar
import com.astrlocal.ai.ui.components.GhostButton
import com.astrlocal.ai.ui.components.GlassCard
import com.astrlocal.ai.ui.components.Pill
import com.astrlocal.ai.ui.components.PrimaryButton
import com.astrlocal.ai.ui.components.SectionHeader
import com.astrlocal.ai.ui.theme.Palette
import kotlinx.coroutines.launch
import androidx.core.net.toUri

private fun openAccountWeb(ctx: android.content.Context, account: AccountState) {
    runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW, account.webUrl.toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        Toast.makeText(ctx, "无法打开浏览器：${it.message ?: "未知错误"}", Toast.LENGTH_SHORT).show()
    }
}

// 账号：邮箱 + 密码注册 / 登录，用户数据保存在香港服务器，账号统一显示为「AstrLocal账号」。
// 头像 / 用户名在网页版账号页设置，点头像即可打开网页；回 App 点「刷新资料」同步。
@Composable
fun AccountScreen(container: AppContainer) {
    val account by container.account.state.collectAsState()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var email by remember(account.email) { mutableStateOf(account.email) }
    val passwordState = rememberTextFieldState()
    val password = passwordState.text.toString()
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 28.dp)
    ) {
        item {
            SectionHeader("AstrLocal账号", "邮箱 + 密码注册 / 登录 · 账号统一显示为 AstrLocal账号")
            Spacer(Modifier.height(10.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                if (account.loggedIn) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AccountAvatar(
                            account.avatarPath,
                            modifier = Modifier.clickable { openAccountWeb(ctx, account) },
                            size = 62.dp
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(account.displayName, style = MaterialTheme.typography.titleMedium, color = Palette.Text)
                            Text(account.email, style = MaterialTheme.typography.labelMedium, color = Palette.TextFaint)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "点头像打开网页版账号页，可设置头像和用户名",
                                style = MaterialTheme.typography.labelSmall,
                                color = Palette.TextFaint
                            )
                        }
                        Pill("已登录", Palette.Green, filled = true)
                    }
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("在浏览器中打开账号页（设置头像 / 用户名）", Modifier.fillMaxWidth(), Icons.Rounded.OpenInBrowser) {
                        openAccountWeb(ctx, account)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostButton("刷新资料", Modifier.weight(1f), Icons.Rounded.Refresh, enabled = !busy) {
                            busy = true
                            msg = "正在同步资料…"
                            scope.launch {
                                container.account.refresh().fold(
                                    onSuccess = { msg = "资料已同步" },
                                    onFailure = { msg = "同步失败：${it.message ?: "网络错误"}" }
                                )
                                busy = false
                            }
                        }
                        GhostButton("退出登录", Modifier.weight(1f),
                            Icons.AutoMirrored.Rounded.Logout
                        ) {
                            container.account.logout()
                            msg = "已退出登录"
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.trim() },
                        singleLine = true,
                        label = { Text("邮箱") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedSecureTextField(
                        state = passwordState,
                        label = { Text("密码（至少 6 位）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostButton(
                            "注册",
                            Modifier.weight(1f),
                            Icons.Rounded.PersonAdd,
                            enabled = email.isNotBlank() && password.length >= 6 && !busy
                        ) {
                            busy = true
                            msg = "正在注册…"
                            scope.launch {
                                container.account.register(email, password).fold(
                                    onSuccess = {
                                        msg = it.ifBlank { "注册成功" }
                                        passwordState.clearText()
                                        Toast.makeText(ctx, "AstrLocal账号 注册成功", Toast.LENGTH_SHORT).show()
                                    },
                                    onFailure = { msg = "注册失败：${it.message ?: "网络错误"}" }
                                )
                                busy = false
                            }
                        }
                        PrimaryButton(
                            "登录",
                            Modifier.weight(1f),
                            Icons.AutoMirrored.Rounded.Login,
                            enabled = email.isNotBlank() && password.isNotBlank() && !busy
                        ) {
                            busy = true
                            msg = "正在登录…"
                            scope.launch {
                                container.account.login(email, password).fold(
                                    onSuccess = {
                                        msg = it.ifBlank { "登录成功" }
                                        passwordState.clearText()
                                        Toast.makeText(ctx, "AstrLocal账号 登录成功", Toast.LENGTH_SHORT).show()
                                    },
                                    onFailure = { msg = "登录失败：${it.message ?: "网络错误"}" }
                                )
                                busy = false
                            }
                        }
                    }
                }
                if (msg.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(msg, style = MaterialTheme.typography.labelMedium, color = Palette.TextDim)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("关于账号", style = MaterialTheme.typography.titleMedium, color = Palette.Text)
                Spacer(Modifier.height(6.dp))
                Text(
                    "账号统一显示为「AstrLocal账号」。注册 / 登录需要邮箱和密码；" +
                        "用户数据保存在 AstrLocal 的香港服务器（astrlocal.zly.l.cd/account.php，SQLite），" +
                        "密码只存哈希，不保存明文。登录状态保存在本机，退出登录只清本机状态。\n" +
                        "网页版账号页：https://astrlocal.zly.l.cd/account.html —— 登录后可设置头像和用户名，" +
                        "回到 App 点「刷新资料」，侧边栏账号区就会同步显示头像和用户名。",
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.TextFaint
                )
            }
        }
    }
}
