package com.efree.algertv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
 * 内置音源：公开的网易云节点（免配置，装机即用）。
 * 支持：歌曲搜索、歌单全量曲目、取流、歌词、封面。
 * 不支持：推荐歌单、歌单搜索、MV（这些要走自建 NeteaseCloudMusicApi）。
 */
object BuiltinSource {
    const val BASE = "https://music-api.gdstudio.xyz/api.php"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** 网易云官方榜单 id 是长期稳定的，直接内置 */
    val toplists: List<PlaylistItem> = listOf(
        PlaylistItem(19723756, "飙升榜", null, "每小时更新"),
        PlaylistItem(3778678, "热歌榜", null, "每周更新"),
        PlaylistItem(3779629, "新歌榜", null, "每天更新"),
        PlaylistItem(2884035, "原创榜", null, "每周更新"),
        PlaylistItem(4395559, "华语金曲榜", null, "经典中文"),
        PlaylistItem(991319590, "中文说唱榜", null, "每周更新"),
        PlaylistItem(5059642708, "国风榜", null, "每周更新"),
        PlaylistItem(745956260, "韩语榜", null, "每周更新"),
        PlaylistItem(60131, "日本Oricon榜", null, "每周更新"),
        PlaylistItem(2809513713, "欧美热歌榜", null, "每周更新"),
        PlaylistItem(60198, "美国Billboard", null, "每周更新"),
        PlaylistItem(180106, "UK排行榜", null, "每周更新"),
        PlaylistItem(1978921795, "电音榜", null, "每周更新"),
        PlaylistItem(10520166, "国电榜", null, "每周更新"),
        PlaylistItem(71384707, "古典榜", null, "每周更新"),
        PlaylistItem(71385702, "ACG榜", null, "每周更新"),
    ).distinctBy { it.id }

    /** 没配置自建 API 时，用这批词做一键搜索 */
    val hotWords: List<String> = listOf(
        "周杰伦", "林俊杰", "华语流行", "粤语经典", "轻音乐", "纯音乐", "摇滚", "民谣", "钢琴", "老歌",
    )

    private suspend fun get(params: Map<String, String>): JsonElement = withContext(Dispatchers.IO) {
        val query = params.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        val request = Request.Builder()
            .url("$BASE?$query")
            .header("User-Agent", "AlgerTV/1.2")
            .build()
        // 老旧盒子 TLS 握手偏慢，超时类错误自动再试一次
        var attempt = 0
        while (true) {
            attempt++
            try {
                client.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw Api.ApiException("内置音源返回 ${resp.code}")
                    if (body.isBlank()) throw Api.ApiException("内置音源无返回，可能是该歌曲无版权或接口限流")
                    if (body.startsWith("<")) throw Api.ApiException("内置音源被拦截，稍后再试")
                    return@withContext json.parseToJsonElement(body)
                }
            } catch (e: java.net.SocketTimeoutException) {
                if (attempt >= 2) throw Api.ApiException("网络超时，请检查盒子网络后点「搜索」重试")
            } catch (e: java.io.IOException) {
                if (attempt >= 2) throw Api.ApiException("网络异常：${e.message ?: "连接失败"}")
            }
        }
        @Suppress("UNREACHABLE_CODE")
        throw Api.ApiException("内置音源请求失败")
    }

    private fun JsonObject.str(key: String): String {
        val e = this[key] ?: return ""
        return if (e is JsonPrimitive) e.contentOrNull ?: "" else ""
    }

    private fun JsonObject.long(key: String): Long = str(key).toLongOrNull() ?: 0L

    private fun arr(e: JsonElement?): List<JsonElement> = (e as? JsonArray)?.toList() ?: emptyList()

    private fun JsonObject.songOf(): Song {
        val artists = arr(this["ar"]).mapNotNull { (it as? JsonObject)?.str("name") }
            .ifEmpty { arr(this["artist"]).mapNotNull { (it as? JsonPrimitive)?.contentOrNull } }
        val album = this["al"] as? JsonObject
        return Song(
            id = long("id"),
            name = str("name"),
            artist = artists.joinToString(" / ").ifBlank { "未知歌手" },
            album = album?.str("name").orEmpty(),
            cover = album?.str("picUrl")?.takeIf { it.isNotBlank() },
            durationMs = long("dt"),
        )
    }

    suspend fun coverUrl(picId: String, size: Int = 300): String? {
        if (picId.isBlank()) return null
        val root = get(mapOf("types" to "pic", "source" to "netease", "id" to picId, "size" to size.toString()))
        return (root as? JsonObject)?.str("url")?.takeIf { it.isNotBlank() }
    }

    suspend fun searchSongs(keywords: String, limit: Int = 40): List<Song> {
        val root = get(
            mapOf(
                "types" to "search",
                "source" to "netease",
                "name" to keywords,
                "count" to limit.coerceIn(1, 50).toString(),
                "pages" to "1",
            ),
        )
        val rows = arr(root).mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val artists = arr(o["artist"]).mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            val song = Song(
                id = o.str("id").toLongOrNull() ?: 0L,
                name = o.str("name"),
                artist = artists.joinToString(" / ").ifBlank { "未知歌手" },
                album = o.str("album"),
                cover = null,
                durationMs = 0,
            )
            song to o.str("pic_id")
        }
        if (rows.isEmpty()) return emptyList()
        // 只给前 4 首补封面：老盒子并发 TLS 握手慢，减少同时连接数
        val covers = coroutineScope {
            rows.mapIndexed { index, pair ->
                if (index < 4) {
                    async { runCatching { coverUrl(pair.second) }.getOrNull() }
                } else {
                    async { null }
                }
            }.awaitAll()
        }
        return rows.mapIndexed { index, pair -> pair.first.copy(cover = covers.getOrNull(index)) }
    }

    /** 一次请求拿到歌单元信息 + 全部曲目 */
    suspend fun playlist(id: Long): Pair<PlaylistItem, List<Song>> {
        val root = get(mapOf("types" to "playlist", "source" to "netease", "id" to id.toString())) as? JsonObject
            ?: return PlaylistItem(id, "歌单", null) to emptyList()
        val pl = root["playlist"] as? JsonObject ?: return PlaylistItem(id, "歌单", null) to emptyList()
        val item = PlaylistItem(
            id = pl.long("id").takeIf { it > 0 } ?: id,
            name = pl.str("name").ifBlank { "歌单" },
            cover = pl.str("coverImgUrl").takeIf { it.isNotBlank() },
            desc = pl.str("updateFrequency"),
            count = pl.long("trackCount").toInt(),
            playCountText = pl.long("playCount").let { if (it > 0) Api.formatCount(it) else "" },
        )
        val tracks = arr(pl["tracks"]).mapNotNull { (it as? JsonObject)?.songOf() }
            .filter { it.id > 0 }
        return item to tracks
    }

    suspend fun songUrl(id: Long): String? {
        for (br in listOf("320", "192", "128")) {
            val root = get(
                mapOf("types" to "url", "source" to "netease", "id" to id.toString(), "br" to br),
            ) as? JsonObject ?: continue
            val url = root.str("url")
            if (url.isNotBlank()) return url
        }
        return null
    }

    suspend fun lyric(id: Long): Pair<String, String> {
        val root = get(mapOf("types" to "lyric", "source" to "netease", "id" to id.toString())) as? JsonObject
            ?: return "" to ""
        return root.str("lyric") to root.str("tlyric")
    }
}
