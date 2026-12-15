package com.efree.algertv.voice

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * 夏杰语音（com.peasun.aispeech）开放接口桥。
 *
 * 盒子上自带夏杰语音做麦克风与识别，它允许第三方应用注册成「语音能力方」：
 * 注册后，识别文本会通过 `com.peasun.aispeech.action.query` 发给注册过的应用。
 * 这样不碰小智（SYSTEM/PRIVILEGED，重装风险高）也能让 AlgerTV 接住「播放 XX」。
 */
object PeasunBridge {

    private const val TAG = "AlgerTVVoice"

    const val PKG = "com.peasun.aispeech"
    const val A_QUERY = "com.peasun.aispeech.action.query"
    const val A_REG = "com.peasun.aispeech.action.app.register"
    const val A_UNREG = "com.peasun.aispeech.action.app.unregister"
    const val A_QUERY_ACK = "com.peasun.aispeech.action.query.recieve"

    /** 点歌意图关键词 */
    private val PLAY_KEYS = listOf(
        "播放", "放首", "放一首", "放个", "来一首", "来首", "来点音乐", "点歌", "点播",
        "想听", "我要听", "唱一首", "唱个", "听歌", "放音乐", "换首歌", "换个歌",
    )

    /** 播放控制意图：顺序不能乱，先匹配长的 */
    private val CMD_KEYS = listOf(
        "下一首" to "next", "切歌" to "next", "下一曲" to "next",
        "上一首" to "prev", "上一曲" to "prev",
        "暂停" to "pause", "停一下" to "pause",
        "继续" to "play", "接着放" to "play",
        "停止播放" to "stop", "别放了" to "stop", "关掉音乐" to "stop", "关音乐" to "stop",
    )

    fun register(ctx: Context) {
        runCatching {
            val i = Intent(A_REG).apply {
                component = ComponentName(PKG, "$PKG.aiopen.AIOpenReceiver")
                putExtra("category", 1L)
                putExtra("package_name", ctx.packageName)
                putExtra("api_package", ctx.packageName)
                putExtra("voice_switch", 1)
                putExtra("thirdAuthorize", 1)
            }
            ctx.sendBroadcast(i)
            Log.i(TAG, "夏杰注册已发送: ${ctx.packageName}")
        }.onFailure { Log.w(TAG, "夏杰注册失败: $it") }
    }

    fun unregister(ctx: Context) {
        runCatching {
            val i = Intent(A_UNREG).apply {
                component = ComponentName(PKG, "$PKG.aiopen.AIOpenReceiver")
                putExtra("package_name", ctx.packageName)
            }
            ctx.sendBroadcast(i)
        }
    }

    /** 回执给夏杰，表示这条查询被接了 */
    fun ack(ctx: Context, result: String) {
        runCatching {
            val i = Intent(A_QUERY_ACK).apply {
                setPackage(PKG)
                putExtra("result", result)
                putExtra("package_name", ctx.packageName)
            }
            ctx.sendBroadcast(i)
        }
    }

    fun receiver(ctx: Context) = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            val i = intent ?: return
            if (i.action != A_QUERY) return
            val text = i.getStringExtra("speech_text")
                ?: i.getStringExtra("text")
                ?: i.getStringExtra("keywords")
            Log.i(TAG, "夏杰 query: $text")
            if (text.isNullOrBlank()) return
            handle(ctx, text.trim())
        }
    }

    private fun handle(ctx: Context, raw: String) {
        val low = raw.lowercase()

        // 播放控制先判：短句里也常带「播放」二字，别被点歌分支抢走
        CMD_KEYS.firstOrNull { raw.contains(it.first) }?.let { (_, cmd) ->
            ack(ctx, "success")
            VoiceCommands.handle(ctx, VoiceCommands.ACTION_CMD, null, null, cmd)
            Log.i(TAG, "夏杰指令 → $cmd")
            return
        }

        if (PLAY_KEYS.none { raw.contains(it) }) return

        val wantMv = low.contains("mv") || raw.contains("视频") || raw.contains("画面")
        val kw = VoiceCommands.clean(raw)
        if (kw.isBlank()) {
            ack(ctx, "error")
            return
        }
        ack(ctx, "success")
        Log.i(TAG, "夏杰点播 → kw=$kw mv=$wantMv")
        VoiceCommands.handle(
            ctx,
            VoiceCommands.ACTION_PLAY,
            kw,
            if (wantMv) "mv" else "song",
            null,
        )
    }
}
