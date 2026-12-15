package com.efree.algertv.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var exo: ExoPlayer? = null
    private var tickerJob: Job? = null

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

    fun init(context: Context) {
        appContext = context.applicationContext
        _playMode.value = PlayMode.of(runCatching { Settings.playModeName }.getOrNull())
    }

    private fun player(): ExoPlayer {
        exo?.let { return it }
        val p = ExoPlayer.Builder(appContext).build().apply {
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
                    if (playbackState == Player.STATE_ENDED) {
                        next(auto = true)
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    _state.value = _state.value.copy(
                        playing = false,
                        error = "播放失败：${error.errorCodeName}",
                    )
                }

                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    _audioSessionId.value = audioSessionId
                }
            })
        }
        exo = p
        startTicker()
        return p
    }

    fun getPlayer(): ExoPlayer = player()

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                val p = exo
                if (p != null) {
                    val s = _state.value
                    val pos = p.currentPosition.coerceAtLeast(0)
                    val dur = p.duration.let { if (it > 0) it else s.song?.durationMs ?: 0L }
                    if (pos != s.positionMs || dur != s.durationMs) {
                        _state.value = s.copy(positionMs = pos, durationMs = dur)
                    }
                    // 部分老固件不会回调 onAudioSessionIdChanged，这里主动兜底拉取
                    runCatching {
                        val sid = p.audioSessionId
                        if (sid != 0 && sid != _audioSessionId.value) _audioSessionId.value = sid
                    }
                }
                delay(400)
            }
        }
    }

    fun playSong(song: Song, list: List<Song> = listOf(song), startIndex: Int = -1) =
        playSong(song, list, startIndex, null)

    /** [readyUrl] 已拿到的直链：外部点播时先解析过一次，避免立刻二次请求被音源限流 */
    fun playSong(song: Song, list: List<Song>, startIndex: Int, readyUrl: String?) {
        queue = list
        index = if (startIndex >= 0) startIndex else list.indexOfFirst { it.id == song.id }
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
            val lrcJob = launch {
                runCatching {
                    val (lrc, tlrc) = withContext(Dispatchers.IO) { Api.lyric(song.id) }
                    val merged = Lrc.merge(Lrc.parse(lrc), Lrc.parse(tlrc))
                    _state.value = _state.value.copy(lyrics = merged)
                }
            }
            val url = readyUrl ?: runCatching { withContext(Dispatchers.IO) { Api.songUrl(song.id) } }.getOrNull()
            if (url.isNullOrBlank()) {
                _state.value = _state.value.copy(
                    loading = false,
                    playing = false,
                    error = "拿不到播放地址：该曲目可能无版权、需要登录或音源未解析",
                )
                return@launch
            }
            val p = player()
            p.setMediaItem(MediaItem.fromUri(url))
            p.prepare()
            p.playWhenReady = true
            _state.value = _state.value.copy(loading = false, playing = true, error = null)
            lrcJob.join()
        }
    }

    fun playVideo(mv: MvItem) {
        _state.value = _state.value.copy(song = null, mv = mv, loading = true, error = null, lyrics = emptyList())
        scope.launch {
            val url = runCatching { withContext(Dispatchers.IO) { Api.mvUrl(mv.id) } }.getOrNull()
            if (url.isNullOrBlank()) {
                _state.value = _state.value.copy(loading = false, error = "拿不到 MV 地址")
                return@launch
            }
            val p = player()
            p.setMediaItem(MediaItem.fromUri(url))
            p.prepare()
            p.playWhenReady = true
            _state.value = _state.value.copy(videoUrl = url, loading = false, playing = true)
        }
    }

    /** 播放本地文件（U 盘、SMB 挂载、已下载目录） */
    fun playLocal(path: String, title: String, artist: String) {
        queue = emptyList()
        index = -1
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
                _state.value = _state.value.copy(lyrics = sidecar)
            }
        }
        val p = player()
        p.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)))
        p.prepare()
        p.playWhenReady = true
    }

    fun toggle() {        val p = player()
        if (p.isPlaying) p.pause() else p.play()
    }

    fun pause() {
        exo?.pause()
    }

    fun seekTo(ms: Long) {
        player().seekTo(ms.coerceAtLeast(0))
    }

    fun seekBy(deltaMs: Long) {
        val p = player()
        seekTo((p.currentPosition + deltaMs).coerceAtLeast(0))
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

    fun next(auto: Boolean = false) {
        if (queue.isEmpty()) return
        if (_playMode.value == PlayMode.SHUFFLE) {
            val idx = randomIndex(queue.size, index)
            playSong(queue[idx], queue, idx)
            return
        }
        val nextIndex = index + 1
        if (nextIndex >= queue.size) {
            if (auto && _playMode.value == PlayMode.ORDER) {
                // 顺序播放：放到最后一首就停
                _state.value = _state.value.copy(playing = false)
            } else {
                playSong(queue[0], queue, 0)
            }
            return
        }
        playSong(queue[nextIndex], queue, nextIndex)
    }

    fun prev() {
        if (queue.isEmpty()) return
        if (_playMode.value == PlayMode.SHUFFLE) {
            val idx = randomIndex(queue.size, index)
            playSong(queue[idx], queue, idx)
            return
        }
        val prevIndex = if (index - 1 < 0) queue.lastIndex else index - 1
        playSong(queue[prevIndex], queue, prevIndex)
    }

    fun release() {
        tickerJob?.cancel()
        exo?.release()
        exo = null
    }
}
