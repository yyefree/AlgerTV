package com.efree.algertv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.efree.algertv.data.Api
import com.efree.algertv.data.PlaylistItem
import com.efree.algertv.data.Song
import com.efree.algertv.player.PlayMode
import com.efree.algertv.player.PlayerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Dest {
    data object Home : Dest
    data object Search : Dest
    data object Open : Dest
    data object Local : Dest
    data object Downloads : Dest
    data object Settings : Dest
    data class Playlist(val item: PlaylistItem) : Dest
}

private enum class Rail(val label: String, val glyph: String) {
    Home("推荐", "⌂"),
    Search("搜索", "⌕"),
    Open("发现", "✦"),
    Local("本地", "▤"),
    Downloads("下载", "⬇"),
    Settings("设置", "⚙"),
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun App() {
    val context = LocalContext.current
    var stack by remember { mutableStateOf(listOf<Dest>(Dest.Home)) }
    var showPlayer by remember { mutableStateOf(false) }
    var showMvPlayer by remember { mutableStateOf(false) }
    // 首页再按一次返回键退出的时间戳
    var lastBackAt by remember { mutableStateOf(0L) }
    val state by PlayerEngine.state.collectAsState()
    // 侧栏「随便听听 + 6 个入口」每个键一个 requester：列内上下键走这条链，
    // 底部迷你条按左键也回到第 0 个。
    // 不显式接的话，迷你条里的 ⏸ / ▶ 会在同一行内自己循环，遥控器左键永远走不出那三个按钮。
    val railReqs = remember { List(Rail.entries.size + 1) { androidx.compose.ui.focus.FocusRequester() } }

    val current = stack.last()

    fun openPlaylist(item: PlaylistItem) {
        stack = stack + Dest.Playlist(item)
    }

    fun playSongs(list: List<Song>, index: Int) {
        if (list.isEmpty()) return
        PlayerEngine.playSong(list[index.coerceIn(0, list.lastIndex)], list, index.coerceIn(0, list.lastIndex))
        showPlayer = true
    }

    fun go(dest: Dest) {
        stack = listOf(dest)
    }

    // 随便听听：随机挑一个榜单、随机挑一首，开整张榜单当队列并切到随机模式
    val scope = rememberCoroutineScope()
    var casualBusy by remember { mutableStateOf(false) }

    fun casualListen() {
        if (casualBusy) return
        casualBusy = true
        scope.launch {
            // 用 try/finally 复位，不再挂 invokeOnCompletion：
            // 那个回调的线程不保证是主线程，写 Compose 状态会有隐患
            try {
                var played = false
                val charts = runCatching {
                    withContext(Dispatchers.IO) { Api.toplist() }
                }.getOrDefault(emptyList()).filter { it.id > 0 }.shuffled()
                // 上游节点抽风时（503 / 521）换几个榜单再试，最多试 5 次
                for (chart in charts.take(5)) {
                    val songs = runCatching {
                        withContext(Dispatchers.IO) { Api.playlistFull(chart.id).second }
                    }.getOrNull().orEmpty().filter { it.id > 0 }
                    if (songs.isNotEmpty()) {
                        val idx = songs.indices.random()
                        PlayerEngine.setPlayMode(PlayMode.SHUFFLE)
                        PlayerEngine.playSong(songs[idx], songs, idx)
                        showMvPlayer = false
                        showPlayer = true
                        played = true
                        break
                    }
                    kotlinx.coroutines.delay(400)
                }
                if (!played) {
                    android.widget.Toast
                        .makeText(context, "音源暂时取不到歌，稍后再点一次", android.widget.Toast.LENGTH_SHORT)
                        .show()
                }
            } finally {
                casualBusy = false
            }
        }
    }

    // 语音点播（小智 / adb）触发的播放，直接翻到播放页
    val voiceOpen by com.efree.algertv.voice.VoiceUi.openPlayer.collectAsState()
    LaunchedEffect(voiceOpen) {
        if (voiceOpen > 0) showPlayer = true
    }

    BackHandler(enabled = true) {
        when {
            showPlayer && showMvPlayer -> {
                showPlayer = false
                showMvPlayer = false            }

            showPlayer -> showPlayer = false
            stack.size > 1 -> stack = stack.dropLast(1)
            // 已经在首页：连按两次返回键退出，单按只提示一次
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackAt < 2000L) {
                    android.util.Log.i("AlgerTvBack", "double back -> finish, activity=" + findActivity(context))
                    findActivity(context)?.finish()
                } else {
                    lastBackAt = now
                    android.widget.Toast
                        .makeText(context, "再按一次返回键退出", android.widget.Toast.LENGTH_SHORT)
                        .show()
                }
            }
        }
    }

    // 播放页是全屏浮层：它盖在上面时必须把下层的焦点整棵关掉，
    // 否则遥控器方向键会把焦点挪到看不见的按钮上，按确认就误触（偷偷打开歌单之类）
    val railAndPages: Modifier = Modifier
        .fillMaxSize()
        .background(Bg)
        .then(if (showPlayer) Modifier.focusProperties { canFocus = false } else Modifier)

    Row(railAndPages) {
        // 左侧导航
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(132.dp)
                .background(ColorSurface()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "ALGER",
                color = Accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 22.dp, bottom = 14.dp),
            )
            // 随便听听：一键随机开播，不走页面切换。
            // 图标与导航键同款单色字符、同字号、同留白，尺寸与外观和其它键完全一致。
            FocusTile(
                onClick = { casualListen() },
                modifier = Modifier
                    .width(108.dp)
                    .focusRequester(railReqs[0])
                    .focusProperties {
                        up = FocusRequester.Cancel
                        down = railReqs[1]
                    },
                shape = RoundedCornerShape(12.dp),
                background = androidx.compose.ui.graphics.Color.Transparent,
                scaleOnFocus = false,
            ) {
                RailKeyContent(
                    glyph = if (casualBusy) "…" else "⇄",
                    label = if (casualBusy) "找歌中" else "随便听听",
                    color = TextDim,
                )
            }
            Rail.entries.forEachIndexed { index, rail ->
                val selected = when (rail) {
                    Rail.Home -> current is Dest.Home
                    Rail.Search -> current is Dest.Search
                    Rail.Open -> current is Dest.Open
                    Rail.Local -> current is Dest.Local
                    Rail.Downloads -> current is Dest.Downloads
                    Rail.Settings -> current is Dest.Settings
                }
                FocusTile(
                    onClick = {
                        if (current is Dest.Playlist) stack = listOf(Dest.Home)
                        go(
                            when (rail) {
                                Rail.Home -> Dest.Home
                                Rail.Search -> Dest.Search
                                Rail.Open -> Dest.Open
                                Rail.Local -> Dest.Local
                                Rail.Downloads -> Dest.Downloads
                                Rail.Settings -> Dest.Settings
                            },
                        )
                    },
                    modifier = Modifier
                        .width(108.dp)
                        .focusRequester(railReqs[index + 1])
                        // 侧栏自成一条竖向链：不显式接的话，几何导航在「推荐」按↓就会直接
                        // 跳到右下方那条迷你播放条，中间几个入口全靠运气才按得到
                        .focusProperties {
                            up = if (index == 0) railReqs[0] else railReqs[index]
                            down = if (index == Rail.entries.lastIndex) {
                                FocusRequester.Cancel
                            } else {
                                railReqs[index + 2]
                            }
                        },
                    shape = RoundedCornerShape(12.dp),
                    background = if (selected) AccentDim else androidx.compose.ui.graphics.Color.Transparent,
                    // 选中项拿到焦点时保持绿色底，不换成灰色，选中/未选中观感和其它键一致
                    focusBackground = if (selected) AccentDim else SurfaceHi,
                    scaleOnFocus = false,
                ) {
                    RailKeyContent(
                        glyph = rail.glyph,
                        label = rail.label,
                        color = if (selected) TextMain else TextDim,
                    )
                }
            }
        }

        Column(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.weight(1f)) {
                when (val dest = current) {
                    is Dest.Home -> HomeScreen(
                        onOpenPlaylist = { openPlaylist(it) },
                        onOpenSettings = { go(Dest.Settings) },
                        overlayOpen = showPlayer,
                    )

                    is Dest.Search -> SearchScreen(
                        onOpenPlaylist = { openPlaylist(it) },
                        onPlaySongs = { list, index -> playSongs(list, index) },
                        onPlayMv = { mv ->
                            PlayerEngine.playVideo(mv)
                            showMvPlayer = true
                            showPlayer = true
                        },
                        onOpenSettings = { go(Dest.Settings) },
                    )

                    is Dest.Open -> OpenScreen(onOpenPlayer = { showMvPlayer = false; showPlayer = true })
                    is Dest.Local -> LocalScreen(onOpenPlayer = { showMvPlayer = false; showPlayer = true })
                    is Dest.Downloads -> DownloadsScreen(onOpenPlayer = { showMvPlayer = false; showPlayer = true })
                    is Dest.Settings -> SettingsScreen()
                    is Dest.Playlist -> PlaylistScreen(
                        playlist = dest.item,
                        onPlaySongs = { list, index -> playSongs(list, index) },
                        onPlayAll = { list -> playSongs(list, 0) },
                    )
                }
            }

            // 底部迷你播放条
            if (state.song != null && !showPlayer) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(76.dp)
                        .background(SurfaceBg)
                        .padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "♪ ${state.song?.name.orEmpty()}",
                        color = TextMain,
                        fontSize = 19.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(16.dp))
                    Text(
                        text = state.song?.artist.orEmpty(),
                        color = TextDim,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(20.dp))
                    ActionButton(
                        if (state.playing) "⏸" else "▶",
                        { PlayerEngine.toggle() },
                        modifier = Modifier.focusProperties { left = railReqs[0] },
                    )
                    Spacer(Modifier.width(10.dp))
                    ActionButton("打开播放页", { showMvPlayer = false; showPlayer = true })
                }
            }
        }
    }

    if (showPlayer) {
        Box(Modifier.fillMaxSize()) {
            PlayerScreen(
                state = state,
                context = context,
                onBack = { showPlayer = false; showMvPlayer = false },
            )
        }
    }

    // 语音助手浮层压在最上层：播放页打开时说话，字幕也要看得见
    VoiceOverlay()
}

private fun findActivity(ctx: android.content.Context?): android.app.Activity? {
    var c = ctx
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return c as? android.app.Activity
}

private fun ColorSurface() = androidx.compose.ui.graphics.Color(0xFF0E1524)

/**
 * 侧栏按钮的统一内容：图标 + 文字。
 * 图标固定占 30dp 高度并显式指定 lineHeight，避免「⇄」这类字符落到后备字体后
 * 行高比「⌂ ⌕ ▤」高出一截，把不同按钮撑成不同高度。
 */
@Composable
private fun RailKeyContent(glyph: String, label: String, color: androidx.compose.ui.graphics.Color) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(30.dp), contentAlignment = Alignment.Center) {
            Text(
                text = glyph,
                color = color,
                fontSize = 25.sp,
                lineHeight = 25.sp,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = color,
            fontSize = 15.sp,
            lineHeight = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}
