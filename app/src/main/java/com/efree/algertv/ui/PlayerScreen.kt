package com.efree.algertv.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.efree.algertv.data.Downloads
import com.efree.algertv.data.Song
import com.efree.algertv.player.PlayState
import com.efree.algertv.player.PlayMode
import com.efree.algertv.player.PlayerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(state: PlayState, context: Context, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var downloadHint by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    val modeFocus = remember { FocusRequester() }
    val sessionId by PlayerEngine.audioSessionId.collectAsState()

    LaunchedEffect(Unit) {
        repeat(4) {
            runCatching { firstFocus.requestFocus() }
            kotlinx.coroutines.delay(150)
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when {
            // 首次进入（还没有任何曲目）才整屏转圈；切歌时保留界面，只在顶部提示，避免整屏闪
            state.loading && state.error == null && state.song == null && state.mv == null ->
                LoadingBox("解析中…")
            state.videoUrl != null -> VideoSurface(state)
            state.song != null -> AudioSurface(state, sessionId)
            else -> MessageBox("还没有在播放的内容")
        }

        // 切歌时（已有曲目、正在取流）在顶部给个小提示
        if (state.loading && state.error == null && (state.song != null || state.mv != null)) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                Text(
                    text = "解析中…",
                    color = TextMain,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceHi)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        // 顶部提示与错误
        state.error?.let { err ->
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                Text(
                    text = err,
                    color = TextMain,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceHi)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
        downloadHint?.let { hint ->
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                Text(
                    text = hint,
                    color = TextMain,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceHi)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        // 播放模式与播放控制合并到同一行（10 颗等宽按钮）
        val playMode by PlayerEngine.playMode.collectAsState()
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 26.dp, end = 26.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayMode.entries.forEachIndexed { i, m ->
                val active = playMode == m
                ActionButton(
                    text = if (active) "${m.glyph} ${m.label} ✓" else "${m.glyph} ${m.label}",
                    onClick = { PlayerEngine.setPlayMode(m) },
                    modifier = Modifier
                        .weight(1f)
                        .then(if (i == 0) Modifier.focusRequester(modeFocus) else Modifier)
                        .focusProperties {
                            down = firstFocus
                            up = FocusRequester.Cancel
                        },
                    primary = active,
                    expand = true,
                    fontSize = 14.sp,
                )
            }
            Box(
                Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(SurfaceHi)
            )
            // 这一行就是最底行，向上不再跳焦点，避免跑回被浮层盖住的左侧导航
            val upNone = Modifier.focusProperties { up = FocusRequester.Cancel }
            ActionButton("← 返回", onBack, modifier = Modifier.weight(1f).focusRequester(firstFocus).then(upNone), expand = true, fontSize = 14.sp)
            ActionButton("⏮ 上一首", { PlayerEngine.prev() }, modifier = Modifier.weight(1f).then(upNone), expand = true, fontSize = 14.sp)
            val playing = state.playing
            ActionButton(
                if (playing) "⏸ 暂停" else "▶ 播放",
                { PlayerEngine.toggle() },
                modifier = Modifier.weight(1.1f).then(upNone),
                primary = true,
                expand = true,
                fontSize = 14.sp,
            )
            ActionButton("⏭ 下一首", { PlayerEngine.next() }, modifier = Modifier.weight(1f).then(upNone), expand = true, fontSize = 14.sp)
            ActionButton("« 10s", { PlayerEngine.seekBy(-10_000) }, modifier = Modifier.weight(0.9f).then(upNone), expand = true, fontSize = 14.sp)
            ActionButton("10s »", { PlayerEngine.seekBy(10_000) }, modifier = Modifier.weight(0.9f).then(upNone), expand = true, fontSize = 14.sp)
            val song = state.song
            if (song != null && song.id > 0) {
                ActionButton(
                    text = if (downloading) "下载中…" else "⬇ 下载",
                    onClick = {
                        if (!downloading) {
                            downloading = true
                            downloadHint = "开始下载：${song.name}"
                            scope.launch {
                                val result = Downloads.download(context, song) { p ->
                                    // onProgress 在 IO 线程回调，写 Compose 状态要回主线程
                                    scope.launch(Dispatchers.Main) { downloadHint = "下载中 $p%" }
                                }
                                downloadHint = result.fold(
                                    onSuccess = { "已保存：${it.filePath}" },
                                    onFailure = { "下载失败：${it.message}" },
                                )
                                downloading = false
                            }
                        }
                    },
                    modifier = Modifier.weight(0.9f).then(upNone),
                    expand = true,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun AudioSurface(state: PlayState, sessionId: Int) {
    val song = state.song ?: return
    Column(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 32.dp, bottom = 104.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.width(340.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(262.dp).clip(RoundedCornerShape(18.dp)).background(SurfaceHi)) {
                    if (!song.cover.isNullOrBlank()) {
                        AsyncImage(
                            model = song.cover,
                            contentDescription = song.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text("♪", color = Accent, fontSize = 70.sp, modifier = Modifier.align(Alignment.Center))
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    text = song.name,
                    color = TextMain,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(text = song.artist, color = TextDim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            Spacer(Modifier.width(40.dp))

            // 歌词：右侧一整栏，水平居中，字号加大
            Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (state.lyrics.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("暂无歌词", color = TextDim, fontSize = 20.sp)
                    }
                } else {
                    val listState = rememberLazyListState()
                    val currentIndex = state.lyrics.indexOfLast { it.timeMs <= state.positionMs }
                    LaunchedEffect(currentIndex) {
                        if (currentIndex >= 0) {
                            listState.animateScrollToItem((currentIndex - 2).coerceAtLeast(0))
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        itemsIndexed(state.lyrics) { i, line ->
                            val active = i == currentIndex
                            Text(
                                text = line.text.ifBlank { "♪" },
                                color = if (active) Accent else TextDim,
                                fontSize = if (active) 26.sp else 20.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        // 进度条横向铺满，时间放在两端
        val fraction = if (state.durationMs > 0) {
            (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
        } else 0f
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(text = fmtDuration(state.positionMs), color = TextDim, fontSize = 15.sp)
            Spacer(Modifier.width(16.dp))
            Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(SurfaceHi)) {
                Box(Modifier.fillMaxWidth(fraction).height(8.dp).background(Accent))
            }
            Spacer(Modifier.width(16.dp))
            Text(
                text = fmtDuration(state.durationMs),
                color = TextDim,
                fontSize = 15.sp,
            )
        }

        Spacer(Modifier.height(12.dp))
        // 频谱整条横跨左右两栏
        SpectrumBars(
            sessionId = sessionId,
            playing = state.playing,
            modifier = Modifier.fillMaxWidth().height(68.dp),
        )
    }
}

@Composable
private fun VideoSurface(state: PlayState) {
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = PlayerEngine.getPlayer()
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        state.mv?.let { mv ->
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                Text(
                    text = "${mv.name} · ${mv.artist}",
                    color = TextMain,
                    fontSize = 17.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceHi)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

