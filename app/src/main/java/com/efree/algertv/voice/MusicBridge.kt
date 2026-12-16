package com.efree.algertv.voice

import android.content.Context
import android.util.Log
import com.efree.algertv.player.PlayerEngine
import java.io.BufferedOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * 本地「假 xz-music」服务：让盒子上的小智把语音点歌交给我们放。
 *
 * 盒子上的语音链路是「遥控器 → hidraw → PCM → 小智 → 云端识别」。预装的夏杰语音在本机只是个空壳
 * （没有 ASR 服务，已从盒子上卸载），所以指望它广播识别文本行不通。
 *
 * 小智识别完会判定「是不是点歌」，命中就把关键词 GET 给它配置里的音乐服务
 * （默认 `http://192.168.9.9:4533`，fnOS 上的 xz-music）。我们在本机 4533 上冒充这个服务：
 *
 * - 收到 `/search?q=xxx`：关键词交给 AlgerTV 播放（自己的音源、歌词、频谱都还在）；
 * - 一律返回空数组，小智就不会再用 MediaPlayer 拉流（否则两个播放器抢音频焦点）。
 *
 * 需要把小智的 `music_url` 指到 `http://127.0.0.1:4533`（root 改 prefs 即可，不改它一行代码）。
 */
object MusicBridge {

    private const val TAG = "AlgerTVVoice"
    private const val PORT = 4533

    /** /search 的占位返回，只为让小智走「已找到」分支 */
    private const val PLACEHOLDER = """[{"id":"algertv","title":"AlgerTV","artist":"语音点播"}]"""

    @Volatile
    private var started = false
    private var server: ServerSocket? = null

    /** 小智的 query() 已经把「播放/来一首」剥掉了，但控制类短句会原样过来 */
    private val CMD_KEYS = listOf(
        "下一首" to "next", "下一曲" to "next", "切歌" to "next", "换首歌" to "next", "换个歌" to "next",
        "上一首" to "prev", "上一曲" to "prev",
        "暂停" to "pause",
        "继续" to "play",
        "停止播放" to "stop", "别放了" to "stop", "关掉音乐" to "stop", "关音乐" to "stop",
    )

    fun start(ctx: Context) {
        if (started) return
        started = true
        val app = ctx.applicationContext
        thread(name = "xz-music-bridge", isDaemon = true) {
            try {
                val s = ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"))
                server = s
                Log.i(TAG, "假 xz-music 服务已就绪 127.0.0.1:$PORT")
                while (!s.isClosed) {
                    val c = try {
                        s.accept()
                    } catch (t: Throwable) {
                        if (s.isClosed) break else continue
                    }
                    runCatching { handle(app, c) }.onFailure {
                        // 以前这里静默吞异常，语音指令失效时没有任何线索
                        Log.w(TAG, "处理小智请求失败", it)
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "假 xz-music 服务启动失败（端口被占？）: $t")
                started = false
            }
        }
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        started = false
    }

    private fun handle(ctx: Context, socket: Socket) {
        socket.use { s ->
            s.soTimeout = 4000
            val reader = s.getInputStream().bufferedReader()
            val requestLine = reader.readLine() ?: return
            // 把剩下的头读完，避免对端 reset
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }
            val parts = requestLine.split(' ')
            val path = parts.getOrNull(1).orEmpty()
            Log.i(TAG, "小智音乐请求: $requestLine")

            val q = queryParam(path, "q")
            when {
                path.startsWith("/search") -> {
                    if (!q.isNullOrBlank()) dispatch(ctx, q)
                    // 回一条占位曲目：让 小智 认为「找到了」，不再弹「曲库里没找到这首歌」的字幕；
                    // 随后的 /stream 一律 404，它的 MediaPlayer 直接失败退出，不会出声抢音频焦点
                    reply(s, PLACEHOLDER)
                }

                path.startsWith("/random") -> reply(s, "[]")
                else -> reply(s, "[]", 404)
            }
        }
    }

    private fun dispatch(ctx: Context, raw: String) {
        val text = raw.trim()
        // 小智的识别在它自己那边做，但文字照样丢给助手浮层：一条链路、一种观感
        VoiceAssistant.showExternal(text)
        CMD_KEYS.firstOrNull { text.contains(it.first) }?.let { (_, cmd) ->
            Log.i(TAG, "小智 → 控制指令 $cmd")
            VoiceCommands.handle(ctx, VoiceCommands.ACTION_CMD, null, null, cmd)
            return
        }
        val wantMv = text.lowercase().contains("mv") || text.contains("视频")
        val kw = VoiceCommands.clean(text)
        if (kw.isBlank()) return
        Log.i(TAG, "小智点播 → kw=$kw mv=$wantMv")
        VoiceCommands.handle(
            ctx,
            VoiceCommands.ACTION_PLAY,
            kw,
            if (wantMv) "mv" else "song",
            null,
        )
    }

    private fun queryParam(path: String, key: String): String? {
        val query = path.substringAfter('?', "")
        if (query.isEmpty()) return null
        query.split('&').forEach { pair ->
            val k = pair.substringBefore('=', "")
            if (k.equals(key, true)) {
                val v = pair.substringAfter('=', "")
                return runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
            }
        }
        return null
    }

    private fun reply(s: Socket, body: String, code: Int = 200) {
        val bytes = body.toByteArray()
        // 状态行必须带正确的 reason phrase，写成「404 OK」有些客户端会当成畸形响应
        val reason = if (code == 200) "OK" else "Not Found"
        val head = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray()
        BufferedOutputStream(s.getOutputStream()).use { out ->
            out.write(head)
            out.write(bytes)
            out.flush()
        }
    }

    /** 小智的「停止播放」会先 stop 自己的 MediaPlayer，这里只做 AlgerTV 侧暂停 */
    fun stopPlayback() {
        PlayerEngine.pause()
    }
}
