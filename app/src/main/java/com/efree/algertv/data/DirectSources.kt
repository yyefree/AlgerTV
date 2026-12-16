package com.efree.algertv.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * 直连音源：直接对各家公开接口取流，不经过任何第三方聚合中转。
 *
 * 这一批接口来自 RuiC-MusicDock（https://github.com/HRuiCcc/RuiC-MusicDock）的实现思路，
 * 实测筛选后只留下「搜索和取流都能真出声音」的四家：
 *
 * | 源 | 搜索 | 取流 | 说明 |
 * |---|---|---|---|
 * | 酷我 | search.kuwo.cn/r.s | mobi.kuwo.cn/mobi.s | 320K/AAC 直链，中文曲库最全，无需登录 |
 * | 5sing | search.5sing.kugou.com | mobileapi.5sing.kugou.com | 原创/翻唱/伴奏，UP 主上传音质 |
 * | Jamendo | www.jamendo.com/api | 同域 /api/tracks | CC 授权独立音乐，需现算 x-jam-call 签名 |
 * | Audius | api.audius.co/v1 | /tracks/{id}/stream | 免费独立音乐，公开 API |
 *
 * 被排除的：网易云官方接口未登录一律 `code=-110`、外链 302 到 /404；酷狗搜索可用但取流恒空；
 * QQ 的 vkey 未登录不返回 purl。它们只保留「能搜到」，播不出来，所以不做。
 *
 * 这些源的 id 都不是数字（Audius 是 base58），统一编码进 [Song.id] 的高段：
 * 解码时按段位反查源，播放队列、收藏、下载记录都不需要额外的表。
 */
object DirectSources {

    private const val TAG = "AlgerTVSrc"
    // 酷我 / 5sing 会按 UA 判客户端，Mozilla 前缀不能动，版本号跟在后面
    private val UA = "Mozilla/5.0 (Linux; Android 9) $MUSIC_UA"

    // 每个源占 1e12 一段，互不重叠，也不和网易云的歌曲 id（9 位以内）撞车
    private const val SEG = 1_000_000_000_000L
    private const val KUWO = 2 * SEG
    private const val JAMENDO = 3 * SEG
    private const val FIVESING = 4 * SEG
    private const val AUDIUS = 5 * SEG

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client get() = BuiltinSource.http

    // 直链带签名/时效，必须记时间戳：早先这里是永久缓存，过一阵再播同一首会直接 403
    private val urlCache = ConcurrentHashMap<Long, Pair<String, Long>>()
    private const val URL_TTL_MS = 30 * 60 * 1000L

    /**
     * 直链缓存上限。原来只有「用到某首时顺手删自己」这一条清理路径，
     * 搜过的每一首都在表里躺着，盒子长期不重启就一直涨；这里加个水位线，
     * 满了先把过期的全扫掉，还满再清空——清空的代价只是下次多签一次直链。
     */
    private const val URL_CACHE_MAX = 400

    private fun putUrl(id: Long, url: String) {
        if (id <= 0 || url.isBlank()) return
        if (urlCache.size >= URL_CACHE_MAX) {
            val now = System.currentTimeMillis()
            urlCache.entries.removeAll { now - it.value.second >= URL_TTL_MS }
            if (urlCache.size >= URL_CACHE_MAX) urlCache.clear()
        }
        urlCache[id] = url to System.currentTimeMillis()
    }

    private val audiusIds = ConcurrentHashMap<Long, String>()

    /** Audius 的真 id 是 base58 串，只能留在内存里；同样要设上限，满了清空靠重连找回 */
    private const val AUDIUS_ID_MAX = 1000

    private fun rememberAudius(id: Long, real: String) {
        if (real.isBlank()) return
        if (audiusIds.size >= AUDIUS_ID_MAX) audiusIds.clear()
        audiusIds[id] = real
    }

