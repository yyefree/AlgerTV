package com.efree.algertv.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.mutableStateOf

/**
 * 语音助手：外部识别结果的「展示 + 分发」层。
 *
 * 离线识别（UDP 50860 收 PCM + sherpa-onnx）在小智退到后台时由播放器接管，
 * 小智在前台时自动让位给它自己那套在线识别（见 [LocalVoice]）。
 * 外加两个外部入口，文字从哪来都往 [showExternal] 丢一行就行。
 * 播放器这边只保留两个入口：
 *
 *   小智在线识别    [MusicBridge]  HTTP 127.0.0.1:4533 → 本文件
 *   广播 / adb      [MainActivity] ACTION_TEXT → 本文件
 *
 *   展示           [VoiceAssistant] 本文件：字幕显示多久
 *   执行           [VoiceCommands] 把一句话变成点播或播放控制
 *
 * 播放器不知道自己不是「识别器」，文字从哪来都往 [showExternal] 丢一行就行。
 */
object VoiceAssistant {

    private const val TAG = "AlgerTVVoice"

    /** 浮层要显示的东西；Compose 直接读 [ui] */
    data class Ui(
        val visible: Boolean = false,
        val listening: Boolean = false,
        val text: String = "",
        val status: String = "",
    )

    private val main = Handler(Looper.getMainLooper())
    private val _ui = mutableStateOf(Ui())

    val ui: Ui get() = _ui.value

    /** 按住话筒键，开始一段（小智在后台时由本应用识别） */
    fun begin() {
        Log.i(TAG, "语音助手：开始聆听")
        post {
            _ui.value = Ui(visible = true, listening = true, text = "", status = "正在聆听…")
        }
    }

    /** 识别中的临时结果，边说边变 */
    fun partial(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        post {
            val cur = _ui.value
            if (cur.visible && cur.listening && cur.text == t) return@post
            _ui.value = cur.copy(visible = true, listening = true, text = t, status = "正在聆听…")
        }
    }

    /**
     * 一句话结束：先把最终文字摆上去，再交给命令层。
     * 空结果不往下传，只留一句「没听清」，免得把空关键词丢进搜索里。
     */
    fun onRecognized(ctx: Context, raw: String) {
        val text = raw.trim()
        Log.i(TAG, "语音助手：识别完成「$text」")
        post {
            _ui.value = Ui(
                visible = true,
                listening = false,
                text = text,
                status = if (text.isEmpty()) "没听清，再说一次" else "已识别",
            )
        }
        if (text.isEmpty()) return
        dispatch(ctx, text)
    }

    /** 外部（小智 / adb / 广播）也可以借用这块浮层显示一下收到的文本 */
    fun showExternal(text: String) {
        post {
            _ui.value = Ui(visible = true, listening = false, text = text.trim(), status = "收到语音指令")
        }
    }

    fun hide() {
        post { _ui.value = _ui.value.copy(visible = false) }
    }

    /** 控制词优先，其余当点播关键词（中文模型输出通常不带空格，两种都兼容） */
    private fun dispatch(app: Context, text: String) {
        val flat = text.replace(" ", "")
        val cmd = when {
            flat.contains("暂停") || flat.contains("别放了") -> "pause"
            flat.contains("继续播放") || flat.contains("继续") || flat.contains("恢复播放") -> "play"
            flat.contains("下一首") || flat.contains("下一个") || flat.contains("换一首") -> "next"
            flat.contains("上一首") || flat.contains("上一个") -> "prev"
            flat.contains("停止播放") || flat.contains("停止") -> "stop"
            else -> null
        }
        if (cmd != null) {
            Log.i(TAG, "本地语音控制：$cmd")
            VoiceCommands.handle(app, VoiceCommands.ACTION_CMD, null, null, cmd)
            return
        }
        VoiceCommands.handle(app, VoiceCommands.ACTION_PLAY, text, null, null)
    }

    private fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}
