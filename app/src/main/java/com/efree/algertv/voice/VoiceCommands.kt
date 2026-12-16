package com.efree.algertv.voice

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.efree.algertv.data.Api
import com.efree.algertv.data.Song
import com.efree.algertv.player.PlayerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 语音点播入口（给小智、Tasker、Home Assistant、adb 之类的外部控制方用）。
 *
 * 1) 广播：`am broadcast -a com.efree.algertv.action.VOICE_PLAY --es kw "稻香" --es kind song`
 * 2) 拉起 Activity：`am start -n com.efree.algertv/.MainActivity -a com.efree.algertv.action.VOICE_PLAY --es kw "稻香" --es kind mv`
 *
 * 参数：`kw` 歌名/歌手+歌名；`kind` song（默认）或 mv；
 * 控制类用 `com.efree.algertv.action.VOICE_CMD` + `cmd` = play/pause/toggle/next/prev/stop
 */
object VoiceUi {
    /** 自增计数：App 侧监听它去打开播放页浮层 */
    val openPlayer = MutableStateFlow(0)

    fun requestPlayer() {
        openPlayer.value += 1
    }
}

object VoiceCommands {

    private const val TAG = "AlgerTVVoice"

    const val ACTION_PLAY = "com.efree.algertv.action.VOICE_PLAY"
    const val ACTION_CMD = "com.efree.algertv.action.VOICE_CMD"

    /** 只把一段文本交给语音助手浮层显示（外部识别器 / 自动化调试用），不影响播放 */
    const val ACTION_TEXT = "com.efree.algertv.action.VOICE_TEXT"
    const val EXTRA_KW = "kw"
    const val EXTRA_KIND = "kind"
    const val EXTRA_CMD = "cmd"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 只在句首剥离的动词/客套短语，长的在前。
     * 这里绝不能放单字（放/来/歌/的）：早先就是全局 replace 单字，
     * 「后来」被削成「后」、「情歌」被削成「情」，整首歌就点错了。
     */
    private val prefixNoise = listOf(
        "麻烦播放一下", "麻烦", "请播放", "帮我播放", "帮我点一首", "随便来一首",
        "播放一下", "播放", "放一下", "放一首", "放首", "放个",
        "来一首", "来首", "再来一首", "来点",
        "我要听", "我想听", "想听", "给我", "帮我",
        "点一首", "点首歌", "点歌", "点播", "唱一首", "唱个",
    )

    /** 只在句尾剥离的语气/类别词 */
    private val suffixNoise = listOf(
        "这首歌", "这首", "歌曲", "音乐", "一首", "谢谢", "一下", "吧", "呢", "哈", "哦", "呀",
    )

