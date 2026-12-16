package com.efree.algertv.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.efree.algertv.data.Api
import com.efree.algertv.data.PlaylistItem
import com.efree.algertv.data.Song

@Composable
fun PlaylistScreen(
    playlist: PlaylistItem,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onPlayAll: (List<Song>) -> Unit,
) {
    var songs by remember { mutableStateOf(emptyList<Song>()) }
    var meta by remember { mutableStateOf(playlist) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }

    // 「播放全部」按钮要等歌曲加载完才出现，加载完再抢焦点，否则焦点会被左侧导航吃掉
    // 焦点真落上去就停手，别在用户已经动手之后还往回拽
    var gotFocus by remember { mutableStateOf(false) }
    LaunchedEffect(songs.isNotEmpty()) {
        if (!songs.isNotEmpty()) return@LaunchedEffect
        gotFocus = false
        repeat(4) {
            if (gotFocus) return@LaunchedEffect
            runCatching { firstFocus.requestFocus() }
            kotlinx.coroutines.delay(150)
        }
    }

    LaunchedEffect(playlist.id) {
        loading = true
        runCatching {
            val (loadedMeta, loadedSongs) = Api.playlistFull(playlist.id)
            meta = loadedMeta
            songs = loadedSongs
        }.onFailure { error = it.message ?: "歌单加载失败" }
        loading = false
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 26.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(150.dp).clip(RoundedCornerShape(12.dp)),
            ) {
                if (!meta.cover.isNullOrBlank()) {
                    AsyncImage(
                        model = meta.cover,
                        contentDescription = meta.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize()) { Text("♪", color = Accent, fontSize = 46.sp, modifier = Modifier.align(Alignment.Center)) }
                }
            }
            Spacer(Modifier.width(24.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = meta.name,
                    color = TextMain,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = buildString {
                        append("${songs.size} 首")
                        if (meta.playCountText.isNotBlank()) append(" · ${meta.playCountText}")
                        if (meta.desc.isNotBlank()) append(" · ${meta.desc.take(60)}")
                    },
                    color = TextDim,
                    fontSize = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(14.dp))
                if (songs.isNotEmpty()) {
                    ActionButton(
                "播放全部",
                { onPlayAll(songs) },
                modifier = Modifier
                    .focusRequester(firstFocus)
                    .onFocusChanged { if (it.isFocused) gotFocus = true },
                primary = true,
            )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        Box(Modifier.fillMaxSize()) {
            when {
                loading -> LoadingBox("加载歌单…")
                error != null -> MessageBox(error!!)
                songs.isEmpty() -> MessageBox("这个歌单没有可播放的曲目")
                else -> LazyColumn(
                    contentPadding = PaddingValues(bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(songs) { i, song ->
                        SongRow(
                            index = i + 1,
                            title = song.name,
                            artist = "${song.artist} · ${song.album}",
                            trailing = fmtDuration(song.durationMs),
                            onClick = { onPlaySongs(songs, i) },
                        )
                    }
                }
            }
        }
    }
}

