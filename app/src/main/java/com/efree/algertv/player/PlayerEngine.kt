package com.efree.algertv.player

import android.content.Context
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import com.efree.algertv.data.Api
import com.efree.algertv.data.LyricLine
import com.efree.algertv.data.MvItem
import com.efree.algertv.data.Settings
import com.efree.algertv.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class PlayState(
    val song: Song? = null,
    val mv: MvItem? = null,
    val videoUrl: String? = null,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val lyrics: List<LyricLine> = emptyList(),
)

/** 播放模式：顺序（放完就停）/ 列表循环 / 随机 */
enum class PlayMode(val label: String, val glyph: String) {
    ORDER("顺序", "→"),
    LOOP("循环", "↻"),
    SHUFFLE("随机", "⇄"),
    ;

    companion object {
        fun of(name: String?): PlayMode = entries.firstOrNull { it.name == name } ?: LOOP
    }
}

object PlayerEngine {
    /**
     * 取流的整体时间预算。内置节点自己还有重试，超时太久会让切歌一直停在「解析中…」：
     * 长测里网易云抽风时单首曾空转约 40 秒才跳过，现在收到 12s（正常取流 1~2s 就回来了）。
     */
    private const val URL_TIMEOUT_MS = 15_000L

    /** 公开电台多数按 UA 做拦截，默认 UA 会被 403 */
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 9; SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Safari/537.36"

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var exo: ExoPlayer? = null
    private var tickerJob: Job? = null

    /**
     * 系统媒体会话：屏保、系统媒体面板、蓝牙遥控的媒体键都靠它拿到「正在播什么」。
     * 以前完全没建，`dumpsys media_session` 里是 state=0、metadata 全空。
     */
    private var mediaSession: MediaSession? = null

    /** 点播序号：取流是异步的，用它识别「这次请求是否已被更晚的点击取代」 */
    private var playSeq = 0

    /** 自动连播时连续跳过的次数（音源限流时防止无限跳） */
    private var autoChain = 0

    /** 当前这首是不是自动连播推过来的：决定播放出错时该跳过还是停下来报错 */
    private var currentIsAuto = false

    /** 起播失败连续跳过的次数，成功准备好（STATE_READY）就归零，防止一路跳空 */
    private var errorChain = 0

    /** STATE_ENDED 可能被连着回调多次，用它把「放完自动下一首」限流一次 */
    private var ending = false

    private val _state = MutableStateFlow(PlayState())
    val state: StateFlow<PlayState> = _state

    /** ExoPlayer 的 audio session，频谱用 */
    private val _audioSessionId = MutableStateFlow(0)
    val audioSessionId: StateFlow<Int> = _audioSessionId

    /** 当前播放模式，随设置持久化 */
    private val _playMode = MutableStateFlow(PlayMode.LOOP)
    val playMode: StateFlow<PlayMode> = _playMode

    fun setPlayMode(mode: PlayMode) {
        _playMode.value = mode
        runCatching { Settings.playModeName = mode.name }
    }

    var queue: List<Song> = emptyList()
        private set
    var index: Int = -1
        private set

    /** 开放曲目（Audius / 档案馆 / 电台）的直链队列，和 [queue] 互斥 */
    private var openQueue: List<com.efree.algertv.data.OpenTrack> = emptyList()
    private var openIndex = -1

    fun init(context: Context) {
        appContext = context.applicationContext
        _playMode.value = PlayMode.of(runCatching { Settings.playModeName }.getOrNull())
    }

