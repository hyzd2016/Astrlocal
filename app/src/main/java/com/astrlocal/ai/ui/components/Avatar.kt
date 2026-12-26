package com.astrlocal.ai.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.astrlocal.ai.ui.theme.Palette

/** 账号头像：有本机缓存图就显示图片，没有就显示字母「A」。 */
@Composable
fun AccountAvatar(
    path: String,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(path) {
        if (path.isBlank()) null
        else runCatching { BitmapFactory.decodeFile(path) }.getOrNull()?.asImageBitmap()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "账号头像",
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(CircleShape)
        )
    } else {
        Box(
            modifier.size(size).clip(CircleShape).background(Palette.Violet),
            contentAlignment = Alignment.Center
        ) {
            Text("A", color = Color(0xFF0B0F18), fontWeight = FontWeight.Bold)
        }
    }
}
