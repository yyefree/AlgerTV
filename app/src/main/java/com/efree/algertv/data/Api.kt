package com.efree.algertv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 对接 NeteaseCloudMusicApi（AlgerMusicPlayer 使用的同一套接口）。
 * 地址在「设置」里配置，例如 http://192.168.1.10:30488
 */
object Api {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    class ApiException(message: String) : Exception(message)

    private suspend fun raw(path: String, params: Map<String, String> = emptyMap()): JsonObject =
        withContext(Dispatchers.IO) {
            val base = Settings.apiBase
            if (base.isBlank()) throw ApiException("还没有配置 API 服务地址，请先进入「设置」填写")
            val query = params.entries.joinToString("&") {
                "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
            }
            val url = base + path + if (query.isEmpty()) "" else "?$query"
            val request = Request.Builder().url(url).header("User-Agent", "AlgerTV/1.0").build()
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException("接口返回 ${resp.code}")
                if (body.isBlank()) throw ApiException("接口返回为空")
                json.parseToJsonElement(body) as? JsonObject
                    ?: throw ApiException("接口返回格式异常")
            }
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

    // ---------------- 接口 ----------------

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
                playCountText = o.long("playCount").let { if (it > 0) formatCount(it) else "" },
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
                playCountText = o.long("playCount").let { if (it > 0) formatCount(it) else "" },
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
                playCountText = o.long("playCount").let { if (it > 0) formatCount(it) else "" },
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

    /** 返回 (原文歌词, 翻译歌词)，均为 LRC 文本 */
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

    /** 热门搜索词，遥控器上不用打字也能点着搜 */
    suspend fun hotSearch(): List<String> {
        runCatching {
            val root = raw("/search/hot/detail")
            val list = arrOrEmpty(root["data"]).mapNotNull { (it as? JsonObject)?.str("searchWord")?.takeIf { w -> w.isNotBlank() } }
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

    fun formatCount(count: Long): String = when {
        count >= 100_000_000 -> String.format("%.1f亿", count / 100_000_000.0)
        count >= 10_000 -> String.format("%.1f万", count / 10_000.0)
        else -> count.toString()
    }
}
