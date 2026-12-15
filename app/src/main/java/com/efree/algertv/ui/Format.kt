package com.efree.algertv.ui

fun fmtDuration(ms: Long): String {
    if (ms <= 0) return "--:--"
    val totalSec = ms / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return if (min >= 60) {
        val h = min / 60
        String.format("%d:%02d:%02d", h, min % 60, sec)
    } else {
        String.format("%02d:%02d", min, sec)
    }
}

fun fmtProgress(position: Long, duration: Long): String =
    "${fmtDuration(position)} / ${fmtDuration(duration)}"
