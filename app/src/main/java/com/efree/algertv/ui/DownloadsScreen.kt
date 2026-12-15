package com.efree.algertv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.efree.algertv.data.DownloadRecord
import com.efree.algertv.data.Downloads
import com.efree.algertv.data.LocalMusic
import com.efree.algertv.player.PlayerEngine
import androidx.compose.ui.platform.LocalContext

@Composable
fun DownloadsScreen(onOpenPlayer: () -> Unit) {
    val context = LocalContext.current
    var records by remember { mutableStateOf(Downloads.list()) }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 26.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("已下载", color = TextMain, fontSize = 32.sp)
            Spacer(Modifier.width(18.dp))
            Text("共 ${records.size} 首", color = TextDim, fontSize = 16.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text("保存目录：${LocalMusic.downloadedDir(context).absolutePath}", color = TextDim, fontSize = 15.sp)
        Spacer(Modifier.height(14.dp))
        if (records.isEmpty()) {
            MessageBox("还没有下载过歌曲，到播放页点「⬇ 下载」")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp, end = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(records) { i, record ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            SongRow(
                                index = i + 1,
                                title = record.name,
                                artist = record.artist,
                                trailing = "播放",
                                modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                                onClick = {
                                    PlayerEngine.playLocal(record.filePath, record.name, record.artist)
                                    onOpenPlayer()
                                },
                            )
                        }
                        Spacer(Modifier.width(20.dp))
                        ActionButton("删除", {
                            Downloads.remove(record)
                            records = Downloads.list()
                        })
                    }
                }
            }
        }
    }
}

