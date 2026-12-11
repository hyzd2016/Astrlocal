package com.astrlocal.ai.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astrlocal.ai.core.AppContainer
import com.astrlocal.ai.core.Sandbox
import com.astrlocal.ai.ui.components.GhostButton
import com.astrlocal.ai.ui.components.GlassCard
import com.astrlocal.ai.ui.components.Pill
import com.astrlocal.ai.ui.components.PrimaryButton
import com.astrlocal.ai.ui.components.SectionHeader
import com.astrlocal.ai.ui.theme.Palette

private val Mono = FontFamily.Monospace

/**
 * 沙箱：把 Termux 当作外挂的 Linux。
 *
 * 这一页不假装「点一下就有 Debian 桌面」—— 自带的 proot 在 targetSdk≥29 上 exec 不起来，
 * 所以走官方允许的外部命令通道，用户自己决定装不装、开不开。
 */
@Composable
fun SandboxScreen(container: AppContainer) {
    val context = LocalContext.current
    var installed by remember { mutableStateOf(Sandbox.isInstalled(context)) }
    var canRun by remember { mutableStateOf(Sandbox.canRunCommands(context)) }
    var others by remember { mutableStateOf(Sandbox.installedOthers(context)) }
    var command by rememberSaveable { mutableStateOf("pkg install python -y") }
    var hint by remember { mutableStateOf("") }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                SectionHeader(
                    title = "沙箱状态",
                    subtitle = "Termux 是 Android 上唯一合规的 Linux 环境",
                    trailing = {
                        Pill(
                            if (installed && canRun) "可用" else if (installed) "待授权" else "未安装",
                            when {
                                installed && canRun -> Palette.Green
                                installed -> Palette.Amber
                                else -> Palette.TextFaint
                            }
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                StatusLine("Termux", if (installed) "已安装" else "未安装", installed)
                StatusLine("外部命令权限", if (canRun) "已授予" else "未授予（需要 Termux 侧开启）", canRun)
                if (others.isNotEmpty()) {
                    StatusLine("其他环境", others.joinToString("、"), true)
                }
                Spacer(Modifier.height(12.dp))
                Row {
                    PrimaryButton(
                        text = if (installed) "打开 Termux" else "去安装 Termux",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (installed) {
                                hint = if (Sandbox.open(context)) "已切到 Termux 的终端窗口" else "没能拉起 Termux"
                            } else {
                                Sandbox.openUrl(context, Sandbox.INSTALL_URL)
                                hint = "已打开 F-Droid 页面，装完回来点「刷新」"
                            }
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    GhostButton(
                        text = "刷新",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            installed = Sandbox.isInstalled(context)
                            canRun = Sandbox.canRunCommands(context)
                            others = Sandbox.installedOthers(context)
                            hint = "状态已刷新"
                        }
                    )
                }
                if (hint.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = Palette.TextFaint)
                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                SectionHeader(title = "在沙箱里执行命令", subtitle = "命令会递进 Termux 的终端，你能看见它跑")
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono, fontSize = 12.5.sp),
                    minLines = 2,
                    label = { Text("命令", style = MaterialTheme.typography.bodySmall) }
                )
                Spacer(Modifier.height(10.dp))
                Row {
                    PrimaryButton(
                        text = "执行",
                        modifier = Modifier.weight(1f),
                        enabled = command.isNotBlank(),
                        onClick = {
                            hint = when {
                                !installed -> "先装 Termux"
                                Sandbox.run(context, command) -> "已递给 Termux，切过去就能看到输出"
                                else -> "Termux 拒绝了：先在 Termux 里执行 echo \"allow-external-apps=true\" >> ~/.termux/termux.properties 再重启它"
                            }
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    GhostButton(
                        text = "只打开终端",
                        modifier = Modifier.weight(1f),
                        onClick = { Sandbox.open(context) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "常用：pkg install python -y ／ pkg install clang -y ／ apt update && apt upgrade -y ／ ls -la",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextFaint
                )
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                SectionHeader(title = "为什么不能直接内置 Linux", subtitle = "这几条是试过的，不是猜的")
                Spacer(Modifier.height(8.dp))
                Reason(
                    "1. 自带 rootfs 跑不起来",
                    "Android 10 起，targetSdk ≥ 29 的应用数据目录是 noexec，解压出来的 /bin/bash 一 exec 就是 EACCES。Termux 能用是因为它把 targetSdk 停在 28。"
                )
                Reason(
                    "2. 自带 CPython 也不行",
                    "Chaquopy 的仓库 repo.chaquo.com 连不上，Maven 上也没有它的制品；自己编 libpython 需要一整套 NDK 交叉编译链，体积会再涨 40MB 起。"
                )
                Reason(
                    "3. 所以用 Termux 当外挂",
                    "它就是完整的 Linux：apt、python、gcc、node 都有，图形界面就是它自己的终端窗口。装不装、开不开由你决定。"
                )
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                SectionHeader(title = "第一次用：三步", subtitle = "第 3 步不做，本应用就递不进命令")
                Spacer(Modifier.height(8.dp))
                Sandbox.steps.forEachIndexed { i, s ->
                    Row(Modifier.padding(bottom = 8.dp)) {
                        Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, color = Palette.VioletSoft)
                        Spacer(Modifier.width(8.dp))
                        Text(s, style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String, ok: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.TextFaint)
        Spacer(Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = if (ok) Palette.Green else Palette.Amber
        )
    }
}

@Composable
private fun Reason(title: String, body: String) {
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = Palette.Text)
        Spacer(Modifier.height(2.dp))
        Text(body, style = MaterialTheme.typography.bodySmall, color = Palette.TextFaint, lineHeight = 18.sp)
    }
}
