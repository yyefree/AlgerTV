package com.efree.algertv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object Downloads {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun list(): List<DownloadRecord> = runCatching {
        json.decodeFromString(ListSerializer(DownloadRecord.serializer()), Settings.downloadsJson)
    }.getOrDefault(emptyList())

    private fun save(records: List<DownloadRecord>) {
        Settings.downloadsJson = json.encodeToString(ListSerializer(DownloadRecord.serializer()), records)
    }

    /**
     * 正在下载的歌曲 id。
     * .part 文件名是按「歌手 - 歌名」定的，同一首连点两次（退出播放页再进来，按钮又变回「⬇ 下载」）
     * 会变成两个线程同时往同一个 .part 里写，最后 rename 出去的是谁写的一半就说不准了。
     */
    private val inFlight = ConcurrentHashMap.newKeySet<Long>()

    /** 下载并保存，返回保存后的记录 */
    suspend fun download(context: Context, song: Song, onProgress: (Int) -> Unit = {}): Result<DownloadRecord> =
        withContext(Dispatchers.IO) {
            if (!inFlight.add(song.id)) return@withContext Result.failure(IllegalStateException("这首正在下载中"))
            try {
                downloadInner(context, song, onProgress)
            } finally {
                inFlight.remove(song.id)
            }
        }

    private suspend fun downloadInner(context: Context, song: Song, onProgress: (Int) -> Unit): Result<DownloadRecord> {
        var target: File? = null
        return runCatching {
            val url = Api.songUrlFor(song) ?: error("拿不到播放地址，无法下载")
            val safeName = (song.artist + " - " + song.name)
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .take(80)
            val ext = url.substringBefore('?').substringAfterLast('.', "mp3").let {
                if (it.length in 2..4) it else "mp3"
            }
            val dir = LocalMusic.downloadedDir(context)
            var file = File(dir, "$safeName.$ext")
            // 同歌手同歌名但其实是另一个版本（live / remix / 不同专辑）时别互相覆盖
            if (file.exists() && list().none { it.filePath == file.absolutePath && it.id == song.id }) {
                file = File(dir, "$safeName-${song.id}.$ext")
            }
            // 先写 .part，成功后再改名覆盖。直接写目标文件的话，这次失败会把上一版好文件删掉
            val part = File(dir, "$safeName.$ext.part")
            target = part
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                // 不校验状态码的话，403/404 返回的 HTML 错误页会被当成 mp3 存下来
                if (!resp.isSuccessful) error("下载失败：HTTP ${resp.code}")
                val body = resp.body ?: error("下载失败：响应为空")
                val total = body.contentLength()
                // 只在整数百分比变化时回调：64 KB 一块地报进度，一首 10 MB 就是 160 次，
                // 每次都要跨线程投递再触发一次重组，界面上一半的帧都花在重刷同一个「下载中 37%」上
                var lastPct = -1
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var read: Long = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            read += n
                            if (total > 0) {
                                val pct = ((read * 100) / total).toInt()
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
            }
            if (part.length() <= 0L) error("下载失败：文件为空")
            // 覆盖时先把旧的挪开：万一 rename 失败，好版本还能回滚，
            // 不能像以前那样先 delete 再 rename——rename 失败就两头空
            val old = if (file.exists()) {
                val bak = File(dir, "old-${System.nanoTime()}.tmp")
                if (file.renameTo(bak)) bak else null
            } else null
            if (!part.renameTo(file)) {
                old?.renameTo(file)
                error("下载失败：写入存储失败")
            }
            old?.delete()
            target = null
            onProgress(100)
            val record = DownloadRecord(
                id = song.id,
                name = song.name,
                artist = song.artist,
                filePath = file.absolutePath,
                time = System.currentTimeMillis(),
            )
            val records = list().filterNot { it.filePath == record.filePath } + record
            save(records)
            record
        }.onFailure {
            // 失败时清掉写了一半的文件，免得本地页里出现放不出声的坏条目
            runCatching { target?.takeIf { f -> f.exists() }?.delete() }
        }
    }

    fun remove(record: DownloadRecord) {
        runCatching { File(record.filePath).delete() }
        save(list().filterNot { it.filePath == record.filePath })
    }
}
