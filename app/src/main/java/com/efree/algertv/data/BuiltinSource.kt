package com.efree.algertv.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * 内置音源：公开的网易云节点（免配置，装机即用）。
 *
 * 主接口 https://music-api.gdstudio.xyz 是社区演示实例，2026-12 起会间歇返回 503/502/504
 * （实测约 3 成请求失败：网关后面多台后端里有一台挂了，重试基本都能命中好的一台）。
 * 所以这里做了两件事：
 *  1. 每个请求自动重试 [MAX_TRY] 次，退避 250/500/1000ms + 随机抖动，5xx、429、超时、断连都重试；
 *  2. 主接口整片失败时，切到备用实例（Meting 协议）兜底。
 *
 * 备用实例给的 id 是合成出来的（[FAKE_ID_BASE] 起），只能当「歌名 + 歌手」的线索用，
 * 取流一律回网易云搜同款；直链缓存带 30 分钟有效期，过期不再复用。
 */
object BuiltinSource {
    const val BASE = "https://music-api.gdstudio.xyz/api.php"
    private const val METING = "https://api.i-meto.com/meting/api"
    private val UA = MUSIC_UA
    private const val MAX_TRY = 3
    private const val TAG = "AlgerTVSrc"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 自带一套 Conscrypt TLS 栈。
     * 盒子是 Android 9，系统 BoringSSL 最高只到 TLS 1.2；而部分音源站点（如 api.i-meto.com）
     * 在 Cloudflare 上设了「最低 TLS 1.3」，握手会被回 alert 70（protocol version）。
     * 装上 Conscrypt 后能直接谈 TLS 1.3，老盒子也能连。失败就退回系统默认栈。
     */
    private val tls: Pair<javax.net.ssl.SSLSocketFactory, javax.net.ssl.X509TrustManager>? = runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 29) return@runCatching null // 新系统自带 TLS 1.3
        val provider = org.conscrypt.Conscrypt.newProvider()
        java.security.Security.insertProviderAt(provider, 1)
        val tmFactory = javax.net.ssl.TrustManagerFactory
            .getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm())
        tmFactory.init(null as java.security.KeyStore?)
        val tm = tmFactory.trustManagers.filterIsInstance<javax.net.ssl.X509TrustManager>().first()
        val ctx = javax.net.ssl.SSLContext.getInstance("TLS", provider)
        ctx.init(null, arrayOf<javax.net.ssl.TrustManager>(tm), null)
        Log.i(TAG, "已启用 Conscrypt TLS 栈，协议上限 TLS 1.3")
        ctx.socketFactory to tm
    }.onFailure { Log.w(TAG, "Conscrypt 启用失败，退回系统 TLS 栈: ${it.message}") }.getOrNull()

    private val client = OkHttpClient.Builder()
        .apply {
            tls?.let { (factory, tm) -> sslSocketFactory(factory, tm) }
        }
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(16, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** 直连音源复用这套连接池与 TLS 栈，省得再建一遍 */
    internal val http: OkHttpClient get() = client

    /**
     * 备用实例给酷狗这类非数字 id 时，会按哈希合成一个 id。这类 id 在网易云自己的接口里并不存在，
     * 拿去请求只会白等几轮重试，所以留个水位线判断。
     */
    private const val FAKE_ID_BASE = 9_000_000_000L

    private fun isFakeId(id: Long): Boolean = id >= FAKE_ID_BASE

    /** 缓存的值 + 写入时刻：网易云直链带时效，过期再取流必然失败 */
    private class Cached(val value: String, val at: Long)

    /** 直链有效期按 30 分钟算，宁可多取一次也别拿过期链接去播 */
    private const val CACHE_TTL_MS = 30 * 60 * 1000L

    private val urlCache = ConcurrentHashMap<Long, Cached>()

    private const val CACHE_MAX = 600

    private fun putUrl(id: Long, url: String) {
        if (id <= 0 || url.isBlank()) return
        if (urlCache.size >= CACHE_MAX) evictOldest()
        urlCache[id] = Cached(url, System.currentTimeMillis())
    }

    /** 满了淘汰最旧的四分之一，别整体清空——清空等于把刚取到的好链接全扔掉 */
    private fun evictOldest() {
        urlCache.entries
            .sortedBy { it.value.at }
            .take((CACHE_MAX / 4).coerceAtLeast(1))
            .forEach { urlCache.remove(it.key) }
    }

    /** 取缓存，顺手把过期的清掉 */
    private fun cachedUrl(id: Long): String? {
        val c = urlCache[id] ?: return null
        if (System.currentTimeMillis() - c.at > CACHE_TTL_MS) {
            urlCache.remove(id)
            return null
        }
        return c.value
    }

    /** 取流失败时清掉这条缓存，下次会重新问一次接口 */
    fun invalidateUrl(id: Long) {
        urlCache.remove(id)
    }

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

    /** 一个可选音乐库：主接口按 [id] 传 source，备用实例按 [meting] 传 server */
    data class MusicSource(val id: String, val label: String, val meting: String?)

    val sources: List<MusicSource> = listOf(
        MusicSource("netease", "网易云", "netease"),
        MusicSource("kugou", "酷狗", "kugou"),
        MusicSource("tencent", "QQ音乐", "tencent"),
        MusicSource("kuwo", "酷我", "kuwo"),
        MusicSource("migu", "咪咕", "migu"),
    )

    fun currentSource(): MusicSource =
        sources.firstOrNull { it.id == Settings.musicSource } ?: sources.first()

    /** 这首歌搜出来时属于哪个库，取流时不至于串库 */
    private val idSource = ConcurrentHashMap<Long, String>()

    /**
     * 这张表只是「id → 曲库」的线索，丢了顶多退化成按网易云取流，代价极小；
     * 但它原来只增不删，盒子挂几天、搜过上百次以后就是几万条常驻内存。
     * 到上限整体清空最省事，下一次搜索会把用得到的重新填回来。
     */
    private const val ID_SOURCE_MAX = 4000

    private fun rememberSource(id: Long, source: String) {
        if (id <= 0 || source.isBlank()) return
        if (idSource.size >= ID_SOURCE_MAX) idSource.clear()
        idSource[id] = source
    }

    // ---------------------------------------------------------------- 传输层

    /**
     * 429 冷却：主接口是按 IP 计数的，被限流后继续重试只会把窗口越拖越长。
     * 命中一次就整体静默 [COOLDOWN_MS]，期间所有请求直接快速失败。
     */
    @Volatile
    private var cooldownUntil = 0L

    private const val COOLDOWN_MS = 45_000L

    /** 还要等多少毫秒才解除冷却（0 表示没在冷却） */
    fun cooldownLeftMs(): Long = (cooldownUntil - System.currentTimeMillis()).coerceAtLeast(0)

    /**
     * 带重试的 GET：5xx / 断连重试；4xx 与 429 是请求本身的问题，直接报错。
     * 超时也不重试——对面已经不说话，重排一遍只会让用户多等一个读超时。
     */
    private suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        cooldownLeftMs().let { left ->
            if (left > 0) throw Api.ApiException("音源限流，请 ${left / 1000 + 1} 秒后再试")
        }
        var lastError = "未知错误"
        for (attempt in 1..MAX_TRY) {
            try {
                val request = Request.Builder().url(url).header("User-Agent", UA).build()
                val reply = client.newCall(request).awaitReply()
                val body = reply.body
                if (reply.isSuccessful) {
                    when {
                        body.isBlank() -> lastError = "返回为空"
                        body.startsWith("<") -> lastError = "被网关拦截"
                        else -> return@withContext body
                    }
                } else {
                    lastError = "HTTP ${reply.code}"
                    if (reply.code == 429) {
                        cooldownUntil = System.currentTimeMillis() + COOLDOWN_MS
                        Log.w(TAG, "接口限流 429，进入 ${COOLDOWN_MS / 1000}s 冷却")
                        throw Api.ApiException("音源限流，请稍后再试")
                    }
                    if (reply.code in 400..499) {
                        throw Api.ApiException("音源拒绝了请求（${reply.code}）")
                    }
                }
            } catch (e: Api.ApiException) {
                Log.w(TAG, "GET $url 被拒绝: ${e.message}")
                throw e
            } catch (e: java.net.SocketTimeoutException) {
                Log.w(TAG, "GET $url 超时，不再重试")
                throw Api.ApiException("音源超时")
            } catch (e: java.io.IOException) {
                lastError = "网络异常（${e.message ?: "连接失败"}）"
                Log.w(TAG, "GET $url 第 $attempt 次失败: ${e.javaClass.simpleName}: ${e.message}", e)
            }
            if (attempt < MAX_TRY) delay((250L shl (attempt - 1)) + Random.nextLong(0, 160))
        }
        throw Api.ApiException("音源繁忙（$lastError），已自动重试 $MAX_TRY 次，稍后再点一次")
    }

    private suspend fun gd(params: Map<String, String>): JsonElement {
        val query = params.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        return json.parseToJsonElement(fetch("$BASE?$query"))
    }

    private suspend fun meting(query: String): JsonElement =
        json.parseToJsonElement(fetch("$METING?$query"))

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // ---------------------------------------------------------------- 解析工具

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

    private val idInUrl = Regex("[?&]id=([^&]+)")
    private val serverInUrl = Regex("[?&]server=([a-z]+)")

    /**
     * 备用实例的一条记录：只取标题/歌手/封面（歌词、直链那两个接口 2026-12 起全线 404，
     * 拿到的链接点开就是 404，播不了，所以不再当播放地址缓存）。
     * 酷狗这类库的 id 是十六进制哈希，塞不进 Long，就按哈希合成一个 90 亿以上的稳定数字当 id；
     * 真正播放时统一由 [resolveUrl] 拿「歌名 + 歌手」回网易云找同款。
     */
    private fun JsonObject.metingSongOf(): Song? {
        val url = str("url")
        val lrc = str("lrc")
        val raw = idInUrl.find(url)?.groupValues?.get(1)?.takeIf { it != "undefined" }
            ?: idInUrl.find(lrc)?.groupValues?.get(1)?.takeIf { it != "undefined" }
            ?: return null
        val id = raw.toLongOrNull() ?: (FAKE_ID_BASE + (raw.hashCode().toLong() and 0x3FFFFFFFL))
        val server = serverInUrl.find(url)?.groupValues?.get(1)
        if (server != null) rememberSource(id, server)
        return Song(
            id = id,
            name = str("title").ifBlank { str("name").ifBlank { "未知歌曲" } },
            artist = str("author").ifBlank { str("artist").ifBlank { "未知歌手" } },
            album = "",
            cover = str("pic").takeIf { it.isNotBlank() },
            durationMs = 0,
        )
    }

    // ---------------------------------------------------------------- 对外能力

    /**
     * 「测试连接」用：真发一个最轻的搜索请求。
     *
     * 原来 Api.ping() 在内置模式下打的是 songUrl(347230) 再包一层 runCatching：
     * 那首歌从没被搜索过、idSource 里没有记录，songUrl 直接返回 null 而不抛异常，
     * runCatching 于是判定「成功」——不管音源是不是全挂了，按钮都显示连接成功。
     */
    suspend fun ping(): Boolean = runCatching {
        gd(mapOf("types" to "search", "source" to "netease", "name" to "ping", "count" to "1", "pages" to "1"))
    }.isSuccess

    suspend fun coverUrl(picId: String, size: Int = 300): String? {
        if (picId.isBlank()) return null
        val root = runCatching {
            gd(mapOf("types" to "pic", "source" to "netease", "id" to picId, "size" to size.toString()))
        }.getOrNull() as? JsonObject ?: return null
        return root.str("url").takeIf { it.isNotBlank() }
    }

    suspend fun searchSongs(keywords: String, limit: Int = 40): List<Song> {
        val count = limit.coerceIn(1, 50)
        val want = currentSource()
        // 先搜用户选的库，搜不到/接口不通就依次换到已知可用的库，别让页面空着
        val order = (listOf(want) + sources.filter { it.id != want.id }).distinctBy { it.id }
        var anyOk = false
        var lastError: String? = null
        for (src in order) {
            val hit = runCatching { searchPrimary(keywords, count, src.id) }
                .onFailure {
                    lastError = it.message
                    Log.w(TAG, "主接口 ${src.id} 搜索「$keywords」失败: ${it.message}")
                }
                .getOrNull()
            if (!hit.isNullOrEmpty()) {
                if (src.id != want.id) Log.i(TAG, "「$keywords」改由 ${src.id} 曲库命中")
                return hit
            }
            if (hit != null) anyOk = true
            val server = src.meting ?: continue
            val alt = runCatching { searchMeting(keywords, count, server) }
                .onFailure {
                    lastError = it.message
                    Log.w(TAG, "备用 $server 搜索「$keywords」失败: ${it.message}")
                }
                .getOrNull()
            if (!alt.isNullOrEmpty()) {
                if (src.id != want.id) Log.i(TAG, "「$keywords」改由 $server 备用实例命中")
                return alt
            }
            if (alt != null) anyOk = true
        }
        // 有库正常应答但都没结果 → 交空列表给界面提示「没搜到」；全部报错 → 抛出原因
        if (anyOk) return emptyList()
        throw Api.ApiException(lastError ?: "所有曲库搜索「$keywords」都失败了")
    }

    private suspend fun searchPrimary(keywords: String, count: Int, sourceId: String): List<Song> {
        val root = gd(
            mapOf(
                "types" to "search",
                "source" to sourceId,
                "name" to keywords,
                "count" to count.toString(),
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
            rememberSource(song.id, sourceId)
            song to o.str("pic_id")
        }.filter { it.first.id > 0 }
        if (rows.isEmpty()) return emptyList()
        // 只给前 3 首补封面：老盒子并发 TLS 握手慢，减少同时连接数
        val covers = coroutineScope {
            rows.mapIndexed { index, pair ->
                if (index < 3) async { runCatching { coverUrl(pair.second) }.getOrNull() }
                else async { null }
            }.awaitAll()
        }
        return rows.mapIndexed { index, pair -> pair.first.copy(cover = covers.getOrNull(index)) }
    }

    private suspend fun searchMeting(keywords: String, count: Int, server: String): List<Song> {
        val root = meting("server=$server&type=search&id=${enc(keywords)}")
        return arr(root).mapNotNull { (it as? JsonObject)?.metingSongOf() }.take(count)
    }

    /** 一次请求拿到歌单元信息 + 全部曲目 */
    suspend fun playlist(id: Long): Pair<PlaylistItem, List<Song>> {
        val primary = runCatching { playlistPrimary(id) }.getOrNull()
        if (primary != null && primary.second.isNotEmpty()) return primary
        val fallback = runCatching { playlistMeting(id) }.getOrNull()
        return fallback ?: (primary ?: (titleOf(id) to emptyList()))
    }

    private fun titleOf(id: Long): PlaylistItem =
        toplists.firstOrNull { it.id == id } ?: PlaylistItem(id, "歌单", null)

    private suspend fun playlistPrimary(id: Long): Pair<PlaylistItem, List<Song>> {
        val root = gd(mapOf("types" to "playlist", "source" to "netease", "id" to id.toString()))
            as? JsonObject ?: return titleOf(id) to emptyList()
        val pl = root["playlist"] as? JsonObject ?: return titleOf(id) to emptyList()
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
        tracks.forEach { rememberSource(it.id, "netease") }
        return item to tracks
    }

    private suspend fun playlistMeting(id: Long): Pair<PlaylistItem, List<Song>> {
        val root = meting("server=netease&type=playlist&id=$id")
        val tracks = arr(root).mapNotNull { (it as? JsonObject)?.metingSongOf() }
        val base = titleOf(id)
        return base.copy(count = tracks.size) to tracks
    }

    suspend fun songUrl(id: Long): String? {
        cachedUrl(id)?.let { return it }
        // 合成 id 在本库接口里不存在：直接放弃，让 resolveUrl 去网易云搜同款，
        // 否则要为止打 3 个码率 × 每次 4 轮重试，画面就卡在「解析中」好几分钟
        if (isFakeId(id)) return null
        val src = idSource[id] ?: return null
        for (br in listOf("320", "192", "128")) {
            // 超时 / 被拒是整条链路的问题，换个码率只会再等一轮超时，直接放弃交给上层换源
            val root = try {
                gd(mapOf("types" to "url", "source" to src, "id" to id.toString(), "br" to br)) as? JsonObject
            } catch (e: Api.ApiException) {
                Log.w(TAG, "取流 $id 失败（$br）: ${e.message}")
                return null
            } ?: continue
            val url = root.str("url")
            if (url.isNotBlank()) {
                putUrl(id, url)
                return url
            }
        }
        return null
    }

    /**
     * 换源兜底：本库拿不到可播地址（没版权 / 该库取流接口已废）时，
     * 拿「歌名 + 歌手」回网易云搜同款——2026-12 实测只有网易云这条取流接口能出声。
     * 酷狗/QQ/酷我/咪咕 现在只剩“能搜到”，播放一律走这里换成网易云的同名曲。
     */
    suspend fun resolveUrl(song: Song): String? {
        songUrl(song.id)?.let { return it }
        val artist = song.artist.substringBefore(" / ").substringBefore("/").trim()
        val keyword = listOf(song.name, artist).filter { it.isNotBlank() }.joinToString(" ")
        if (keyword.isBlank()) return null
        val alt = runCatching { searchPrimary(keyword, 3, "netease") }.getOrDefault(emptyList())
        for (cand in alt) {
            songUrl(cand.id)?.let {
                Log.i(TAG, "「${song.name}」换源到网易云 id=${cand.id}")
                return it
            }
        }
        // 备用实例的取流接口 2026-12 起全线 404，不再多打一轮请求拖慢切歌
        return null
    }

    suspend fun lyric(id: Long): Pair<String, String> {
        // 合成 id 既查不到主接口也查不到备用实例，连请求都不用发
        if (isFakeId(id)) return "" to ""
        val src = idSource[id] ?: "netease"
        runCatching {
            val root = gd(mapOf("types" to "lyric", "source" to src, "id" to id.toString()))
                as? JsonObject ?: return@runCatching "" to ""
            root.str("lyric") to root.str("tlyric")
        }.getOrNull()?.let { (lyric, trans) ->
            if (lyric.isNotBlank()) return lyric to trans
        }
        // 备用实例的歌词接口 2026-12 起全线 404，不再留兜底请求
        return "" to ""
    }
}
