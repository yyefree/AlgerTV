package com.efree.algertv.data

import com.efree.algertv.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resumeWithException

/** 一次 HTTP 响应的全部所需信息：状态码 + 正文 */
internal class HttpReply(val code: Int, val body: String) {
    val isSuccessful: Boolean get() = code in 200..299
}

/**
 * 可取消的 OkHttp 调用。
 *
 * 原来三个音源对象都是 `newCall().execute()`（阻塞版）：外层 `withTimeoutOrNull(9s)`
 * 超时后协程确实被取消了，但这个 IO 线程还会继续趴在 socket 上读满 readTimeout / callTimeout
 * 才放手。切歌时连续几个源超时，线程池就被这些"已经没人要的请求"占满，
 * 后面真正要发的请求只能排队——表现就是越切越慢。
 *
 * 改成 enqueue：协程取消时直接 cancel 掉 Call，socket 立刻关掉。
 */
internal suspend fun Call.awaitReply(): HttpReply = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            val reply = try {
                // 正文必须在 use 块里读完：resp.body 是流，出了 use 就被关掉了
                response.use { HttpReply(it.code, it.body?.string().orEmpty()) }
            } catch (e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
                return
            }
            if (cont.isActive) cont.resumeWith(Result.success(reply))
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}

/** 音源请求统一带版本号，日志和对面都看得出是谁在打 */
internal val MUSIC_UA: String = "AlgerTV/${BuildConfig.VERSION_NAME}"
