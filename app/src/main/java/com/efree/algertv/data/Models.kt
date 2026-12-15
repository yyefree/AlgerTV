package com.efree.algertv.data

data class Song(
    val id: Long,
    val name: String,
    val artist: String,
    val album: String,
    val cover: String?,
    val durationMs: Long,
)

data class PlaylistItem(
    val id: Long,
    val name: String,
    val cover: String?,
    val desc: String = "",
    val count: Int = 0,
    val playCountText: String = "",
)

data class MvItem(
    val id: Long,
    val name: String,
    val cover: String?,
    val artist: String,
)

data class LocalTrack(
    val id: Long,
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
)

@kotlinx.serialization.Serializable
data class DownloadRecord(
    val id: Long,
    val name: String,
    val artist: String,
    val filePath: String,
    val time: Long,
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
)