    private fun player(): ExoPlayer {
        exo?.let { return it }
        // 很多公开电台会拒绝 ExoPlayer 默认 UA（直接 403），统一换成浏览器 UA；
        // ccMixter 的 mp3 直链另开防盗链，必须带 Referer，只对它补头。
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(BROWSER_UA)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(30_000)
        val baseFactory = DefaultDataSource.Factory(appContext, httpFactory)
        val dsFactory = ResolvingDataSource.Factory(baseFactory) { spec ->
            val host = spec.uri.host.orEmpty()
            if (host.endsWith("ccmixter.org")) {
                spec.withRequestHeaders(mapOf("Referer" to "https://ccmixter.org/"))
            } else {
                spec
            }
        }
        val p = ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
            .build()
            .apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true,
            )
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _state.value = _state.value.copy(playing = isPlaying)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        // 真的准备好了才算这一轮过关
                        errorChain = 0
                        ending = false
                    }
                    if (playbackState == Player.STATE_ENDED && !ending) {
                        ending = true
                        next(auto = true)
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    // 直链可能已经过期：两边的缓存的都要清，后面的重试/换源才会重新问一次接口
                    _state.value.song?.id?.let {
                        com.efree.algertv.data.BuiltinSource.invalidateUrl(it)
                        com.efree.algertv.data.DirectSources.invalidate(it)
                    }
                    // 自动连播里某首起播就失败（直链过期 / 403 / CDN 掐流）：
                    // 和「取流失败」保持同一套行为——跳过，而不是让整个队列停在这一首。
                    if (currentIsAuto && errorChain < 3 && hasMore()) {
                        errorChain++
                        Log.w("AlgerTV", "起播失败自动跳过（第 $errorChain 次）：${error.errorCodeName}")
                        next(auto = true)
                        return
                    }
                    _state.update {
                        it.copy(
                            loading = false,
                            playing = false,
                            error = "播放失败：${error.errorCodeName}",
                        )
                    }
                }

                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    _audioSessionId.value = audioSessionId
                }
            })
        }
        exo = p
        // 会话跟着播放器一起建：没有它，屏保/媒体面板到手的是空 metadata，媒体键也没处落
        if (mediaSession == null) {
            mediaSession = runCatching {
                val builder = MediaSession.Builder(appContext, p)
                sessionPendingIntent()?.let { builder.setSessionActivity(it) }
                builder.build()
            }.onFailure { Log.w("AlgerTV", "MediaSession 创建失败: ${it.message}") }.getOrNull()
        }
        startTicker()
        return p
    }

    /** 从媒体面板/屏保点回来时落到主界面 */
    private fun sessionPendingIntent(): android.app.PendingIntent? = runCatching {
        val intent = android.content.Intent(appContext, com.efree.algertv.MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        android.app.PendingIntent.getActivity(
            appContext,
            0,
            intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
    }.getOrNull()

    /**
     * 带元数据的播放项。只给 URI 的话，系统媒体会话里只有一串链接，
     * 屏保和媒体面板显示不出歌名歌手封面。
     */
    private fun mediaItemOf(
        uri: android.net.Uri,
        title: String,
        artist: String,
        artwork: String?,
    ): MediaItem = MediaItem.Builder()
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .apply { if (!artwork.isNullOrBlank()) setArtworkUri(android.net.Uri.parse(artwork)) }
                .build(),
        )
        .build()

    fun getPlayer(): ExoPlayer = player()

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                val p = exo
                if (p != null) {
                    val pos = p.currentPosition.coerceAtLeast(0)
                    val dur = p.duration.let { if (it > 0) it else _state.value.song?.durationMs ?: 0L }
                    // 必须用 update 原子合并：先前是「读旧快照 → copy → 整体回写」，
                    // 一旦和 playSong 里刚设的 loading=false 撞上，就会把 loading 又刷回 true，
                    // 页面从此卡在「解析中…」（放完一首自动下一首时最常见）。
                    _state.update { s ->
                        when {
                            s.loading -> s
                            pos != s.positionMs || dur != s.durationMs ->
                                s.copy(positionMs = pos, durationMs = dur)
                            else -> s
                        }
                    }
                    // 部分老固件不会回调 onAudioSessionIdChanged，这里主动兜底拉取
                    runCatching {
                        val sid = p.audioSessionId
                        if (sid != 0 && sid != _audioSessionId.value) _audioSessionId.value = sid
                    }
                }
                // 播着的时候要跟手，暂停/停住时没必要 400ms 醒一次
                delay(if (_state.value.playing || _state.value.loading) 400 else 1200)
            }
        }
    }

    /** [readyUrl] 已拿到的直链：外部点播时先解析过一次，避免立刻二次请求被音源限流 */
    fun playSong(
        song: Song,
        list: List<Song> = listOf(song),
        startIndex: Int = -1,
        readyUrl: String? = null,
        autoAdvance: Boolean = false,
    ) {
        queue = list
        openQueue = emptyList()
        openIndex = -1
        index = if (startIndex >= 0) startIndex else list.indexOfFirst { it.id == song.id }
        currentIsAuto = autoAdvance
        ending = false
        val seq = ++playSeq
        _state.value = _state.value.copy(
            song = song,
            mv = null,
            videoUrl = null,
            loading = true,
            error = null,
            lyrics = emptyList(),
            positionMs = 0,
            durationMs = song.durationMs,
        )
        scope.launch {
            runCatching {
                val lrcJob = launch {
                    runCatching {
                        val (lrc, tlrc) = withContext(Dispatchers.IO) { Api.lyric(song.id) }
                        val merged = Lrc.merge(Lrc.parse(lrc), Lrc.parse(tlrc))
                        if (seq == playSeq) _state.update { it.copy(lyrics = merged) }
                    }
                }
                // 取流单独设 12s 上限：音源限流时内置节点的 callTimeout 有 45s，
                // 不掐断的话切歌会长时间停在「解析中…」（超时按取流失败处理）
                val url = readyUrl ?: runCatching {
                    withTimeoutOrNull(URL_TIMEOUT_MS) {
                        withContext(Dispatchers.IO) { Api.songUrlFor(song) }
                    }
                }.getOrNull()
                // 期间又被点了别的歌，这次的结果直接丢掉，别覆盖新状态
                if (seq != playSeq) {
                    lrcJob.cancel()
                    return@runCatching
                }
                if (url.isNullOrBlank()) {
                    lrcJob.cancel()
                    // 自动连播中某一首取不到流（常见于音源 429 限流）：直接跳过，别让整个队列停在这
                    if (autoAdvance && autoChain < 3 && queue.size > 1) {
                        autoChain++
                        Log.w("AlgerTV", "取流失败，跳过：${song.name}（第 $autoChain 次）")
                        next(auto = true)
                        return@runCatching
                    }
                    _state.update {
                        val left = com.efree.algertv.data.BuiltinSource.cooldownLeftMs()
                        it.copy(
                            loading = false,
                            playing = false,
                            error = if (left > 0) "音源限流，请 ${left / 1000 + 1} 秒后再试"
                            else "拿不到播放地址：该曲目可能无版权、需要登录或音源未解析",
                        )
                    }
                    return@runCatching
                }
                autoChain = 0
                val p = player()
                p.setMediaItem(mediaItemOf(android.net.Uri.parse(url), song.name, song.artist, song.cover))
                p.prepare()
                p.playWhenReady = true
                _state.update { it.copy(loading = false, playing = true, error = null) }
                lrcJob.join()
            }.onFailure { e ->
                // 任何异常都要把 loading 收掉，否则界面会永远停在「解析中…」
                Log.w("AlgerTV", "playSong 失败: ${song.name}", e)
                if (seq == playSeq) _state.update {
                    it.copy(
                        loading = false,
                        playing = false,
                        error = "播放失败：${e.message ?: e.javaClass.simpleName}",
                    )
                }
            }
        }
    }

    fun playVideo(mv: MvItem) {
        openQueue = emptyList()
        openIndex = -1
        currentIsAuto = false
        ending = false
        val seq = ++playSeq
        _state.update { it.copy(song = null, mv = mv, videoUrl = null, loading = true, error = null, lyrics = emptyList()) }
        scope.launch {
            runCatching {
                val url = withTimeoutOrNull(URL_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) { Api.mvUrl(mv.id) }
                }
                if (seq != playSeq) return@runCatching
                if (url.isNullOrBlank()) {
                    _state.update { it.copy(loading = false, error = "拿不到 MV 地址") }
                    return@runCatching
                }
                val p = player()
                p.setMediaItem(mediaItemOf(android.net.Uri.parse(url), mv.name, mv.artist, mv.cover))
                p.prepare()
                p.playWhenReady = true
                _state.update { it.copy(videoUrl = url, loading = false, playing = true) }
            }.onFailure { e ->
                Log.w("AlgerTV", "playVideo 失败: ${mv.name}", e)
                if (seq == playSeq) _state.update {
                    it.copy(loading = false, playing = false, error = "MV 播放失败：${e.message ?: e.javaClass.simpleName}")
                }
            }
        }
    }

    /** 播放本地文件（U 盘、SMB 挂载、已下载目录） */
    fun playLocal(path: String, title: String, artist: String) {
        queue = emptyList()
        openQueue = emptyList()
        openIndex = -1
        index = -1
        currentIsAuto = false
        ending = false
        ++playSeq
        val file = java.io.File(path)
        if (!file.exists()) {
            _state.value = _state.value.copy(error = "文件不存在：$path")
            return
        }
        _state.value = PlayState(
            song = Song(id = -1L, name = title, artist = artist, album = "本地", cover = null, durationMs = 0),
            playing = true,
            loading = false,
        )
        // 同一目录下的同名 .lrc 作为本地歌词
        scope.launch {
            val sidecar = runCatching {
                val base = file.path.substringBeforeLast('.', file.path)
                val lrc = java.io.File("$base.lrc")
                if (lrc.exists()) withContext(Dispatchers.IO) { Lrc.parse(lrc.readText()) } else emptyList()
            }.getOrDefault(emptyList())
            if (sidecar.isNotEmpty()) {
                // 只在本曲还是这首本地文件时贴歌词（中途可能已经切到别的歌）
                _state.update { if (it.song?.id == -1L) it.copy(lyrics = sidecar) else it }
            }
        }
        val p = player()
        p.setMediaItem(mediaItemOf(android.net.Uri.fromFile(file), title, artist, null))
        p.prepare()
        p.playWhenReady = true
    }

    /**
     * 播放国外开放曲目（Audius / 档案馆 / 电台）：直链是现成的，不必再解析，
     * 同时记下整页列表，上下曲能在这页里接着走。
     */
    fun playExternal(list: List<com.efree.algertv.data.OpenTrack>, startIndex: Int) {
        val t = list.getOrNull(startIndex) ?: return
        openQueue = list
        openIndex = startIndex
        queue = emptyList()
        index = -1
        currentIsAuto = false
        ending = false
        val seq = ++playSeq
        _state.value = PlayState(
            song = Song(
                id = -1L,
                name = t.title,
                artist = t.subtitle,
                album = t.provider.label,
                cover = t.cover,
                durationMs = t.durationMs,
            ),
            playing = false,
            loading = true,
        )
        scope.launch {
            runCatching {
                val url = t.stream
                if (seq != playSeq) return@runCatching
                if (url.isNullOrBlank()) {
                    _state.update { it.copy(loading = false, error = "拿不到播放地址") }
                    return@runCatching
                }
                val p = player()
                p.setMediaItem(mediaItemOf(android.net.Uri.parse(url), t.title, t.subtitle, t.cover))
                p.prepare()
                p.playWhenReady = true
                _state.update { it.copy(loading = false, playing = true, error = null) }
            }.onFailure { e ->
                Log.w("AlgerTV", "playExternal 失败: ${t.title}", e)
                if (seq == playSeq) {
                    _state.update { it.copy(loading = false, playing = false, error = "播放失败：${e.message}") }
                }
            }
        }
    }

    /**
     * ExoPlayer 只允许在创建它的线程上调用。播放器是在主线程建的，
     * 而暂停/跳转可能来自 HTTP 桥、语音指令这些后台线程，统一挪回主线程再动。
     */
    private fun onMain(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) block()
        else scope.launch { block() }
    }

    fun toggle() = onMain {
        val p = player()
        if (p.isPlaying) p.pause() else p.play()
    }

    fun pause() = onMain { exo?.pause() }

    fun seekTo(ms: Long) = onMain { player().seekTo(ms.coerceAtLeast(0)) }

    fun seekBy(deltaMs: Long) = onMain {
        val p = player()
        p.seekTo((p.currentPosition + deltaMs).coerceAtLeast(0))
    }

    /** 随机挑一个和当前不同的下标 */
    private fun randomIndex(size: Int, avoid: Int): Int {
        if (size <= 1) return 0
        var i = avoid
        var guard = 0
        while (i == avoid && guard++ < 32) {
            i = (Math.random() * size).toInt().coerceIn(0, size - 1)
        }
        return i
    }

    /**
     * 同一首从头重播。媒体源已经在播放器里，直接 seek 回 0 即可，
     * 不必重新解析直链——单曲循环时二次取流很容易被音源限流，页面就会一直「解析中…」。
     */
    private fun replayCurrent() {
        val p = exo
        if (p == null || p.mediaItemCount == 0) {
            queue.getOrNull(index)?.let { playSong(it, queue, index) }
            return
        }
        p.seekTo(0)
        p.playWhenReady = true
        _state.update { it.copy(loading = false, playing = true, error = null, positionMs = 0) }
    }

    /** 队列里还有别的曲目可跳（只有一首时出错就老实报错，别原地打转） */
    private fun hasMore(): Boolean = openQueue.size > 1 || queue.size > 1

    fun next(auto: Boolean = false) {
        if (!auto) autoChain = 0
        // 开放曲目页的列表优先：在这页里点开就跟着这页走
        if (openQueue.isNotEmpty()) {
            val i = if (openIndex + 1 >= openQueue.size) 0 else openIndex + 1
            playExternal(openQueue, i)
            return
        }
        if (queue.isEmpty()) {
            // 本地文件 / MV 没有队列，放完就停在原位，别卡在加载态
            _state.update { it.copy(loading = false, playing = false) }
            return
        }
        if (_playMode.value == PlayMode.SHUFFLE) {
            val idx = randomIndex(queue.size, index)
            if (idx == index) replayCurrent() else playSong(queue[idx], queue, idx, autoAdvance = auto)
            return
        }
        val nextIndex = index + 1
        if (nextIndex >= queue.size) {
            if (auto && _playMode.value == PlayMode.ORDER) {
                // 顺序播放：放到最后一首就停
                _state.update { it.copy(playing = false) }
            } else if (queue.size == 1 || index <= 0) {
                // 只有一首（例如语音点播），或回绕回的正是当前这首 → 原地重播
                replayCurrent()
            } else {
                playSong(queue[0], queue, 0, autoAdvance = auto)
            }
            return
        }
        playSong(queue[nextIndex], queue, nextIndex, autoAdvance = auto)
    }

    fun prev() {
        if (openQueue.isNotEmpty()) {
            val i = if (openIndex - 1 < 0) openQueue.lastIndex else openIndex - 1
            playExternal(openQueue, i)
            return
        }
        if (queue.isEmpty()) return
        autoChain = 0
        if (_playMode.value == PlayMode.SHUFFLE) {
            val idx = randomIndex(queue.size, index)
            if (idx == index) replayCurrent() else playSong(queue[idx], queue, idx)
            return
        }
        val prevIndex = if (index - 1 < 0) queue.lastIndex else index - 1
        if (prevIndex == index) replayCurrent() else playSong(queue[prevIndex], queue, prevIndex)
    }

    fun release() {
        tickerJob?.cancel()
        // 先断会话再放播放器：反过来的话会话会短暂挂在一个已释放的 player 上
        runCatching { mediaSession?.release() }
        mediaSession = null
        exo?.release()
        exo = null
        // 会话已经释放，别让频谱继续挂在一个死掉的 session 上
        _audioSessionId.value = 0
    }
}

