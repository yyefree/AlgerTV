package com.efree.algertv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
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
    /** 获得焦点时的底色；导航类「选中」项可传自己的选中色，焦点移上来也不会把选中状态吃掉 */
    focusBackground: Color = SurfaceHi,
    /** 焦点是否放大；侧栏这种整列等宽等高的按钮关掉它，尺寸才真的统一 */
    scaleOnFocus: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused && scaleOnFocus) 1.03f else 1f, label = "tileScale")
    Box(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(if (focused) focusBackground else background)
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
        Text(text = text, color = TextMain, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) {
            Spacer(Modifier.width(10.dp))
            Text(text = subtitle, color = TextDim, fontSize = 17.sp)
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
    width: Int = 196,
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
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            color = TextMain,
            fontSize = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = TextDim,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/**
 * 榜单网格：固定列数、行内等宽，全部榜单一次铺开（不用横向翻）。
 * [compact] 给搜索页侧栏用：字号小一点、不显示副标题。
 */
@Composable
fun ChartGrid(
    charts: List<com.efree.algertv.data.PlaylistItem>,
    onClick: (com.efree.algertv.data.PlaylistItem) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 4,
    compact: Boolean = false,
    /** 首屏落焦点用：挂到第一项上，为空则不挂（内置模式没有推荐位时靠它） */
    firstFocus: FocusRequester? = null,
    onFirstFocused: (() -> Unit)? = null,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)) {
        charts.chunked(columns).forEachIndexed { rowIndex, rowItems ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                rowItems.forEachIndexed { colIndex, c ->
                    val first = rowIndex == 0 && colIndex == 0
                    FocusTile(
                        onClick = { onClick(c) },
                        modifier = Modifier
                            .weight(1f)
                            .then(if (first && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
                            .then(
                                if (first && onFirstFocused != null) {
                                    Modifier.onFocusChanged { if (it.isFocused) onFirstFocused() }
                                } else {
                                    Modifier
                                }
                            ),
                        shape = RoundedCornerShape(if (compact) 10.dp else 12.dp),
                        background = SurfaceHi,
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 7.dp else 11.dp),
                        ) {
                            Text(
                                text = c.name,
                                color = TextMain,
                                fontSize = if (compact) 15.sp else 19.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!compact && c.desc.isNotBlank()) {
                                Text(
                                    text = c.desc,
                                    color = TextDim,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                // 最后一行不满时补空位，保持等宽
                repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (index > 0) index.toString().padStart(2, '0') else "♪",
                color = if (index in 1..3) Accent else TextDim,
                fontSize = 16.sp,
                modifier = Modifier.width(48.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(text = title, color = TextMain, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text = artist, color = TextDim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(text = trailing, color = TextDim, fontSize = 16.sp)
        }
    }
}

@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    expand: Boolean = false,
    fontSize: androidx.compose.ui.unit.TextUnit = 17.sp,
) {
    FocusTile(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        background = if (primary) AccentDim else SurfaceBg,
    ) {
        val boxModifier = if (expand) {
            Modifier.fillMaxWidth().height(56.dp)
        } else {
            Modifier.padding(horizontal = 26.dp, vertical = 14.dp)
        }
        Box(modifier = boxModifier, contentAlignment = Alignment.Center) {
            Text(text = text, color = TextMain, fontSize = fontSize, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun LoadingBox(text: String = "加载中…") {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(38.dp))
            Spacer(Modifier.height(14.dp))
            Text(text = text, color = TextDim, fontSize = 18.sp)
        }
    }
}

@Composable
fun MessageBox(message: String, actionText: String? = null, onAction: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(40.dp)) {
            Text(text = message, color = TextDim, fontSize = 19.sp)
            if (actionText != null && onAction != null) {
                Spacer(Modifier.height(18.dp))
                ActionButton(actionText, onAction, primary = true)
            }
        }
    }
}

private val kbRows = listOf(
    listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
    listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
    listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
    listOf("z", "x", "c", "v", "b", "n", "m"),
)
private val kbActions = listOf("空格", "退格", "清空", "搜索", "收起")

/**
 * 遥控器虚拟键盘：整块键盘只算一个焦点，方向盘在内部走格子。
 * 这样不会出现「最右一列按不下键」的情况，硬件键盘（USB/蓝牙）的字符也能直接吃进来。
 */
@Composable
fun VirtualKeyboard(
    value: String,
    onChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
) {
    var row by remember { mutableStateOf(1) }
    var col by remember { mutableStateOf(0) }
    var hasFocus by remember { mutableStateOf(false) }

    fun rowSize(r: Int) = if (r < kbRows.size) kbRows[r].size else kbActions.size

    fun trigger(label: String) {
        when (label) {
            "空格" -> onChange("$value ")
            "退格" -> onChange(value.dropLast(1))
            "清空" -> onChange("")
            "搜索" -> onConfirm()
            "收起" -> onClose()
            else -> onChange(value + label)
        }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(SurfaceBg)
            .border(
                width = if (hasFocus) 2.dp else 1.dp,
                color = if (hasFocus) Accent else Color(0x1AFFFFFF),
                shape = RoundedCornerShape(18.dp),
            )
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> {
                        if (col > 0) col -= 1
                        true
                    }
                    Key.DirectionRight -> {
                        if (col < rowSize(row) - 1) col += 1
                        true
                    }
                    Key.DirectionUp -> {
                        if (row > 0) {
                            row -= 1
                            col = col.coerceAtMost(rowSize(row) - 1)
                        }
                        true
                    }
                    Key.DirectionDown -> {
                        if (row < kbRows.size) {
                            row += 1
                            col = col.coerceAtMost(rowSize(row) - 1)
                        }
                        true
                    }
                    Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                        val label = if (row < kbRows.size) kbRows[row][col] else kbActions[col]
                        trigger(label)
                        true
                    }
                    else -> {
                        val code = e.utf16CodePoint
                        if (code in 32..126) {
                            onChange(value + code.toChar())
                            true
                        } else {
                            false
                        }
                    }
                }
            }
            .focusRequester(focusRequester)
            .onFocusChanged { hasFocus = it.isFocused }
            .focusable()
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("输入关键词（拼音/英文/数字；插 U 盘或蓝牙键盘可直接打字）", color = TextDim, fontSize = 14.sp, maxLines = 1)
        kbRows.forEachIndexed { r, keys ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                keys.forEachIndexed { c, label ->
                    KeyCap(label, selected = hasFocus && row == r && col == c)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            kbActions.forEachIndexed { c, label ->
                KeyCap(
                    label,
                    selected = hasFocus && row == kbRows.size && col == c,
                    wide = label == "空格",
                    primary = label == "搜索",
                )
            }
        }
    }
}

@Composable
private fun KeyCap(text: String, selected: Boolean, wide: Boolean = false, primary: Boolean = false) {
    Box(
        modifier = Modifier
            .width(if (wide) 118.dp else 56.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentDim else if (primary) AccentDim else SurfaceHi)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) Accent else Color(0x1AFFFFFF),
                shape = RoundedCornerShape(8.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = TextMain, fontSize = if (text.length > 1) 15.sp else 19.sp)
    }
}
