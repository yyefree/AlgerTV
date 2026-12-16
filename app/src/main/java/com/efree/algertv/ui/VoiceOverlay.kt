package com.efree.algertv.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.efree.algertv.voice.VoiceAssistant
import kotlinx.coroutines.delay

/**
 * 语音助手浮层：遥控器说话时，把离线识别的文字半透明地摆在屏幕下方。
 *
 * 只管画，不管识别也不管命令——状态全在 [VoiceAssistant]，
 * 所以这层能被播放页、首页、设置页任意一层盖住后仍然显示在最上面。
 */
@Composable
fun VoiceOverlay() {
    val ui = VoiceAssistant.ui
    if (!ui.visible) return

    // 说完之后再留一会儿让人看清，然后自己收起来
    LaunchedEffect(ui.visible, ui.listening, ui.text) {
        if (ui.visible && !ui.listening) {
            delay(2600)
            VoiceAssistant.hide()
        }
    }

    // 聆听时的呼吸点：没这个反馈，用户不知道麦克风到底开没开
    val breathe = rememberInfiniteTransition(label = "voiceDot")
    val dotAlpha by breathe.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(620), RepeatMode.Reverse),
        label = "voiceDotAlpha",
    )

    Box(
        modifier = Modifier.fillMaxSize().padding(bottom = 148.dp, start = 24.dp, end = 24.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                // 半透明：底下的封面、频谱、歌词都还能看见
                .background(Color(0xB3080D16), RoundedCornerShape(26.dp))
                .widthIn(min = 420.dp, max = 780.dp)
                .padding(horizontal = 30.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(
                            if (ui.listening) Color(0xFF32D583).copy(alpha = dotAlpha)
                            else Color(0xFF32D583),
                            CircleShape,
                        ),
                )
                Spacer(Modifier.size(10.dp))
                Text(
                    text = ui.status.ifBlank { if (ui.listening) "正在聆听…" else "已识别" },
                    color = Color(0xFF8FA3C0),
                    fontSize = 15.sp,
                )
            }

            val shown = ui.text.ifBlank { if (ui.listening) "请说要点播的歌名…" else "" }
            if (shown.isNotBlank()) {
                Text(
                    text = shown,
                    color = if (ui.text.isBlank()) Color(0xFF66748C) else Color.White,
                    fontSize = 27.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }

            if (!ui.listening && ui.text.isNotBlank()) {
                Text(
                    text = "说「下一首 / 暂停 / 继续」可以控制播放",
                    color = Color(0xFF5C6B84),
                    fontSize = 13.sp,
                )
            }
        }
    }
}
