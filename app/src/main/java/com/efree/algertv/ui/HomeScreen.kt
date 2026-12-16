package com.efree.algertv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.efree.algertv.data.Api
import com.efree.algertv.data.PlaylistItem
import com.efree.algertv.data.Settings

@Composable
fun HomeScreen(
    onOpenPlaylist: (PlaylistItem) -> Unit,
    onOpenSettings: () -> Unit,
    overlayOpen: Boolean = false,
) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var recommend by remember { mutableStateOf(emptyList<PlaylistItem>()) }
    var toplists by remember { mutableStateOf(emptyList<PlaylistItem>()) }
    var hot by remember { mutableStateOf(emptyList<PlaylistItem>()) }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        loading = true
        error = null
        runCatching {
            if (Api.supportsRecommend) {
                recommend = Api.personalized(12)
                hot = Api.topPlaylists(16)
            }
            toplists = Api.toplist()
        }.onFailure { error = it.message ?: "网络请求失败" }
        loading = false
    }

    // 内置音源没有「每日推荐」，原来的条件会让首屏永远拿不到焦点（遥控器按了没反应）
    val kick by com.efree.algertv.UiFocus.signal.collectAsState()
    // 只补「首次挂载 requester 还没 attach」的失败：焦点一旦落下就停手，不再把用户挪走的方向拽回
    var gotFocus by remember { mutableStateOf(false) }
    LaunchedEffect(kick, overlayOpen) {
        if (overlayOpen) return@LaunchedEffect
        gotFocus = false
        repeat(3) {
            if (gotFocus) return@LaunchedEffect
            runCatching { firstFocus.requestFocus() }
            kotlinx.coroutines.delay(200)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "推荐",
            color = TextMain,
            fontSize = 32.sp,
            modifier = Modifier.padding(start = 40.dp, top = 30.dp, bottom = 6.dp),
        )
        Text(
            text = "音源：" + Api.sourceLabel + if (Api.isBuiltin) "（免配置，已内置）" else "",
            color = TextDim,
            fontSize = 16.sp,
            modifier = Modifier.padding(start = 42.dp, bottom = 10.dp),
        )

        when {
            loading -> LoadingBox()
            error != null -> MessageBox(error!!, "去设置", onOpenSettings)
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 8.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (recommend.isNotEmpty()) {
                item {
                    SectionTitle("每日推荐歌单", subtitle = "根据热度与口味挑的")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        itemsIndexed(recommend) { i, item ->
                            CoverCard(
                                title = item.name,
                                subtitle = item.playCountText.ifBlank { null },
                                cover = item.cover,
                                onClick = { onOpenPlaylist(item) },
                                modifier = if (i == 0) {
                                    Modifier
                                        .focusRequester(firstFocus)
                                        .onFocusChanged { if (it.isFocused) gotFocus = true }
                                } else {
                                    Modifier
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
                }
                item {
                    SectionTitle("排行榜", subtitle = if (Api.isBuiltin) "内置 ${toplists.size} 个榜单，全部铺在一屏" else "飙升、热歌、新歌")
                    // 4 列铺开：16 个榜一屏看全，遥控器四向都能走到，不用横向翻
                    // 没有推荐位时（内置音源）焦点就落在榜单第一项，别再去问一个不存在的 requester
                    ChartGrid(
                        toplists,
                        onOpenPlaylist,
                        columns = 4,
                        firstFocus = if (recommend.isEmpty()) firstFocus else null,
                        onFirstFocused = { gotFocus = true },
                    )
                    Spacer(Modifier.height(18.dp))
                }
                if (Api.isBuiltin) {
                    item {
                        Text(
                            "想听每日推荐、搜歌单、看 MV？到「设置」把音源切成自建服务即可解锁",
                            color = TextDim,
                            fontSize = 16.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                if (hot.isNotEmpty()) {
                    item {
                        SectionTitle("热门歌单", subtitle = "大家都在听")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            itemsIndexed(hot) { _, item ->
                                CoverCard(
                                    title = item.name,
                                    subtitle = item.playCountText.ifBlank { null },
                                    cover = item.cover,
                                    onClick = { onOpenPlaylist(item) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

