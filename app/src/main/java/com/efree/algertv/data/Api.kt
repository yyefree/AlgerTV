package com.efree.algertv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 音源门面：默认走内置音源（免配置），也可以在设置里切到自建 NeteaseCloudMusicApi。
 */
object Api {
    class ApiException(message: String) : Exception(message)

    val isBuiltin: Boolean get() = Settings.useBuiltin
    val supportsPlaylistSearch: Boolean get() = !isBuiltin
    val supportsMv: Boolean get() = !isBuiltin
    val supportsRecommend: Boolean get() = !isBuiltin

    val sourceLabel: String
        get() = if (isBuiltin) "内置音源 · 直连 + 网易云" else "自建服务 · ${Settings.apiBase}"

    // ---------------- 首页 ----------------

    suspend fun personalized(limit: Int = 12): List<PlaylistItem> =
        if (isBuiltin) emptyList() else CustomApi.personalized(limit)

    suspend fun toplist(): List<PlaylistItem> =
        if (isBuiltin) BuiltinSource.toplists else CustomApi.toplist()

    suspend fun topPlaylists(limit: Int = 24): List<PlaylistItem> =
        if (isBuiltin) emptyList() else CustomApi.topPlaylists(limit)

    // ---------------- 歌单 ----------------

    /** 元信息 + 全部曲目。内置音源一次请求拿全，自建服务分两次。 */
    suspend fun playlistFull(id: Long): Pair<PlaylistItem, List<Song>> =
        if (isBuiltin) {
            BuiltinSource.playlist(id)
        } else {
            val meta = runCatching { CustomApi.playlistMeta(id) }.getOrDefault(PlaylistItem(id, "歌单", null))
            val songs = CustomApi.playlistSongs(id)
            meta to songs
        }

    // ---------------- 搜索 ----------------

    suspend fun searchSongs(keywords: String, limit: Int = 40): List<Song> =
        if (isBuiltin) {
            // 直连源优先：不走第三方聚合中转，限流/挂站都与它无关；一个都没命中再回网易云聚合
            val direct = runCatching { DirectSources.search(keywords, limit) }.getOrDefault(emptyList())
            if (direct.isNotEmpty()) direct else BuiltinSource.searchSongs(keywords, limit)
        } else {
            CustomApi.searchSongs(keywords, limit)
        }

    suspend fun searchPlaylists(keywords: String, limit: Int = 24): List<PlaylistItem> =
        if (isBuiltin) emptyList() else CustomApi.searchPlaylists(keywords, limit)

    suspend fun searchMvs(keywords: String, limit: Int = 24): List<MvItem> =
        if (isBuiltin) emptyList() else CustomApi.searchMvs(keywords, limit)

    suspend fun hotSearch(): List<String> =
        if (isBuiltin) BuiltinSource.hotWords else CustomApi.hotSearch()

    // ---------------- 播放与歌词 ----------------

    suspend fun songUrl(id: Long, level: String = "exhigh"): String? {
        if (isBuiltin && DirectSources.isDirect(id)) {
            runCatching { DirectSources.resolveById(id) }.getOrNull()?.let {
                if (it.isNotBlank()) return it
            }
        }
        val primary = if (isBuiltin) {
            runCatching { BuiltinSource.songUrl(id) }.getOrNull()
        } else {
            runCatching { CustomApi.songUrl(id, level) }.getOrNull()
        }
        if (!primary.isNullOrBlank()) return primary
        // 内置音源拿不到时，如果配了自建服务就再试一次
        if (isBuiltin && Settings.apiBase.isNotBlank()) {
            return runCatching { CustomApi.songUrl(id, level) }.getOrNull()
        }
        return null
    }

    /** 知道歌名和歌手时优先用这个：本库没版权会自动去直连源 / 酷狗换源 */
    suspend fun songUrlFor(song: Song): String? {
        if (!isBuiltin) return songUrl(song.id)
        if (DirectSources.isDirect(song.id)) {
            runCatching { DirectSources.resolve(song) }.getOrNull()?.let {
                if (it.isNotBlank()) return it
            }
        }
        // 每一步都自己带预算：外层总预算只有十几秒，原来聚合接口能一路吃满 45s 的
        // callTimeout，等轮到直连兜底时早就被外层掐断了，兜底等于白写
        val primary = withTimeoutOrNull(7_000) {
            runCatching { BuiltinSource.resolveUrl(song) }.getOrNull()
        }
        if (!primary.isNullOrBlank()) return primary
        if (Settings.apiBase.isNotBlank()) {
            withTimeoutOrNull(2_000) { runCatching { CustomApi.songUrl(song.id) }.getOrNull() }
                ?.let { return it }
        }
        // 聚合接口拿不到（限流 / 挂站 / 没版权）时，拿「歌名 歌手」去直连源换一条直链。
        // 这是限流窗口里唯一还能出声的路。
        val keyword = listOf(song.name, song.artist.substringBefore(" / ")).filter { it.isNotBlank() }
            .joinToString(" ")
        return withTimeoutOrNull(5_500) {
            runCatching { DirectSources.resolveByKeyword(keyword) }.getOrNull()
        }
    }

