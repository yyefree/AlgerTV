package com.efree.algertv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/** 带焦点放大 + 高亮描边的可点击容器，遥控器友好 */
@Composable
fun FocusTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    background: Color = SurfaceBg,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "tileScale")
    Box(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(if (focused) SurfaceHi else background)
            .border(
                width = if (focused) 3.dp else 1.dp,
                color = if (focused) Accent else Color(0x1AFFFFFF),
                shape = shape,
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Row(verticalAlignment = Alignment.Bottom, modifier = modifier.padding(start = 4.dp, bottom = 12.dp)) {
        Text(text = text, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) {
            Spacer(Modifier.width(10.dp))
            Text(text = subtitle, color = TextDim, fontSize = 14.sp)
        }
    }
}

@Composable
fun CoverCard(
    title: String,
    subtitle: String?,
    cover: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Int = 172,
) {
    Column(modifier = modifier.width(width.dp)) {
        FocusTile(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(width.dp).background(SurfaceHi)) {
                if (!cover.isNullOrBlank()) {
                    AsyncImage(
                        model = cover,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = title.take(2),
                        color = Accent,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            color = TextMain,
            fontSize = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = TextDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

@Composable
fun SongRow(
    index: Int,
    title: String,
    artist: String,
    trailing: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FocusTile(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (index > 0) index.toString().padStart(2, '0') else "♪",
                color = if (index in 1..3) Accent else TextDim,
                fontSize = 14.sp,
                modifier = Modifier.width(42.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(text = title, color = TextMain, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text = artist, color = TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(text = trailing, color = TextDim, fontSize = 13.sp)
        }
    }
}

@Composable
fun ActionButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false) {
    FocusTile(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        background = if (primary) AccentDim else SurfaceBg,
    ) {
        Box(modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Text(text = text, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun LoadingBox(text: String = "加载中…") {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(14.dp))
            Text(text = text, color = TextDim, fontSize = 14.sp)
        }
    }
}

@Composable
fun MessageBox(message: String, actionText: String? = null, onAction: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(40.dp)) {
            Text(text = message, color = TextDim, fontSize = 15.sp)
            if (actionText != null && onAction != null) {
                Spacer(Modifier.height(18.dp))
                ActionButton(actionText, onAction, primary = true)
            }
        }
    }
}

private val keyboardRows = listOf(
    listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
    listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
    listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
    listOf("z", "x", "c", "v", "b", "n", "m"),
)

/** 遥控器虚拟键盘：字母数字 + 空格/退格/清空/搜索 */
@Composable
fun VirtualKeyboard(
    value: String,
    onChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(SurfaceBg)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("输入关键词（拼音/英文/数字；插 U 盘或蓝牙键盘可直接打中文）", color = TextDim, fontSize = 12.sp)
        keyboardRows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { key -> KeyCap(key) { onChange(value + key) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyCap("空格", wide = true) { onChange("$value ") }
            KeyCap("退格") { onChange(value.dropLast(1)) }
            KeyCap("清空") { onChange("") }
            KeyCap("搜索", primary = true) { onConfirm() }
            KeyCap("收起") { onClose() }
        }
    }
}

@Composable
private fun KeyCap(text: String, wide: Boolean = false, primary: Boolean = false, onClick: () -> Unit) {
    FocusTile(
        onClick = onClick,
        modifier = Modifier.width(if (wide) 110.dp else 52.dp),
        shape = RoundedCornerShape(8.dp),
        background = if (primary) AccentDim else SurfaceHi,
    ) {
        Box(Modifier.height(44.dp).width(if (wide) 110.dp else 52.dp), contentAlignment = Alignment.Center) {
            Text(text = text, color = TextMain, fontSize = if (text.length > 1) 13.sp else 16.sp)
        }
    }
}
