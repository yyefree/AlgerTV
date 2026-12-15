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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.efree.algertv.data.Api
import com.efree.algertv.data.PlaylistItem
import com.efree.algertv.data.Settings

@Composable
fun HomeScreen(
    onOpenPlaylist: (PlaylistItem) -> Unit,
    onOpenSettings: () -> Unit,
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
        if (Settings.apiBase.isBlank()) {
            error = "还没有配置音乐 API 服务地址，先去「设置」填一个"
            loading = false
            return@LaunchedEffect
        }
        runCatching {
            recommend = Api.personalized(12)
            toplists = Api.toplist()
            hot = Api.topPlaylists(16)
        }.onFailure { error = it.message ?: "网络请求失败" }
        loading = false
    }

    LaunchedEffect(loading) {
        if (!loading && error == null && recommend.isNotEmpty()) {
            runCatching { firstFocus.requestFocus() }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "推荐",
            color = TextMain,
            fontSize = 30.sp,
            modifier = Modifier.padding(start = 40.dp, top = 32.dp, bottom = 6.dp),
        )
        Text(
            text = if (Settings.apiBase.isBlank()) "未配置 API" else "音源：${Settings.apiBase}",
            color = TextDim,
            fontSize = 12.sp,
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
                item {
                    SectionTitle("每日推荐歌单", subtitle = "根据热度与口味挑的")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        itemsIndexed(recommend) { i, item ->
                            CoverCard(
                                title = item.name,
                                subtitle = item.playCountText.ifBlank { null },
                                cover = item.cover,
                                onClick = { onOpenPlaylist(item) },
                                modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
                item {
                    SectionTitle("排行榜", subtitle = "飙升、热歌、新歌")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        itemsIndexed(toplists) { _, item ->
                            CoverCard(
                                title = item.name,
                                subtitle = item.desc.ifBlank { null },
                                cover = item.cover,
                                onClick = { onOpenPlaylist(item) },
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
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
