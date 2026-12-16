package com.efree.algertv.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.efree.algertv.player.PlayerEngine
import kotlinx.coroutines.Dispatchers

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(state: PlayState, context: Context, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var downloadHint by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    val lyricFocus = remember { FocusRequester() }
    // 有些源返回的 LRC 全是没有文字的空白行（时间戳有、内容是空），这种等于没歌词：
    // 既不该把一整屏「♪」占位摆出来，也该让梦幻曲线顶上
    val hasLyrics = state.lyrics.any { it.text.isNotBlank() }
    // 歌词列表挂载后才开放「↓ 进歌词」；没歌词时给 Cancel，否则 requester 没有附着点会抛异常
    val lyricFocusDown =
        if (hasLyrics && state.videoUrl == null) lyricFocus else FocusRequester.Cancel
    val modeFocus = remember { FocusRequester() }
    val sessionId by PlayerEngine.audioSessionId.collectAsState()

    // 焦点落到「← 返回」就停手，别在用户已经按方向键之后还往回拽
    var gotFocus by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        repeat(4) {
            if (gotFocus) return@LaunchedEffect
            runCatching { firstFocus.requestFocus() }
            delay(150)
        }
    }

    // 下载提示 4 秒后自己消失，别一直挂在屏幕上（下载中每更新一次进度会重新计时）
    LaunchedEffect(downloadHint) {
        if (downloadHint == null) return@LaunchedEffect
        kotlinx.coroutines.delay(4000)
        downloadHint = null
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when {
            // 首次进入（还没有任何曲目）才整屏转圈；切歌时保留界面，只在顶部提示，避免整屏闪
            state.loading && state.error == null && state.song == null && state.mv == null ->
                LoadingBox("解析中…")
            state.videoUrl != null -> VideoSurface(state)
            state.song != null -> AudioSurface(state, sessionId, lyricFocus, firstFocus)
            else -> MessageBox("还没有在播放的内容")
        }

        // 顶部只留一条状态提示（错误 > 下载 > 解析中），三块同位置叠着会互相盖住
        val statusText: String? = state.error
            ?: downloadHint
            ?: "解析中…".takeIf { state.loading && (state.song != null || state.mv != null) }
        statusText?.let { text ->
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                Text(
                    text = text,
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
            // 这一行就是最底行：上下都不再跳焦点，避免跑回被浮层盖住的左侧导航
            val edgeNone = Modifier.focusProperties {
                up = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
            ActionButton(
                "← 返回",
                onBack,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(firstFocus)
                    .onFocusChanged { if (it.isFocused) gotFocus = true }
                    .focusProperties { up = FocusRequester.Cancel; down = lyricFocusDown },
                expand = true,
                fontSize = 14.sp,
            )
            ActionButton("⏮ 上一首", { PlayerEngine.prev() }, modifier = Modifier.weight(1f).then(edgeNone), expand = true, fontSize = 14.sp)
            val playing = state.playing
            ActionButton(
                if (playing) "⏸ 暂停" else "▶ 播放",
                { PlayerEngine.toggle() },
                modifier = Modifier.weight(1.1f).then(edgeNone),
                primary = true,
                expand = true,
                fontSize = 14.sp,
            )
            ActionButton("⏭ 下一首", { PlayerEngine.next() }, modifier = Modifier.weight(1f).then(edgeNone), expand = true, fontSize = 14.sp)
            ActionButton("« 10s", { PlayerEngine.seekBy(-10_000) }, modifier = Modifier.weight(0.9f).then(edgeNone), expand = true, fontSize = 14.sp)
            ActionButton("10s »", { PlayerEngine.seekBy(10_000) }, modifier = Modifier.weight(0.9f).then(edgeNone), expand = true, fontSize = 14.sp)
            // 下载按钮常驻占位：原来按「有没有可下载的歌」条件渲染，有歌/无歌来回切会让整行宽度跳动
            ActionButton(
                text = if (downloading) "下载中…" else "⬇ 下载",
                onClick = {
                    val target = state.song?.takeIf { it.id > 0 }
                    if (target == null) {
                        downloadHint = "当前曲目不支持下载（MV 或外部音源）"
                    } else if (!downloading) {
                        downloading = true
                        downloadHint = "开始下载：${target.name}"
                        scope.launch {
                            val result = Downloads.download(context, target) { p ->
                                // onProgress 在 IO 线程回调，写 Compose 状态要回主线程
                                scope.launch(Dispatchers.Main) { downloadHint = "下载中 $p%" }
                            }
                            downloadHint = result.fold(
                                // 只报文件名：完整路径是 /storage/emulated/0/Android/data/... 一长串，
                                // 720p 一行根本放不下，前 4 秒只能看到开头那几个目录名
                                onSuccess = { "已保存：${java.io.File(it.filePath).name}" },
                                onFailure = { "下载失败：${it.message}" },
                            )
                            downloading = false
                        }
                    }
                },
                modifier = Modifier.weight(0.9f).then(edgeNone),
                expand = true,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun AudioSurface(state: PlayState, sessionId: Int, lyricFocus: FocusRequester, backFocus: FocusRequester) {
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
                // 全是空白行也算没歌词（见 PlayerScreen 里的 hasLyrics 说明）
                val hasLyrics = state.lyrics.any { it.text.isNotBlank() }
                if (!hasLyrics) {
                    // 没歌词就放梦幻曲线：纯装饰动画，不取音频电平，几乎不吃性能
                    DreamWave(modifier = Modifier.weight(1f).fillMaxWidth())
                } else {
                    val listState = rememberLazyListState()
                    val currentIndex = state.lyrics.indexOfLast { it.timeMs <= state.positionMs }
                    val scope = rememberCoroutineScope()
                    // 用户手动翻词后暂停自动跟随 8 秒，免得刚往上翻又被拽回当前句
                    var follow by remember { mutableStateOf(true) }
                    LaunchedEffect(currentIndex, follow) {
                        if (follow && currentIndex >= 0) {
                            listState.animateScrollToItem((currentIndex - 2).coerceAtLeast(0))
                        }
                    }
                    LaunchedEffect(follow) {
                        if (!follow) {
                            delay(8_000)
                            follow = true
                        }
                    }
                    var lyricFocused by remember { mutableStateOf(false) }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .focusRequester(lyricFocus)
                            .focusProperties { down = backFocus }
                            .onFocusChanged { lyricFocused = it.isFocused }
                            .then(
                                if (lyricFocused) {
                                    Modifier.border(2.dp, AccentDim, RoundedCornerShape(16.dp))
                                } else {
                                    Modifier
                                }
                            )
                            .focusable()
                            .onKeyEvent { e ->
                                val step = when (e.key) {
                                    Key.DirectionDown -> 1
                                    Key.DirectionUp -> -1
                                    else -> 0
                                }
                                if (e.type != KeyEventType.KeyDown || step == 0) return@onKeyEvent false
                                val canScroll =
                                    if (step > 0) listState.canScrollForward else listState.canScrollBackward
                                if (canScroll) {
                                    follow = false
                                    scope.launch { listState.scrollBy(step * 150f) }
                                    true
                                } else {
                                    // 翻到头就交给焦点属性，↓ 会退回底部按钮行
                                    false
                                }
                            },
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
            // 浮层收起时必须解绑，否则 PlayerView 会继续占着播放器/渲染表面，切回音频后 MV 那一层还在
            onRelease = { view -> view.player = null },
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