    fun clean(text: String?): String {
        var t = text?.trim().orEmpty()
        if (t.isEmpty()) return ""
        // 先把 MV / 视频 这类修饰词摘掉，否则搜索词会带上它们
        t = t.replace(Regex("(?i)mv"), " ")
            .replace("视频", " ")
            .replace("画面", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        var trimmed = true
        while (trimmed) {
            trimmed = false
            for (w in prefixNoise) {
                if (t.startsWith(w) && t.length > w.length) {
                    t = t.removePrefix(w).trim()
                    trimmed = true
                }
            }
        }
        trimmed = true
        while (trimmed) {
            trimmed = false
            for (w in suffixNoise) {
                if (t.endsWith(w) && t.length > w.length) {
                    t = t.removeSuffix(w).trim()
                    trimmed = true
                }
            }
        }
        // 「周杰伦的稻香」→「周杰伦 稻香」；前段太短的（夜的第七章、我的天空）保持原样
        t = Regex("([\\u4e00-\\u9fa5A-Za-z0-9]{2,})的").replace(t) { it.groupValues[1] + " " }
        return t.replace(Regex("\\s+"), " ").trim()
    }

    fun looksLikeMv(text: String?): Boolean {
        val t = text.orEmpty().lowercase()
        return t.contains("mv") || t.contains("视频") || t.contains("画面")
    }

    fun handle(ctx: Context, action: String?, kw: String?, kind: String?, cmd: String?) {
        Log.i(TAG, "handle action=$action kw=$kw kind=$kind cmd=$cmd")
        if (action == ACTION_CMD) {
            // 小智的请求走 MusicBridge 的后台 HTTP 线程，而 ExoPlayer 只允许在创建它的主线程上调用，
            // 在别的线程调 play()/pause() 会抛 IllegalStateException("Player is accessed on the wrong
            // thread")，被外层 runCatching 吞掉后表现就是「说下一首/暂停没反应」。统一投递到主线程。
            val c = cmd?.lowercase()
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                when (c) {
                    "play", "resume" -> PlayerEngine.getPlayer().play()
                    "pause" -> PlayerEngine.pause()
                    "toggle" -> PlayerEngine.toggle()
                    "next" -> PlayerEngine.next()
                    "prev", "previous" -> PlayerEngine.prev()
                    "stop" -> {
                        PlayerEngine.pause()
                        PlayerEngine.seekTo(0)
                    }
                    else -> toast(ctx, "未知指令：$cmd")
                }
            }
            return
        }
        if (action != ACTION_PLAY) return

        val wantMv = kind.equals("mv", true) || kind.equals("video", true) || looksLikeMv(kw)
        val keyword = clean(kw)
        Log.i(TAG, "wantMv=$wantMv keyword=$keyword builtin=${Api.isBuiltin}")
        if (keyword.isEmpty() && !wantMv) {
            toast(ctx, "没听清要放什么")
            return
        }
        if (wantMv && Api.isBuiltin) {
            toast(ctx, "MV 需要自建音源：设置里填 NeteaseCloudMusicApi 地址")
            return
        }
        scope.launch {
            try {
                if (wantMv) {
                    val mvs = Api.searchMvs(keyword, 10)
                    Log.i(TAG, "mv hits=${mvs.size}")
                    val first = mvs.firstOrNull()
                    if (first == null) {
                        toast(ctx, "没找到 MV：$keyword")
                        return@launch
                    }
                    withContext(Dispatchers.Main) {
                        PlayerEngine.playVideo(first)
                        VoiceUi.requestPlayer()
                        toast(ctx, "播放 MV：${first.name}")
                    }
                } else {
                    // 「周杰伦 晴天」这种带歌手的说法，音源按整串搜基本搜不到，补搜一次纯歌名再合并
                    val tokens = keyword.split(' ').filter { it.isNotBlank() }
                    val titleOnly = tokens.lastOrNull() ?: keyword
                    val songs = LinkedHashMap<Long, Song>()
                    runCatching { Api.searchSongs(keyword, 30) }.getOrDefault(emptyList())
                        .forEach { songs[it.id] = it }
                    if (titleOnly != keyword) {
                        runCatching { Api.searchSongs(titleOnly, 30) }.getOrDefault(emptyList())
                            .forEach { songs.putIfAbsent(it.id, it) }
                    }
                    val all = songs.values.toList()
                    Log.i(TAG, "song hits=${all.size}")
                    if (all.isEmpty()) {
                        toast(ctx, "没找到：$keyword")
                        return@launch
                    }
                    // 搜索结果常混进钢琴版/伴奏/翻唱：先锁定「歌名最像的那一组」，组内再看歌手
                    val titleScores = all.associateWith { titleScore(it, keyword) }
                    val best = titleScores.values.maxOrNull() ?: 0
                    val shortlist = all
                        .filter { (titleScores[it] ?: 0) >= best - 1 }
                        .map { it to score(it, keyword) }
                        .sortedByDescending { it.second }
                        .map { it.first }
                    Log.i(TAG, "shortlist=" + shortlist.take(4).joinToString(" / ") { "${it.name}-${it.artist}" })
                    var picked: Song? = null
                    var pickedUrl: String? = null
                    // 先只在「歌名很像」的里面试，全都被限流才放宽到同名前缀的其他版本
                    val tiers = listOf(
                        shortlist.filter { titleScore(it, keyword) >= best - 1 },
                        shortlist,
                    )
                    loop@ for (tier in tiers) {
                        for (s in tier.take(4)) {
                            // 已经进入限流冷却，再换歌试下去只是白等
                            if (com.efree.algertv.data.BuiltinSource.cooldownLeftMs() > 0) break@loop
                            val url = resolveUrl(s)
                            Log.i(TAG, "url ${s.id} ${s.name} -> ${if (url.isNullOrBlank()) "null" else "ok"}")
                            if (!url.isNullOrBlank()) {
                                picked = s
                                pickedUrl = url
                                break@loop
                            }
                        }
                    }
                    val target = picked
                    if (target == null) {
                        val left = com.efree.algertv.data.BuiltinSource.cooldownLeftMs()
                        toast(
                            ctx,
                            if (left > 0) "音源限流，请 ${left / 1000 + 1} 秒后再点"
                            else "没有可播放的音源：$keyword",
                        )
                        return@launch
                    }
                    Log.i(TAG, "play ${target.name} - ${target.artist}")
                    withContext(Dispatchers.Main) {
                        PlayerEngine.playSong(target, all, all.indexOf(target).coerceAtLeast(0), pickedUrl)
                        VoiceUi.requestPlayer()
                        toast(ctx, "点播：${target.name} - ${target.artist}")
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "play failed: ${t.message}", t)
                toast(ctx, "点播失败：${t.message}")
            }
        }
    }

    /** 音源偶尔抽风返回空，稍等重试两次再放弃；被限流时立刻收手，越试恢复越慢 */
    private suspend fun resolveUrl(song: Song): String? {
        repeat(3) { i ->
            val url = runCatching { Api.songUrlFor(song) }.getOrNull()
            if (!url.isNullOrBlank()) return url
            if (com.efree.algertv.data.BuiltinSource.cooldownLeftMs() > 0) {
                Log.w(TAG, "音源限流中，停止重试：${song.name}")
                return null
            }
            Log.w(TAG, "url miss ${song.id} try=${i + 1}")
            kotlinx.coroutines.delay(1200L + i * 800L)
        }
        return null
    }

    /** 只看歌名有多像：与整串或某个词完全一致 9 分、开头一致 7 分、包含 5 分、都不沾 0 分 */
    private fun titleScore(song: Song, keyword: String): Int {
        val t = song.name.trim()
        val tokens = keyword.split(' ').filter { it.isNotBlank() }
        var best = 0
        (tokens + keyword).forEach { k ->
            val s = when {
                t.equals(k, true) -> 9
                t.startsWith(k, true) -> 7
                t.contains(k, true) -> 5
                k.contains(t, true) && t.length >= 2 -> 2
                else -> 0
            }
            if (s > best) best = s
        }
        return best
    }

    /** 越像「原唱原版」分越高 */
    private fun score(song: Song, keyword: String): Int {
        val title = song.name
        val artist = song.artist.orEmpty()
        val tokens = keyword.split(' ').filter { it.isNotBlank() }
        var s = 0
        var tokenHits = 0
        tokens.forEach { t ->
            val inTitle = title.contains(t, true)
            val inArtist = artist.contains(t, true)
            if (inTitle || inArtist) tokenHits++
            if (inTitle) s += 3
            if (inArtist) s += 2
        }
        s += tokenHits * 5
        if (title.equals(keyword, true)) s += 8
        if (title.startsWith(keyword, true)) s += 4
        val variants = listOf(
            "钢琴", "伴奏", "纯音乐", "翻唱", "cover", "instrumental",
            "dj", "remix", "铃声", "片段", "教学",
        )
        variants.forEach { v ->
            if (title.contains(v, true) && !keyword.contains(v, true)) s -= 12
        }
        return s
    }

    private fun toast(ctx: Context, msg: String) {
        with(android.os.Handler(android.os.Looper.getMainLooper())) {
            post { Toast.makeText(ctx.applicationContext, msg, Toast.LENGTH_SHORT).show() }
        }
    }
}

