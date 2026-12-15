package com.efree.algertv.data

import android.content.Context
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 本地扫描结果：可播放曲目 + 被判为短音频（语音录音/提示音）而隐藏的条数 */
data class LocalScan(
    val tracks: List<LocalTrack>,
    val hiddenShort: Int = 0,
)

object LocalMusic {
    /** 短于该时长的音频视为语音片段/提示音，不进本地歌单 */
    const val MIN_DURATION_MS = 60_000L

    /** 时长读不出来时按体积兜底：小于该体积的当录制残渣 */
    private const val MIN_SIZE_BYTES = 2L * 1024 * 1024

    /** 扫描 MediaStore 中的音频（含 U 盘、SD 卡），按路径去重，并挡掉语音短片段 */
    suspend fun scanDetailed(context: Context): LocalScan = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<String, LocalTrack>()
        var hidden = 0
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.TITLE} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val path = c.getString(1) ?: continue
                    if (!File(path).exists()) continue
                    val duration = c.getLong(5)
                    val size = File(path).length()
                    // 语音录音、系统提示音等短片段不是歌，直接挡掉；
                    // 时长解析不出来（0）且体积很小的，也属于录制残渣
                    val junk = (duration in 1 until MIN_DURATION_MS) ||
                        (duration <= 0 && size < MIN_SIZE_BYTES)
                    if (junk) {
                        hidden++
                        continue
                    }
                    out[path] = LocalTrack(
                        id = c.getLong(0),
                        path = path,
                        title = c.getString(2) ?: File(path).nameWithoutExtension,
                        artist = c.getString(3) ?: "未知歌手",
                        album = c.getString(4).orEmpty(),
                        durationMs = duration,
                    )
                }
            }
        }
        LocalScan(out.values.toList(), hidden)
    }

    /** 已下载到本应用的目录 */
    fun downloadedDir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "Music").apply { mkdirs() }
}
