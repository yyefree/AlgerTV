package com.efree.algertv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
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

    /** 下载并保存，返回保存后的记录 */
    suspend fun download(context: Context, song: Song, onProgress: (Int) -> Unit = {}): Result<DownloadRecord> =
        withContext(Dispatchers.IO) {
            var target: File? = null
            runCatching {
                val url = Api.songUrlFor(song) ?: error("拿不到播放地址，无法下载")
                val safeName = (song.artist + " - " + song.name)
                    .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    .take(80)
                val ext = url.substringBefore('?').substringAfterLast('.', "mp3").let {
                    if (it.length in 2..4) it else "mp3"
                }
                val dir = LocalMusic.downloadedDir(context)
                val file = File(dir, "$safeName.$ext")
                // 先写 .part，成功后再改名覆盖。直接写目标文件的话，这次失败会把上一版好文件删掉
                val part = File(dir, "$safeName.$ext.part")
                target = part
                client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    // 不校验状态码的话，403/404 返回的 HTML 错误页会被当成 mp3 存下来
                    if (!resp.isSuccessful) error("下载失败：HTTP ${resp.code}")
                    val body = resp.body ?: error("下载失败：响应为空")
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        part.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var read: Long = 0
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                read += n
                                if (total > 0) onProgress(((read * 100) / total).toInt())
                            }
                        }
                    }
                }
                if (part.length() <= 0L) error("下载失败：文件为空")
                if (file.exists()) file.delete()
                if (!part.renameTo(file)) error("下载失败：写入存储失败")
                target = null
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
