package com.efree.algertv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.efree.algertv.data.LocalMusic
import com.efree.algertv.data.LocalTrack
import com.efree.algertv.player.PlayerEngine
import kotlinx.coroutines.launch

@Composable
fun LocalScreen(onOpenPlayer: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf(emptyList<LocalTrack>()) }
    var loading by remember { mutableStateOf(true) }
    var hint by remember { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    fun reload() {
        scope.launch {
            loading = true
            tracks = LocalMusic.scan(context)
            loading = false
            if (tracks.isEmpty()) hint = "没扫到本地音乐：插 U 盘/移动硬盘后点「重新扫描」，或先下载几首"
        }
    }

    LaunchedEffect(Unit) { reload() }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 26.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("本地音乐", color = TextMain, fontSize = 30.sp)
            Spacer(Modifier.width(18.dp))
            Text("共 ${tracks.size} 首", color = TextDim, fontSize = 13.sp)
            Spacer(Modifier.width(20.dp))
            ActionButton("重新扫描", { hint = null; reload() }, modifier = Modifier.focusRequester(firstFocus), primary = true)
        }
        hint?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = TextDim, fontSize = 12.sp)
        }
        Spacer(Modifier.height(14.dp))
        if (loading) {
            LoadingBox("扫描存储…")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(tracks) { i, track ->
                    SongRow(
                        index = i + 1,
                        title = track.title,
                        artist = "${track.artist} · ${track.album}".trim(' ', '·'),
                        trailing = fmtDuration(track.durationMs),
                        onClick = {
                            PlayerEngine.playLocal(track.path, track.title, track.artist)
                            onOpenPlayer()
                        },
                    )
                }
            }
        }
    }
}