    suspend fun lyric(id: Long): Pair<String, String> {
        if (isBuiltin && DirectSources.isDirect(id)) {
            val direct = runCatching { DirectSources.lyric(id) }.getOrDefault("" to "")
            if (direct.first.isNotBlank()) return direct
        }
        val primary = if (isBuiltin) {
            runCatching { BuiltinSource.lyric(id) }.getOrDefault("" to "")
        } else {
            runCatching { CustomApi.lyric(id) }.getOrDefault("" to "")
        }
        if (primary.first.isNotBlank()) return primary
        if (isBuiltin && Settings.apiBase.isNotBlank()) {
            return runCatching { CustomApi.lyric(id) }.getOrDefault("" to "")
        }
        return primary
    }

    suspend fun mvUrl(id: Long): String? =
        if (isBuiltin) null else runCatching { CustomApi.mvUrl(id) }.getOrNull()

    suspend fun ping(): Boolean =
        if (isBuiltin) runCatching { BuiltinSource.songUrl(347230) }.isSuccess else CustomApi.ping()

    fun formatCount(count: Long): String = when {
        // 显式指定 Locale：某些 ROM 把系统语言改成阿拉伯语/德语后，
        // String.format("%.1f") 会输出「1,5」甚至阿拉伯数字，播放量就变成看不懂的东西
        count >= 100_000_000 -> String.format(Locale.CHINA, "%.1f亿", count / 100_000_000.0)
        count >= 10_000 -> String.format(Locale.CHINA, "%.1f万", count / 10_000.0)
        else -> count.toString()
    }
}

/** 自建 NeteaseCloudMusicApi（AlgerMusicPlayer 用的同一套接口） */
private object CustomApi {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private suspend fun raw(path: String, params: Map<String, String> = emptyMap()): JsonObject =
        withContext(Dispatchers.IO) {
            val base = Settings.apiBase
            if (base.isBlank()) throw Api.ApiException("还没有配置 API 服务地址，请先进入「设置」填写")
            val query = params.entries.joinToString("&") {
                "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
            }
            val url = base.trimEnd('/') + path + if (query.isEmpty()) "" else "?$query"
            val request = Request.Builder().url(url).header("User-Agent", MUSIC_UA).build()
            // 走可取消的 enqueue：外层 withTimeoutOrNull 掐断时 socket 立刻释放，
            // 不再让已经没人要的请求把线程占满 readTimeout
            val reply = client.newCall(request).awaitReply()
            if (!reply.isSuccessful) throw Api.ApiException("接口返回 ${reply.code}")
            if (reply.body.isBlank()) throw Api.ApiException("接口返回为空")
            json.parseToJsonElement(reply.body) as? JsonObject
                ?: throw Api.ApiException("接口返回格式异常")
        }

    private fun JsonObject.str(key: String): String {
        val e = this[key] ?: return ""
        return if (e is JsonPrimitive) e.contentOrNull ?: "" else ""
    }

    private fun JsonObject.long(key: String): Long = str(key).toLongOrNull() ?: 0L

    private fun JsonElement?.objOrNull(): JsonObject? = this as? JsonObject

    private fun arrOrEmpty(e: JsonElement?): List<JsonElement> = (e as? JsonArray)?.toList() ?: emptyList()

    private fun JsonObject.songOf(): Song {
        val arList = arrOrEmpty(this["ar"]).mapNotNull { (it as? JsonObject)?.str("name") }
        val artists = arList.ifEmpty {
            arrOrEmpty(this["artists"]).mapNotNull { (it as? JsonObject)?.str("name") }
        }
        val album = (this["al"] as? JsonObject) ?: (this["album"] as? JsonObject)
        return Song(
            id = long("id"),
            name = str("name"),
            artist = artists.joinToString(" / ").ifBlank { "未知歌手" },
            album = album?.str("name").orEmpty(),
            cover = album?.str("picUrl")?.takeIf { it.isNotBlank() },
            durationMs = long("dt").let { if (it > 0) it else long("duration") },
        )
    }

    suspend fun ping(): Boolean = try {
        raw("/search", mapOf("keywords" to "test", "limit" to "1"))
        true
    } catch (e: Exception) {
        false
    }

    suspend fun personalized(limit: Int = 12): List<PlaylistItem> {
        val root = raw("/personalized", mapOf("limit" to limit.toString()))
        return arrOrEmpty(root["result"]).mapNotNull { el ->
            val o = el.objOrNull() ?: return@mapNotNull null
            PlaylistItem(
                id = o.long("id"),
                name = o.str("name"),
                cover = o.str("picUrl").takeIf { it.isNotBlank() },
                playCountText = o.long("playCount").let { if (it > 0) Api.formatCount(it) else "" },
            )
        }
    }

