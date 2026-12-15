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
import com.efree.algertv.player.PlayerEngine
import kotlinx.coroutines.launch

@Composable
fun PlayerScreen(state: PlayState, context: Context, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var downloadHint by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    val sessionId by PlayerEngine.audioSessionId.collectAsState()

    LaunchedEffect(Unit) {
        repeat(4) {
            runCatching { firstFocus.requestFocus() }
            kotlinx.coroutines.delay(150)
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when {
            state.loading -> LoadingBox("解析中…")
            state.videoUrl != null -> VideoSurface(state)
            state.song != null -> AudioSurface(state, sessionId)
            else -> MessageBox("还没有在播放的内容")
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

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 408.dp, end = 56.dp, top = 20.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionButton("← 返回", onBack, modifier = Modifier.focusRequester(firstFocus))
            ActionButton("⏮ 上一首", { PlayerEngine.prev() })
            val playing = state.playing
            ActionButton(if (playing) "⏸ 暂停" else "▶ 播放", { PlayerEngine.toggle() }, primary = true)
            ActionButton("⏭ 下一首", { PlayerEngine.next() })
            ActionButton("« 10s", { PlayerEngine.seekBy(-10_000) })
            ActionButton("10s »", { PlayerEngine.seekBy(10_000) })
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
                                    downloadHint = "下载中 $p%"
                                }
                                downloadHint = result.fold(
                                    onSuccess = { "已保存：${it.filePath}" },
                                    onFailure = { "下载失败：${it.message}" },
                                )
                                downloading = false
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun AudioSurface(state: PlayState, sessionId: Int) {
    val song = state.song ?: return
    Column(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 48.dp, bottom = 108.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.width(360.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(320.dp).clip(RoundedCornerShape(18.dp)).background(SurfaceHi)) {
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
            Spacer(Modifier.height(20.dp))
            Text(
                text = song.name,
                color = TextMain,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(text = song.artist, color = TextDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

            Spacer(Modifier.height(22.dp))
            val fraction = if (state.durationMs > 0) {
                (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
            } else 0f
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(SurfaceHi)) {
                Box(Modifier.fillMaxWidth(fraction).height(6.dp).background(Accent))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = fmtProgress(state.positionMs, state.durationMs),
                color = TextDim,
                fontSize = 12.sp,
            )
        }

        Spacer(Modifier.width(44.dp))

        Column(Modifier.weight(1f)) {
            Text("歌词", color = TextDim, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            if (state.lyrics.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("暂无歌词", color = TextDim, fontSize = 16.sp)
                }
            } else {
                val listState = rememberLazyListState()
                val currentIndex = state.lyrics.indexOfLast { it.timeMs <= state.positionMs }
                LaunchedEffect(currentIndex) {
                    if (currentIndex >= 0) {
                        listState.animateScrollToItem((currentIndex - 2).coerceAtLeast(0))
                    }
                }
                LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                    itemsIndexed(state.lyrics) { i, line ->
                        val active = i == currentIndex
                        Text(
                            text = line.text.ifBlank { "♪" },
                            color = if (active) Accent else TextDim,
                            fontSize = if (active) 20.sp else 16.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
        }

        Spacer(Modifier.height(14.dp))
        // 频谱整条横跨左右两栏，从左边专辑封面下方一直铺到右边
        SpectrumBars(
            sessionId = sessionId,
            playing = state.playing,
            modifier = Modifier.fillMaxWidth().height(96.dp),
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
                    fontSize = 15.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceHi)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