    /** 这个 id 是不是直连源编出来的 */
    fun kindOf(id: Long): String? = when (id) {
        in KUWO until KUWO + SEG -> "kuwo"
        in JAMENDO until JAMENDO + SEG -> "jamendo"
        in FIVESING until FIVESING + SEG -> "5sing"
        in AUDIUS until AUDIUS + SEG -> "audius"
        else -> null
    }

    fun isDirect(id: Long): Boolean = kindOf(id) != null

    // ---------------------------------------------------------------- 传输

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private suspend fun get(url: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(url).header("User-Agent", UA)
            headers.forEach { (k, v) -> builder.header(k, v) }
            // 可取消：四个源并行搜时，谁先凑够数就把其余 Call 直接 cancel 掉，
            // 不再让它们的线程趴在 socket 上等满超时
            val reply = client.newCall(builder.build()).awaitReply()
            if (!reply.isSuccessful) throw Api.ApiException("HTTP ${reply.code}")
            reply.body
        }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.long(key: String): Long = str(key).toLongOrNull() ?: 0L

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject

    private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray)?.toList() ?: emptyList()

    private fun objOf(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()

    // ---------------------------------------------------------------- 对外：搜索

    /**
     * 四个源并行搜，谁先回来先算谁的，但结果顺序固定按「酷我 → 5sing → Jamendo → Audius」排，
     * 中文歌优先从酷我出，海外曲从后两个出。任一源失败只丢它自己。
     */
    suspend fun search(keyword: String, limit: Int = 30): List<Song> = coroutineScope {
        val q = keyword.trim()
        if (q.isEmpty()) return@coroutineScope emptyList()
        val jobs = listOf(
            async { safeSearch("酷我", q, limit) { k, n -> kuwoSearch(k, n) } },
            async { safeSearch("5sing", q, limit) { k, n -> fiveSingSearch(k, n) } },
            async { safeSearch("Jamendo", q, limit) { k, n -> jamendoSearch(k, n) } },
            async { safeSearch("Audius", q, limit) { k, n -> audiusSearch(k, n) } },
        )
        interleave(jobs.awaitAll(), limit.coerceAtLeast(1) * 2)
    }

    /**
     * 按源轮流取一条，而不是「把四个列表拼起来再截断」。
     *
     * 拼接法的坑：酷我一次就给满 30 条，加上 5sing、Jamendo 早就超过 take 的上限，
     * 排在最后的 Audius 会被整段砍掉——日志里它明明「命中 30 首」，界面上却一条都没有。
     */
    private fun interleave(groups: List<List<Song>>, cap: Int): List<Song> {
        val out = ArrayList<Song>(cap)
        var round = 0
        while (out.size < cap) {
            var picked = false
            for (group in groups) {
                if (round < group.size) {
                    out += group[round]
                    picked = true
                    if (out.size >= cap) break
                }
            }
            if (!picked) break
            round++
        }
        return out
    }

    /** 单源失败只丢它自己，但要把原因记下来，不然界面上就是「什么都没有」查不出是谁挂了 */
    private suspend fun safeSearch(
        name: String,
        keyword: String,
        limit: Int,
        block: suspend (String, Int) -> List<Song>,
    ): List<Song> = try {
        val rows = withTimeoutOrNull(9000) { block(keyword, limit) }
        if (rows == null) {
            Log.w(TAG, "直连·$name 搜索「$keyword」超时")
            emptyList()
        } else {
            if (rows.isNotEmpty()) Log.i(TAG, "直连·$name 搜索「$keyword」命中 ${rows.size} 首")
            else Log.i(TAG, "直连·$name 搜索「$keyword」无结果")
            rows
        }
    } catch (t: Throwable) {
        Log.w(TAG, "直连·$name 搜索「$keyword」失败: ${t.javaClass.simpleName}: ${t.message}")
        emptyList()
    }

    /** 拿「歌名 + 歌手」直接换一条能播的直链，用在上游有曲目信息但取不到流的场合 */
    suspend fun resolveByKeyword(keyword: String): String? {
        val candidates = runCatching { search(keyword, 8) }.getOrDefault(emptyList())
        for (song in candidates) {
            val url = runCatching { resolve(song) }.getOrNull()
            if (!url.isNullOrBlank()) {
                Log.i(TAG, "直连兜底：$keyword -> ${kindOf(song.id)} ${song.name}")
                return url
            }
        }
        return null
    }

    // ---------------------------------------------------------------- 对外：取流 / 歌词

    /** 只有 id、没有曲目信息时的取流：酷我 / Jamendo / 5sing 靠 id 就够 */
    suspend fun resolveById(id: Long): String? =
        resolve(Song(id = id, name = "", artist = "", album = "", cover = null, durationMs = 0))

    suspend fun resolve(song: Song): String? {
        urlCache[song.id]?.let { (cached, at) ->
            if (System.currentTimeMillis() - at < URL_TTL_MS) return cached
            urlCache.remove(song.id)
        }
        val url = when (kindOf(song.id)) {
            "kuwo" -> kuwoUrl((song.id - KUWO).toString())
            "jamendo" -> jamendoUrl((song.id - JAMENDO).toString())
            "5sing" -> {
                val n = song.id - FIVESING
                fiveSingUrl((n / 4).toString(), FIVESING_TYPES[(n % 4).toInt().coerceIn(0, 2)])
            }
            // Audius 的真实 id 是 base58 串，只能存在内存 map 里。
            // App 重启后（最近播放、下载记录、恢复的队列都会重新走这条路）map 是空的，
            // 这时拿「歌名 + 歌手」回搜一次把 id 找回来，否则这首会永远放不出来。
            "audius" -> audiusIds[song.id]?.let { audiusStream(it) }
                ?: audiusRelookup(song)?.let { audiusStream(it) }
            else -> null
        }
        if (!url.isNullOrBlank()) putUrl(song.id, url)
        return url
    }

    /** 播放出错时把这首的直链作废，下次重新去上游签一条新的 */
    fun invalidate(id: Long) {
        urlCache.remove(id)
    }

    private fun audiusStream(trackId: String): String =
        "https://api.audius.co/v1/tracks/$trackId/stream?app_name=AlgerTV"

    private suspend fun audiusRelookup(song: Song): String? {
        if (song.name.isBlank()) return null
        val keyword = listOf(song.name, song.artist.substringBefore(" / ")).joinToString(" ").trim()
        val rows = runCatching { audiusSearch(keyword, 10) }.getOrDefault(emptyList())
        val hit = rows.firstOrNull { it.name == song.name } ?: rows.firstOrNull() ?: return null
        val real = audiusIds[hit.id] ?: return null
        rememberAudius(song.id, real)
        Log.i(TAG, "Audius 重连：${song.name} -> $real")
        return real
    }

    suspend fun lyric(id: Long): Pair<String, String> {
        if (kindOf(id) != "kuwo") return "" to ""
        val rid = (id - KUWO).toString()
        val body = runCatching {
            get(
                "https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=$rid",
                mapOf("Referer" to "https://m.kuwo.cn/"),
            )
        }.getOrNull() ?: return "" to ""
        val lines = objOf(body)?.get("data").obj()?.get("lrclist").arr() ?: return "" to ""
        val sb = StringBuilder()
        for (el in lines) {
            val o = el.obj() ?: continue
            val seconds = o.str("time").toFloatOrNull() ?: continue
            val text = o.str("line").trim()
            val total = (seconds * 100).toInt()
            val mm = total / 6000
            val ss = (total % 6000) / 100
            val cs = total % 100
            sb.append("[%02d:%02d.%02d]%s\n".format(mm, ss, cs, text))
        }
        return sb.toString() to ""
    }

    // ---------------------------------------------------------------- 酷我

    private val kuwoField = Regex("""'([A-Za-z_]+)'\s*:\s*'((?:[^'\\]|\\.)*)'""")
    private val kuwoAnchor = Regex("""'DC_TARGETID'\s*:\s*'""")

    /**
     * 酷我每条记录里还嵌着小对象（`audiobookpayinfo`、`mvpayinfo`），
     * 所以不能按「不含花括号的对象」切块。这里改用 DC_TARGETID 当锚点：
     * 先扫出全部字段出现位置，再给每个锚点挑「离它最近」的那份字段值。
     */
    private fun kuwoRecords(text: String): List<Map<String, String>> {
        val wanted = setOf(
            "SONGNAME", "NAME", "ARTIST", "ALBUM", "DURATION",
            "PICPATH", "web_albumpic_short", "DC_TARGETID", "MUSICRID",
        )
        val fields = kuwoField.findAll(text)
            .filter { it.groupValues[1] in wanted }
            .map { Triple(it.groupValues[1], it.groupValues[2], it.range.first) }
            .toList()
        val anchors = kuwoAnchor.findAll(text).map { it.range.first }.toList()
        return anchors.mapIndexed { index, at ->
            // 每条记录的取值范围用「相邻锚点的中点」切开：原来统一 ±2000 会把
            // 邻居的字段吃进来，某条恰好没有 DURATION 时就会拿到别人的时长，
            // 被误判成 10 秒试听片而整首丢掉
            val lo = if (index == 0) at - 2000 else (anchors[index - 1] + at) / 2
            val hi = if (index == anchors.lastIndex) at + 2000 else (at + anchors[index + 1]) / 2
            val best = HashMap<String, String>()
            val bestDist = HashMap<String, Int>()
            for ((key, value, pos) in fields) {
                if (pos < lo || pos > hi) continue
                val dist = Math.abs(pos - at)
                val prev = bestDist[key]
                if (prev == null || dist < prev) {
                    best[key] = value
                    bestDist[key] = dist
                }
            }
            best
        }.toList()
    }

    /** 酷我返回的是单引号伪 JSON，还夹着 \\u 转义、\\& 与 HTML 实体 */
    private fun kuwoUnescape(raw: String): String {
        var s = Regex("""\\u([0-9a-fA-F]{4})""").replace(raw) {
            it.groupValues[1].toInt(16).toChar().toString()
        }
        s = s.replace("\\&", "&").replace("\\/", "/").replace("\\'", "'")
        return s
    }

    private fun kuwoText(value: String): String = value
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .trim()

    private suspend fun kuwoSearch(keyword: String, limit: Int): List<Song> {
        val url = "http://search.kuwo.cn/r.s?all=${enc(keyword)}&ft=music&itemset=web_2013" +
            "&client=kt&pn=0&rn=${limit.coerceIn(1, 50)}&rformat=json&encoding=utf8"
        val text = kuwoUnescape(get(url, mapOf("Referer" to "http://www.kuwo.cn/")))
        val records = kuwoRecords(text)
        Log.i(TAG, "酷我原始 ${text.length} 字符 / 条目 ${records.size}")
        if (records.isEmpty() && text.isNotBlank()) {
            Log.w(TAG, "酷我返回样本：" + text.take(200).replace("\n", " "))
            return emptyList()
        }
        val out = mutableListOf<Song>()
        for (fields in records) {
            val rid = (fields["DC_TARGETID"] ?: fields["MUSICRID"] ?: "")
                .replace("MUSIC_", "").filter { it.isDigit() }
            if (rid.isBlank()) continue
            // 同一接口在不同 itemset 下字段名不一样：网页版给 SONGNAME，web_2013 给 NAME
            val rawName = fields["SONGNAME"].orEmpty().ifBlank { fields["NAME"].orEmpty() }
            val name = kuwoText(rawName).ifBlank { "未知曲目" }
            val artist = kuwoText(fields["ARTIST"].orEmpty()).ifBlank { "未知歌手" }
            // 版权受限曲目只能拿到 10~30 秒试听片，播下去就是「响两声就完」，直接丢掉
            val seconds = fields["DURATION"]?.toLongOrNull() ?: 0L
            if (seconds in 1..59) continue
            if (name.contains("伴奏")) continue
            val pic = (fields["web_albumpic_short"] ?: fields["PICPATH"].orEmpty()).trimStart('/')
            out += Song(
                id = KUWO + rid.toLong(),
                name = name,
                artist = artist,
                album = kuwoText(fields["ALBUM"].orEmpty()),
                cover = if (pic.isBlank()) null else "https://img1.kuwo.cn/star/albumcover/$pic",
                durationMs = seconds * 1000,
            )
            if (out.size >= limit) break
        }
        return out
    }

    private suspend fun kuwoUrl(rid: String): String? {
        for (br in listOf("320kmp3", "128kmp3")) {
            val url = "http://mobi.kuwo.cn/mobi.s?f=web&source=kwplayer_ar_5.1.0.0_B_jiakong_vh.apk" +
                "&type=convert_url_with_sign&br=$br&rid=$rid"
            val body = runCatching { get(url, mapOf("User-Agent" to "okhttp/3.10.0")) }.getOrNull() ?: continue
            val data = objOf(body)?.get("data").obj() ?: continue
            val link = data.str("url")
            if (link.startsWith("http")) return link
        }
        return null
    }

    // ---------------------------------------------------------------- 5sing

    private val FIVESING_TYPES = listOf("yc", "fc", "bz")

    private suspend fun fiveSingSearch(keyword: String, limit: Int): List<Song> {
        val url = "http://search.5sing.kugou.com/home/json?keyword=${enc(keyword)}" +
            "&sort=1&page=1&filter=0&type=0"
        val body = runCatching {
            get(url, mapOf("Referer" to "http://5sing.kugou.com/"))
        }.getOrNull() ?: return emptyList()
        val list = objOf(body.replace("<\\/", "</"))?.get("list").arr()
        val out = mutableListOf<Song>()
        for (el in list) {
            val o = el.obj() ?: continue
            val id = o.str("songId").toLongOrNull() ?: continue
            val type = o.str("typeEname").ifBlank { "yc" }
            if (type == "bz") continue   // 伴奏不是歌，别塞进搜索结果
            val idx = FIVESING_TYPES.indexOf(type).coerceAtLeast(0)
            out += Song(
                id = FIVESING + id * 4 + idx,
                name = kuwoText(o.str("songName")).ifBlank { "未知曲目" },
                artist = kuwoText(o.str("singer")).ifBlank { "未知歌手" },
                album = o.str("typeName"),
                cover = null,
                durationMs = 0,
            )
            if (out.size >= limit) break
        }
        return out
    }

    private suspend fun fiveSingUrl(songId: String, songType: String): String? {
        val url = "http://mobileapi.5sing.kugou.com/song/getSongUrl?songid=$songId&songtype=$songType"
        val body = runCatching { get(url) }.getOrNull() ?: return null
        val data = objOf(body)?.get("data").obj() ?: return null
        for (key in listOf("squrl", "hqurl", "lqurl")) {
            val link = data.str(key).ifBlank { data.str("${key}_backup") }
            if (link.startsWith("http")) return link
        }
        return null
    }

    // ---------------------------------------------------------------- Jamendo

    /**
     * 站点要求 x-jam-call 签名：`$` + sha1(路径 + 随机数) + `*` + 随机数 + `~`。
     * 不用注册开发者 client_id，带对签名就能搜、能取流。
     */
    private fun jamendoHeaders(path: String): Map<String, String> {
        val nonce = Random.nextDouble().toString()
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("$path$nonce".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return mapOf(
            "referer" to "https://www.jamendo.com/search",
            "x-jam-version" to "4rkl5f",
            "x-requested-with" to "XMLHttpRequest",
            "accept" to "application/json, text/plain, */*",
            "x-jam-call" to "\$$digest*$nonce~",
        )
    }

    private suspend fun jamendoSearch(keyword: String, limit: Int): List<Song> {
        val url = "https://www.jamendo.com/api/search?query=${enc(keyword)}&type=track" +
            "&limit=${limit.coerceIn(1, 50)}&identities=www&offset=0"
        val body = runCatching { get(url, jamendoHeaders("/api/search")) }.getOrNull() ?: return emptyList()
        val rows = runCatching { json.parseToJsonElement(body).arr() }.getOrDefault(emptyList())
        val out = mutableListOf<Song>()
        for (el in rows) {
            val o = el.obj() ?: continue
            val id = o.str("id").toLongOrNull() ?: continue
            val cover = runCatching {
                val c = o["cover"].obj() ?: return@runCatching null
                val big = c["big"].obj() ?: c["small"].obj() ?: return@runCatching null
                listOf("size600", "size400", "size300", "size200").firstNotNullOfOrNull {
                    big.str(it).takeIf { u -> u.isNotBlank() }
                }
            }.getOrNull()
            out += Song(
                id = JAMENDO + id,
                name = o.str("name").ifBlank { "未知曲目" },
                artist = o["artist"].obj()?.str("name").orEmpty().ifBlank { "Jamendo 音乐人" },
                album = o["album"].obj()?.str("name").orEmpty(),
                cover = cover,
                durationMs = o.str("duration").toLongOrNull()?.let { it * 1000 } ?: 0L,
            )
            if (out.size >= limit) break
        }
        return out
    }

    private suspend fun jamendoUrl(trackId: String): String? {
        val body = runCatching {
            get("https://www.jamendo.com/api/tracks?id%5B%5D=$trackId", jamendoHeaders("/api/tracks"))
        }.getOrNull() ?: return null
        val rows = runCatching { json.parseToJsonElement(body).arr() }.getOrDefault(emptyList())
        val item = rows.firstOrNull()?.obj() ?: return null
        for ((kind, key) in listOf("download" to "mp3", "stream" to "mp32", "stream" to "mp3")) {
            val link = item[kind].obj()?.str(key).orEmpty()
            if (link.startsWith("http")) return link
        }
        return null
    }

    // ---------------------------------------------------------------- Audius

    private suspend fun audiusSearch(keyword: String, limit: Int): List<Song> {
        val url = "https://api.audius.co/v1/tracks/search?query=${enc(keyword)}" +
            "&limit=${limit.coerceIn(1, 50)}&app_name=AlgerTV"
        val body = runCatching { get(url) }.getOrNull() ?: return emptyList()
        val rows = objOf(body)?.get("data").arr()
        val out = mutableListOf<Song>()
        for (el in rows) {
            val o = el.obj() ?: continue
            val raw = o.str("id")
            if (raw.isBlank()) continue
            if ((o["is_streamable"] as? JsonPrimitive)?.contentOrNull == "false") continue
            val id = AUDIUS + (raw.hashCode().toLong() and 0xFFFFFFFFL) % SEG
            rememberAudius(id, raw)
            val artwork = o["artwork"].obj()
            out += Song(
                id = id,
                name = o.str("title").ifBlank { "未知曲目" },
                artist = o["user"].obj()?.str("name").orEmpty().ifBlank { "Audius 音乐人" },
                album = o.str("genre").ifBlank { "Audius" },
                cover = artwork?.str("480x480")?.takeIf { it.isNotBlank() }
                    ?: artwork?.str("150x150")?.takeIf { it.isNotBlank() },
                durationMs = (o.str("duration").toDoubleOrNull() ?: 0.0).toLong() * 1000,
            )
            if (out.size >= limit) break
        }
        return out
    }
}
