package com.efree.algertv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.efree.algertv.data.Api
import com.efree.algertv.data.Settings
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var apiBase by remember { mutableStateOf(Settings.apiBase) }
    var editing by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf(Settings.sourceMode) }
    var musicSource by remember { mutableStateOf(Settings.musicSource) }
    val firstFocus = remember { FocusRequester() }
    val scrollState = androidx.compose.foundation.rememberScrollState()
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: ""
    }

    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    // 键盘展开后整块要能露出来，滚到底
    androidx.compose.runtime.LaunchedEffect(editing) {
        if (editing) {
            kotlinx.coroutines.delay(250)
            runCatching { scrollState.animateScrollTo(scrollState.maxValue) }
        }
    }

    // 内容比一屏长（尤其弹出键盘时），整页可滚动，避免互相压盖
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 40.dp, vertical = 26.dp),
    ) {
        Text("设置", color = TextMain, fontSize = 32.sp)
        Spacer(Modifier.height(18.dp))

        Text("音源", color = TextDim, fontSize = 16.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ActionButton("内置音源（免配置）", {
                Settings.sourceMode = "builtin"
                mode = "builtin"
                result = "已切到内置音源，可直接搜歌、听榜单"
            }, primary = mode == "builtin")
            Spacer(Modifier.width(12.dp))
            ActionButton("自建服务", {
                Settings.sourceMode = "custom"
                mode = "custom"
                result = "已切到自建服务，请填好下面的地址并测试"
            }, primary = mode == "custom")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (mode == "builtin" || Settings.apiBase.isBlank()) {
                "当前生效：内置音源（直连 酷我 / 5sing / Jamendo / Audius + 网易云）"
            } else {
                "当前生效：自建服务"
            },
            color = Accent,
            fontSize = 15.sp,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "内置音源免配置即可搜索、听榜单与歌单；自建服务额外支持每日推荐、搜歌单、MV 与音源解析",
            color = TextDim,
            fontSize = 14.sp,
        )

        if (mode == "builtin" && Settings.apiBase.isBlank()) {
            Spacer(Modifier.height(16.dp))
            Text("内置音乐库（换库可以躲开单库没版权的歌）", color = TextDim, fontSize = 16.sp)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.efree.algertv.data.BuiltinSource.sources.forEachIndexed { index, src ->
                    if (index > 0) Spacer(Modifier.width(10.dp))
                    ActionButton(src.label, {
                        Settings.musicSource = src.id
                        musicSource = src.id
                        result = "已切到${src.label}，重新搜索即可"
                    }, primary = musicSource == src.id)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "当前曲库：${com.efree.algertv.data.BuiltinSource.currentSource().label}" +
                    "（这里选的是聚合接口的曲库；搜索会先走直连源，聚合与直连都拿不到才换源）",
                color = Accent,
                fontSize = 15.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "实测 2026-12：直连 酷我 / 5sing / Jamendo / Audius 均可搜可播，不经过任何中转；" +
                    "聚合接口（网易云节点）用来补榜单、歌单和冷门歌，它限流时会自动退回直连源取流。",
                color = TextDim,
                fontSize = 14.sp,
            )
        }

        Spacer(Modifier.height(22.dp))
        Text("音乐 API 服务地址（自建服务模式用）", color = TextDim, fontSize = 16.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FocusTile(
                onClick = { editing = true },
                modifier = Modifier.width(560.dp).focusRequester(firstFocus),
                shape = RoundedCornerShape(12.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                    Text(
                        text = apiBase.ifBlank { "点这里填写，如 http://192.168.1.10:30488" },
                        color = if (apiBase.isBlank()) TextDim else TextMain,
                        fontSize = 17.sp,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            ActionButton("测试连接", {
                testing = true
                result = null
                scope.launch {
                    if (apiBase.isNotBlank()) Settings.apiBase = apiBase
                    val ok = Api.ping()
                    result = if (ok) {
                        "连接成功，音源可用（${Api.sourceLabel}）"
                    } else if (Api.isBuiltin) {
                        "内置音源暂时连不上，检查盒子网络或稍后再试"
                    } else {
                        "连不上：检查地址、端口和局域网是否互通"
                    }
                    testing = false
                }
            }, primary = true)
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = when {
                testing -> "正在测试…"
                result != null -> result!!
                else -> "接口示例：/search、/playlist/detail、/song/url/v1、/lyric、/mv/url（NeteaseCloudMusicApi 标准接口）"
            },
            color = if (result?.startsWith("连接成功") == true) Accent else TextDim,
            fontSize = 14.sp,
        )

        if (editing) {
            Spacer(Modifier.height(16.dp))
            VirtualKeyboard(
                value = apiBase,
                onChange = { apiBase = it },
                onConfirm = {
                    Settings.apiBase = apiBase
                    editing = false
                    result = "已保存地址"
                },
                onClose = { editing = false },
            )
        }

        Spacer(Modifier.height(26.dp))
        // 键盘展开时把下面的说明区先收起来，避免键盘被屏幕底边裁掉
        if (!editing) {
            Divider()
        Spacer(Modifier.height(20.dp))
        Text("下载目录", color = TextDim, fontSize = 16.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            com.efree.algertv.data.LocalMusic.downloadedDir(context).absolutePath,
            color = TextMain,
            fontSize = 17.sp,
        )
        Spacer(Modifier.height(20.dp))
        Text("使用提示", color = TextDim, fontSize = 16.sp)
        Spacer(Modifier.height(6.dp))
        listOf(
            "1. 遥控器方向键移动焦点，确认键点选；播放页里左右键可切歌。",
            "2. 搜索支持虚拟键盘输入拼音/英文；插 U 盘或蓝牙键盘可直接打中文。",
            "3. API 服务建议跑在路由器、NAS 或电脑上（docker run -p 30488:30488）。",
            "4. 本应用仅用于学习交流，请支持正版。",
        ).forEach {
            Text(it, color = TextDim, fontSize = 15.sp, modifier = Modifier.padding(vertical = 4.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Alger TV $versionName · 基于 AlgerMusicPlayer 的接口与设计思路重写的 TV 客户端",
            color = TextDim,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun Divider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(androidx.compose.ui.graphics.Color(0x22FFFFFF)),
    )
}
