package com.astrlocal.ai.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.astrlocal.ai.core.AppContainer
import com.astrlocal.ai.core.UpdateInfo
import com.astrlocal.ai.ui.theme.Palette
import kotlinx.coroutines.launch

/**
 * 更新弹窗：有新版本时弹出，可看更新内容，点「立即更新」后下载 APK 并调起系统安装。
 * 对齐 chat_app 的 UpdateDialog；forceUpdate=true 时不给「稍后再说」。
 */
@Composable
fun UpdateDialog(container: AppContainer, info: UpdateInfo) {
    val updater = container.updater
    val progress by updater.progress.collectAsState()
    val downloading by updater.downloading.collectAsState()
    val message by updater.message.collectAsState()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val currentName = remember { updater.currentVersionName }
    val currentCode = remember { updater.currentVersionCode }
    val notes = remember { info.releaseNotes.trim() }

    AlertDialog(
        onDismissRequest = {
            if (!info.forceUpdate && !downloading) updater.dismiss()
        },
        containerColor = Palette.Surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = Palette.Amber)
                Spacer(Modifier.width(8.dp))
                Text("发现新版本", color = Palette.Text)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "最新版本：v${info.version}（${info.versionCode}）",
                    style = MaterialTheme.typography.titleMedium,
                    color = Palette.Text,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "当前版本：v$currentName（$currentCode）",
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.TextDim
                )
                if (notes.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "更新内容：",
                        style = MaterialTheme.typography.labelLarge,
                        color = Palette.Text,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                        Text(
                            notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = Palette.TextDim
                        )
                    }
                }
                if (downloading) {
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(
                        progress = { progress ?: 0f },
                        modifier = Modifier.fillMaxWidth(),
                        color = Palette.Violet,
                        trackColor = Palette.SurfaceHigh
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        message.ifBlank { "正在下载…" },
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.TextDim
                    )
                } else if (message.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.Rose
                    )
                }
                if (info.forceUpdate) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "此版本为必要更新，请完成更新后再使用。",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.TextFaint
                    )
                }
            }
        },
        confirmButton = {
            if (!downloading) {
                TextButton(onClick = {
                    if (!updater.canInstall()) {
                        updater.openInstallPermission()
                        Toast.makeText(ctx, "请允许「安装未知应用」后再点立即更新", Toast.LENGTH_LONG).show()
                        return@TextButton
                    }
                    scope.launch {
                        val file = updater.download(info)
                        if (file == null) return@launch
                        if (!updater.install(file)) {
                            Toast.makeText(ctx, "启动安装失败，请重试", Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text("立即更新", color = Palette.Violet) }
            }
        },
        dismissButton = {
            if (!info.forceUpdate && !downloading) {
                TextButton(onClick = { updater.dismiss() }) { Text("稍后再说", color = Palette.TextDim) }
            }
        }
    )
}
