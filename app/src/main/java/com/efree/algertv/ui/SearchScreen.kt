package com.efree.algertv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.efree.algertv.data.Api
import com.efree.algertv.data.MvItem
import com.efree.algertv.data.PlaylistItem
import com.efree.algertv.data.Settings
import com.efree.algertv.data.Song
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class SearchTab(val label: String) {
    Songs("歌曲"), Playlists("歌单"), Mvs("MV")
}

@Composable
fun SearchScreen(
    onOpenPlaylist: (PlaylistItem) -> Unit,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onPlayMv: (MvItem) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(SearchTab.Songs) }
    var keyboardVisible by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var songs by remember { mutableStateOf(emptyList<Song>()) }
    var playlists by remember { mutableStateOf(emptyList<PlaylistItem>()) }
    var mvs by remember { mutableStateOf(emptyList<MvItem>()) }
    var hotWords by remember { mutableStateOf(emptyList<String>()) }
    var charts by remember { mutableStateOf(emptyList<PlaylistItem>()) }
    val scope = rememberCoroutineScope()
    val firstFocus = remember { FocusRequester() }
    val keyboardFocus = remember { FocusRequester() }
    val searchBtnFocus = remember { FocusRequester() }

    // 键盘开着时，返回键先收键盘（不再让外层把它当成退页面/退应用）
    BackHandler(enabled = keyboardVisible) { keyboardVisible = false }

    // 键盘收起后焦点会丢，主动挪到「搜索」按钮，避免按键落到左侧导航上
    LaunchedEffect(keyboardVisible) {
        if (!keyboardVisible) runCatching { searchBtnFocus.requestFocus() }
    }

    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    suspend fun runSearch(keyword: String, target: SearchTab = tab) {
        if (keyword.isBlank()) return
        loading = true
        error = null
        runCatching {
            when (target) {
                SearchTab.Songs -> songs = Api.searchSongs(keyword)
                SearchTab.Playlists -> playlists = Api.searchPlaylists(keyword)
                SearchTab.Mvs -> mvs = Api.searchMvs(keyword)
            }
        }.onFailure { error = it.message ?: "搜索失败" }
        loading = false
    }

    // 键盘上的「搜索」是在按键事件里触发的，先让这次按键走完再收起键盘，
    // 否则焦点会在收起瞬间落到左侧导航上，把这一次回车吃掉。
    fun submit() {
        val keyword = query
        keyboardVisible = false
        if (keyword.isBlank()) return
        scope.launch {
            delay(120)
            runSearch(keyword, tab)
        }
    }

    LaunchedEffect(Unit) {
        if (Settings.apiBase.isNotBlank()) {
            hotWords = runCatching { Api.hotSearch() }.getOrDefault(emptyList())
        }
        // 榜单是内置的，不走网络也能列出来，点开再拉歌单
        charts = runCatching { Api.toplist() }.getOrDefault(emptyList())
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("搜索", color = TextMain, fontSize = 32.sp)
            Spacer(Modifier.width(24.dp))
            FocusTile(
                onClick = { keyboardVisible = true },
                modifier = Modifier
                    .width(500.dp)
                    .focusRequester(firstFocus)
                    .focusProperties { down = keyboardFocus },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                    Text(
                        text = query.ifBlank { "点这里输入关键词…" },
                        color = if (query.isBlank()) TextDim else TextMain,
                        fontSize = 19.sp,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            ActionButton(
                text = "搜索",
                onClick = { submit() },
                modifier = Modifier.focusRequester(searchBtnFocus),
                primary = true,
            )
        }

        if (keyboardVisible) {
            Spacer(Modifier.height(14.dp))
            // 键盘在左、榜单在右：展开键盘时也能点着 16 个榜，不用先收起键盘
            Row(Modifier.fillMaxSize()) {
                VirtualKeyboard(
                    value = query,
                    onChange = { query = it },
                    onConfirm = { submit() },
                    onClose = { keyboardVisible = false },
                    modifier = Modifier.focusProperties { up = firstFocus },
                    focusRequester = keyboardFocus,
                )
                Spacer(Modifier.width(22.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(
                        text = "榜单（共 ${charts.size} 个）",
                        color = TextMain,
                        fontSize = 20.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                    ChartGrid(charts, onOpenPlaylist, columns = 2, compact = true)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        // 键盘展开时先把分类与结果藏起来，避免键盘把下面的列表挤成一条缝、互相压盖
        if (!keyboardVisible) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SearchTab.entries.forEach { t ->
                ActionButton(
                    text = t.label,
                    onClick = {
                        tab = t
                        keyboardVisible = false
                        if (query.isNotBlank()) scope.launch { runSearch(query, t) }
                    },
                    primary = tab == t,
                )
            }
        }

        if (charts.isNotEmpty() && songs.isEmpty() && playlists.isEmpty() && mvs.isEmpty() && !loading) {
            Spacer(Modifier.height(20.dp))
            SectionTitle("榜单", subtitle = "点开即听，共 ${charts.size} 个")
            // 4 列铺开，16 个榜全部显示，不用横向翻
            ChartGrid(charts, onOpenPlaylist, columns = 4)
            Spacer(Modifier.height(10.dp))
        }

        if (hotWords.isNotEmpty() && songs.isEmpty() && playlists.isEmpty() && mvs.isEmpty() && !loading) {
            Spacer(Modifier.height(20.dp))
            SectionTitle("热门搜索", subtitle = "直接点，不用打字")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(hotWords) { _, word ->
                    ActionButton(word, {
                        query = word
                        keyboardVisible = false
                        scope.launch { runSearch(word, tab) }
                    })
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxSize()) {
            when {
                loading -> LoadingBox("搜索中…")
                error != null -> MessageBox(error!!, "重试") {
                    scope.launch { runSearch(query, tab) }
                }
                else -> when (tab) {
                    SearchTab.Playlists -> if (Api.isBuiltin) {
                        MessageBox("内置音源只支持搜歌，歌单搜索需要自建服务", "去设置", onOpenSettings)
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 40.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(playlists) { _, item ->
                                SongRow(
                                    index = 0,
                                    title = item.name,
                                    artist = item.playCountText,
                                    trailing = "打开歌单",
                                    onClick = { onOpenPlaylist(item) },
                                )
                            }
                        }
                    }

                    SearchTab.Mvs -> if (Api.isBuiltin) {
                        MessageBox("内置音源不含 MV，想看 MV 请切到自建服务", "去设置", onOpenSettings)
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 40.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(mvs) { _, mv ->
                                SongRow(
                                    index = 0,
                                    title = mv.name,
                                    artist = mv.artist,
                                    trailing = "播放 MV",
                                    onClick = { onPlayMv(mv) },
                                )
                            }
                        }
                    }

                    SearchTab.Songs -> if (songs.isEmpty() && query.isNotBlank()) {
                        MessageBox("没搜到「$query」，换个关键词，或到设置里换个曲库", "去设置", onOpenSettings)
                    } else LazyColumn(
                        contentPadding = PaddingValues(bottom = 40.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        itemsIndexed(songs) { i, song ->
                            SongRow(
                                index = i + 1,
                                title = song.name,
                                artist = "${song.artist} · ${song.album}",
                                trailing = if (song.durationMs > 0) fmtDuration(song.durationMs) else "",
                                onClick = { onPlaySongs(songs, i) },
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

