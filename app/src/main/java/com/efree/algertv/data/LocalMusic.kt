package com.efree.algertv.data

import android.content.Context
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object LocalMusic {
    /** 扫描 MediaStore 中的音频（含 U 盘、SD 卡），并按路径去重 */
    suspend fun scan(context: Context): List<LocalTrack> = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<String, LocalTrack>()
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
                    out[path] = LocalTrack(
                        id = c.getLong(0),
                        path = path,
                        title = c.getString(2) ?: File(path).nameWithoutExtension,
                        artist = c.getString(3) ?: "未知歌手",
                        album = c.getString(4).orEmpty(),
                        durationMs = c.getLong(5),
                    )
                }
            }
        }
        out.values.toList()
    }

    /** 已下载到本应用的目录 */
    fun downloadedDir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "Music").apply { mkdirs() }
}