    suspend fun toplist(): List<PlaylistItem> {
        val root = raw("/toplist")
        return arrOrEmpty(root["list"]).mapNotNull { el ->
            val o = el.objOrNull() ?: return@mapNotNull null
            PlaylistItem(
                id = o.long("id"),
                name = o.str("name"),
                cover = o.str("coverImgUrl").takeIf { it.isNotBlank() },
                desc = o.str("updateFrequency"),
            )
        }
    }

    suspend fun topPlaylists(limit: Int = 24): List<PlaylistItem> {
        val root = raw("/top/playlist", mapOf("limit" to limit.toString(), "order" to "hot"))
        return arrOrEmpty(root["playlists"]).mapNotNull { el ->
            val o = el.objOrNull() ?: return@mapNotNull null
            PlaylistItem(
                id = o.long("id"),
                name = o.str("name"),
                cover = o.str("coverImgUrl").takeIf { it.isNotBlank() },
                desc = o.str("description"),
                playCountText = o.long("playCount").let { if (it > 0) Api.formatCount(it) else "" },
            )
        }
    }

    suspend fun playlistMeta(id: Long): PlaylistItem {
        val root = raw("/playlist/detail", mapOf("id" to id.toString()))
        val pl = root["playlist"].objOrNull() ?: return PlaylistItem(id, "歌单", null)
        return PlaylistItem(
            id = pl.long("id"),
            name = pl.str("name"),
            cover = pl.str("coverImgUrl").takeIf { it.isNotBlank() },
            desc = pl.str("description"),
            count = pl.long("trackCount").toInt(),
        )
    }

    suspend fun playlistSongs(id: Long, limit: Int = 300): List<Song> {
        val root = raw("/playlist/track/all", mapOf("id" to id.toString(), "limit" to limit.toString(), "offset" to "0"))
        return arrOrEmpty(root["songs"]).mapNotNull { (it as? JsonObject)?.songOf() }
    }

    suspend fun searchSongs(keywords: String, limit: Int = 40): List<Song> {
        val root = raw("/search", mapOf("keywords" to keywords, "type" to "1", "limit" to limit.toString()))
        val result = root["result"].objOrNull() ?: return emptyList()
        return arrOrEmpty(result["songs"]).mapNotNull { (it as? JsonObject)?.songOf() }
    }

    suspend fun searchPlaylists(keywords: String, limit: Int = 24): List<PlaylistItem> {
        val root = raw("/search", mapOf("keywords" to keywords, "type" to "1000", "limit" to limit.toString()))
        val result = root["result"].objOrNull() ?: return emptyList()
        return arrOrEmpty(result["playlists"]).mapNotNull { el ->
            val o = el.objOrNull() ?: return@mapNotNull null
            PlaylistItem(
                id = o.long("id"),
                name = o.str("name"),
                cover = o.str("coverImgUrl").takeIf { it.isNotBlank() },
                desc = o.str("creator"),
                playCountText = o.long("playCount").let { if (it > 0) Api.formatCount(it) else "" },
            )
        }
    }

    suspend fun searchMvs(keywords: String, limit: Int = 24): List<MvItem> {
        val root = raw("/search", mapOf("keywords" to keywords, "type" to "1004", "limit" to limit.toString()))
        val result = root["result"].objOrNull() ?: return emptyList()
        return arrOrEmpty(result["mvs"]).mapNotNull { el ->
            val o = el.objOrNull() ?: return@mapNotNull null
            MvItem(
                id = o.long("id"),
                name = o.str("name"),
                cover = o.str("cover").takeIf { it.isNotBlank() },
                artist = o.str("artistName"),
            )
        }
    }

    suspend fun songUrl(id: Long, level: String = "exhigh"): String? {
        val root = raw("/song/url/v1", mapOf("id" to id.toString(), "level" to level))
        val data = arrOrEmpty(root["data"]).firstOrNull() as? JsonObject ?: return null
        return data.str("url").takeIf { it.isNotBlank() }
    }

    suspend fun lyric(id: Long): Pair<String, String> {
        val root = raw("/lyric", mapOf("id" to id.toString()))
        val lrc = (root["lrc"] as? JsonObject)?.str("lyric").orEmpty()
        val tlyric = (root["tlyric"] as? JsonObject)?.str("lyric").orEmpty()
        return lrc to tlyric
    }

    suspend fun mvUrl(id: Long): String? {
        val root = raw("/mv/url", mapOf("id" to id.toString()))
        val data = root["data"].objOrNull() ?: return null
        return data.str("url").takeIf { it.isNotBlank() }
    }

    suspend fun hotSearch(): List<String> {
        runCatching {
            val root = raw("/search/hot/detail")
            val list = arrOrEmpty(root["data"]).mapNotNull {
                (it as? JsonObject)?.str("searchWord")?.takeIf { w -> w.isNotBlank() }
            }
            if (list.isNotEmpty()) return list.take(10)
        }
        runCatching {
            val root = raw("/search/hot")
            val result = root["result"].objOrNull() ?: return emptyList()
            return arrOrEmpty(result["hots"]).mapNotNull {
                (it as? JsonObject)?.str("first")?.takeIf { w -> w.isNotBlank() }
            }.take(10)
        }
        return emptyList()
    }
}
