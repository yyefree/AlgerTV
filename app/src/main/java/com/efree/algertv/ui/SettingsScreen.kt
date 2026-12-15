package com.efree.algertv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.efree.algertv.data.Api
import com.efree.algertv.data.Settings
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    val scope = rememberCoroutineScope()
    var apiBase by remember { mutableStateOf(Settings.apiBase) }
    var editing by remember { mutableStateOf(apiBase.isBlank()) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null)}
    var mode by remember { mutableStateOf(Settings.sourceMode) }
    val firstFocus = remember { FocusRequester() }

    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 26.dp)) {
        Text("设置", color = TextMain, fontSize = 30.sp)
        Spacer(Modifier.height(18.dp))

        Text("音源", color = TextDim, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ActionButton("内置音源（免配置）", {
                Settings.sourceMode = "builtin"
                mode = "builtin"
                result = "已切到内置音源，可直接搜歌、听榜单"
            }, primary = mode == "builtin")
            Spacer(Modifier.width(10.dp))
            ActionButton("自建服务", {
                Settings.sourceMode = "custom"
                mode = "custom"
                result = "已切到自建服务，请填好下面的地址并测试"
            }, primary = mode == "custom")
            Spacer(Modifier.width(16.dp))
            Text(
                text = if (mode == "builtin" || Settings.apiBase.isBlank()) {
                    "当前生效：内置音源（网易云公开节点）"
                } else {
                    "当前生效：自建服务"
                },
                color = Accent,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "内置音源免配置即可搜索、听榜单与歌单；自建服务额外支持每日推荐、搜歌单、MV 与音源解析",
            color = TextDim,
            fontSize = 11.sp,
        )

        Spacer(Modifier.height(20.dp))
        Text("音乐 API 服务地址（自建服务模式用）", color = TextDim, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FocusTile(
                onClick = { editing = true },
                modifier = Modifier.width(520.dp).focusRequester(firstFocus),
                shape = RoundedCornerShape(12.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                    Text(
                        text = apiBase.ifBlank { "点这里填写，如 http://192.168.1.10:30488" },
                        color = if (apiBase.isBlank()) TextDim else TextMain,
                        fontSize = 16.sp,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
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
            fontSize = 13.sp,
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
        Divider()
        Spacer(Modifier.height(20.dp))
        val context = androidx.compose.ui.platform.LocalContext.current
        Text("下载目录", color = TextDim, fontSize = 13.sp)
        Text(
            com.efree.algertv.data.LocalMusic.downloadedDir(context).absolutePath,
            color = TextMain,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(18.dp))
        Text("使用提示", color = TextDim, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        listOf(
            "1. 遥控器方向键移动焦点，确认键点选；播放页里左右键可切歌。",
            "2. 搜索支持虚拟键盘输入拼音/英文；插 U 盘或蓝牙键盘可直接打中文。",
            "3. API 服务建议跑在路由器、NAS 或电脑上（docker run -p 30488:30488）。",
            "4. 本应用仅用于学习交流，请支持正版。",
        ).forEach {
            Text(it, color = TextDim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text("Alger TV 1.0.0 · 基于 AlgerMusicPlayer 的接口与设计思路重写的 TV 客户端", color = TextDim, fontSize = 11.sp)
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

