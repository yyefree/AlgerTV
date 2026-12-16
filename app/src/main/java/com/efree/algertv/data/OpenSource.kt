package com.efree.algertv.data

import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** 国外免费音源：都免注册、免 API key，2026-12 实测可搜可取流 */
enum class OpenProvider(val label: String, val hint: String) {
    AUDIUS("Audius", "去中心化独立音乐库，免注册，搜到就能放"),
    CCMIXTER("ccMixter", "CC 授权的混音/器乐素材库，mp3 直链"),
    RADIO("网络电台", "全球公开电台流，点开即播，没有时长限制"),
}

/** 一条可播放的开放曲目/电台 */
data class OpenTrack(
    val id: String,
    val title: String,
    val subtitle: String,
    val provider: OpenProvider,
    val cover: String?,
    val durationMs: Long,
    /** 已知播放地址；电台和 Audius 都是现成的，档案馆点播前才解析 */
    val stream: String,
)

object OpenSource {
    private const val TAG = "AlgerTVOpen"
    private const val UA = "AlgerTV/2.12"
    private const val APP = "AlgerTV"

    private const val AUDIUS = "https://api.audius.co"
    private const val CCMIXTER = "https://ccmixter.org"
    private const val RADIO = "https://de1.api.radio-browser.info"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 和内置音源同样的处理：Android 9 的系统 TLS 栈只到 1.2，
     * 这几个站点都在 Cloudflare/CDN 后面，装上 Conscrypt 才谈得动 TLS 1.3。
     */
    private val tls: Pair<javax.net.ssl.SSLSocketFactory, javax.net.ssl.X509TrustManager>? = runCatching {
        if (Build.VERSION.SDK_INT >= 29) return@runCatching null
        val provider = org.conscrypt.Conscrypt.newProvider()
        java.security.Security.insertProviderAt(provider, 1)
        val tmFactory = javax.net.ssl.TrustManagerFactory
            .getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm())
        tmFactory.init(null as java.security.KeyStore?)
        val tm = tmFactory.trustManagers.filterIsInstance<javax.net.ssl.X509TrustManager>().first()
        val ctx = javax.net.ssl.SSLContext.getInstance("TLS", provider)
        ctx.init(null, arrayOf<javax.net.ssl.TrustManager>(tm), null)
        ctx.socketFactory to tm
    }.onFailure { Log.w(TAG, "Conscrypt 启用失败：${it.message}") }.getOrNull()

    private val client = OkHttpClient.Builder()
        .apply { tls?.let { (f, t) -> sslSocketFactory(f, t) } }
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private suspend fun get(url: String, tryCount: Int = 3): String = withContext(Dispatchers.IO) {
        var last: String = "未知错误"
        for (i in 1..tryCount) {
            // 4xx（除 429）是确定性拒绝：参数不对或接口不认，重试只会白等两轮
            var fatal = false
            try {
                client.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    if (r.isSuccessful && body.isNotBlank() && !body.startsWith("<")) return@withContext body
                    last = if (r.isSuccessful) "返回为空" else "HTTP ${r.code}"
                    fatal = !r.isSuccessful && r.code in 400..499 && r.code != 429
                }
            } catch (e: Exception) {
                last = e.message ?: e.javaClass.simpleName
            }
            if (fatal) break
            kotlinx.coroutines.delay(300L * i)
        }
        throw Api.ApiException(last)
    }

    private fun str(o: JsonObject?, key: String): String =
        (o?.get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // ---------------------------------------------------------------- Audius

    /** 搜曲目；关键词为空时给 trending，进去就有东西点 */
    suspend fun audius(keywords: String, limit: Int = 30): List<OpenTrack> {
        val url = if (keywords.isBlank()) {
            "$AUDIUS/v1/tracks/trending?app_name=$APP&limit=$limit"
        } else {
            "$AUDIUS/v1/tracks/search?query=${enc(keywords)}&app_name=$APP&limit=$limit"
        }
        val data = runCatching {
            (json.parseToJsonElement(get(url)).jsonObject["data"] as? JsonArray).orEmpty()
        }.getOrElse {
            Log.w(TAG, "Audius 搜索失败：${it.message}")
            return emptyList()
        }
        return data.mapNotNull { el ->
            val t = el as? JsonObject ?: return@mapNotNull null
            val artist = str(t["user"] as? JsonObject, "name").ifBlank { "Audius" }
            OpenTrack(
                id = str(t, "id"),
                title = str(t, "title").ifBlank { "未命名" },
                subtitle = artist,
                provider = OpenProvider.AUDIUS,
                cover = str(t["artwork"] as? JsonObject, "150x150").ifBlank { null },
                durationMs = ((t["duration"] as? JsonPrimitive)?.intOrNull ?: 0) * 1000L,
                stream = "$AUDIUS/v1/tracks/${str(t, "id")}/stream?app_name=$APP",
            )
        }
    }

    // -------------------------------------------------------------- ccMixter

    /**
     * ccMixter：CC 授权的混音/器乐素材库，公开 JSON 接口，免 key。
     * 注意它的直链有防盗链，播放时必须带 Referer（见 PlayerEngine 里的 ResolvingDataSource）。
     */
    suspend fun ccmixter(keywords: String, limit: Int = 40): List<OpenTrack> {
        val q = keywords.trim()
        val url = if (q.isBlank()) {
            "$CCMIXTER/api/query?f=json&tags=instrumental&limit=$limit&sort=rank"
        } else {
            "$CCMIXTER/api/query?f=json&search=${enc(q)}&limit=$limit&sort=rank"
        }
        val arr = runCatching {
            json.parseToJsonElement(get(url)) as? JsonArray
        }.getOrElse {
            Log.w(TAG, "ccMixter 搜索失败：${it.message}")
            return emptyList()
        }.orEmpty()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val mp3 = (o["files"] as? JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }
                .firstOrNull { str(it, "file_nicname").equals("mp3", true) }
                ?: return@mapNotNull null
            val stream = str(mp3, "download_url")
            if (stream.isBlank()) return@mapNotNull null
            val user = str(o, "user_name")
            val license = str(o, "license_name").ifBlank { "CC" }
            OpenTrack(
                id = stream,
                title = str(o, "upload_name").ifBlank { "未命名" },
                subtitle = listOf(user, license).filter { it.isNotBlank() }.joinToString(" · "),
                provider = OpenProvider.CCMIXTER,
                cover = null,
                durationMs = parseLength(str(mp3["file_format_info"] as? JsonObject, "ps")),
                stream = stream,
            )
        }
    }

    /** ccMixter 的时长是 "mm:ss" */
    private fun parseLength(s: String): Long {
        if (s.isBlank()) return 0
        val parts = s.split(":").mapNotNull { it.toDoubleOrNull() }
        return when (parts.size) {
            1 -> (parts[0] * 1000).toLong()
            2 -> ((parts[0] * 60 + parts[1]) * 1000).toLong()
            3 -> ((parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000).toLong()
            else -> 0
        }
    }

    // ---------------------------------------------------------------- 电台

    suspend fun radio(keywords: String, limit: Int = 40): List<OpenTrack> {
        val url = if (keywords.isBlank()) {
            "$RADIO/json/stations/topvote/$limit?hidebroken=true"
        } else {
            "$RADIO/json/stations/search?name=${enc(keywords)}&limit=$limit" +
                "&order=votes&reverse=true&hidebroken=true&codec=MP3"
        }
        val arr = runCatching {
            json.parseToJsonElement(get(url)) as? JsonArray
        }.getOrElse {
            Log.w(TAG, "电台搜索失败：${it.message}")
            return emptyList()
        }.orEmpty()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val stream = str(o, "url_resolved").ifBlank { str(o, "url") }
            if (stream.isBlank()) return@mapNotNull null
            val tags = str(o, "tags").split(",").map { it.trim() }.filter { it.isNotBlank() }.take(3)
            OpenTrack(
                id = str(o, "stationuuid"),
                title = str(o, "name").trim().ifBlank { "未命名电台" },
                subtitle = listOf(str(o, "country"), tags.joinToString(" / "))
                    .filter { it.isNotBlank() }.joinToString(" · "),
                provider = OpenProvider.RADIO,
                cover = str(o, "favicon").ifBlank { null },
                durationMs = 0,
                stream = stream,
            )
        }
    }

    suspend fun search(provider: OpenProvider, keywords: String): List<OpenTrack> = when (provider) {
        OpenProvider.AUDIUS -> audius(keywords)
        OpenProvider.CCMIXTER -> ccmixter(keywords)
        OpenProvider.RADIO -> radio(keywords)
    }
}
