package com.efree.algertv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.efree.algertv.data.OpenProvider
import com.efree.algertv.data.OpenSource
import com.efree.algertv.data.OpenTrack
import com.efree.algertv.player.PlayerEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 「发现」页：国外免费音源（Audius / ccMixter / 网络电台）。
 * 三家都免注册、免 API key，搜到什么点什么，直链直接交给播放器。
 */
@Composable
fun OpenScreen(onOpenPlayer: () -> Unit) {
    var provider by remember { mutableStateOf(OpenProvider.AUDIUS) }
    var query by remember { mutableStateOf("") }
    var keyboardVisible by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var tracks by remember { mutableStateOf(emptyList<OpenTrack>()) }
    val scope = rememberCoroutineScope()
    val chipFocus = remember { FocusRequester() }
    val keyboardFocus = remember { FocusRequester() }

    BackHandler(enabled = keyboardVisible) { keyboardVisible = false }

    fun load(p: OpenProvider = provider, q: String = query) {
        scope.launch {
            loading = true
            error = null
            runCatching { OpenSource.search(p, q.trim()) }
                .onSuccess { list ->
                    tracks = list
                    if (list.isEmpty()) error = "没搜到内容，换个关键词或换个音源"
                }
                .onFailure { error = "取不到数据：${it.message ?: "网络异常"}" }
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        // 进页面先把焦点落在当前音源标签上，遥控器第一步就能换源
        delay(180)
        runCatching { chipFocus.requestFocus() }
        load()
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 26.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("发现", color = TextMain, fontSize = 32.sp)
            Spacer(Modifier.width(18.dp))
            Text("国外免费音源 · 免注册", color = TextDim, fontSize = 16.sp)
        }
        Spacer(Modifier.height(14.dp))

        // focusGroup：遥控器左右键先在这行里走完音源标签，不会一步跳到下面的列表
        Row(Modifier.focusGroup(), verticalAlignment = Alignment.CenterVertically) {
            OpenProvider.entries.forEach { p ->
                ActionButton(
                    text = p.label,
                    onClick = {
                        provider = p
                        keyboardVisible = false
                        load(p, query)
                    },
                    primary = p == provider,
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .then(if (p == provider) Modifier.focusRequester(chipFocus) else Modifier),
                )
            }
            Spacer(Modifier.width(8.dp))
            ActionButton(
                text = if (query.isBlank()) "搜索关键词" else query,
                onClick = { keyboardVisible = true },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            ActionButton("重新加载", { load() }, primary = true)
        }

        Spacer(Modifier.height(8.dp))
        Text(provider.hint, color = TextDim, fontSize = 14.sp)

        if (keyboardVisible) {
            Spacer(Modifier.height(10.dp))
            VirtualKeyboard(
                value = query,
                onChange = { query = it },
                onConfirm = {
                    keyboardVisible = false
                    load(provider, query)
                },
                onClose = { keyboardVisible = false },
                focusRequester = keyboardFocus,
            )
        }

        Spacer(Modifier.height(10.dp))

        error?.let {
            Text(it, color = TextDim, fontSize = 15.sp)
            Spacer(Modifier.height(6.dp))
        }

        if (loading) {
            LoadingBox("正在访问 ${provider.label}…")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(tracks) { i, t ->
                    SongRow(
                        index = i + 1,
                        title = t.title,
                        artist = "${t.subtitle} · ${t.provider.label}".trim(' ', '·'),
                        trailing = if (t.provider == OpenProvider.RADIO) "直播" else fmtDuration(t.durationMs),
                        onClick = {
                            PlayerEngine.playExternal(tracks, i)
                            onOpenPlayer()
                        },
                    )
                }
            }
        }
    }
}
