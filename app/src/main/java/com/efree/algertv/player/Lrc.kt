package com.efree.algertv.player

import com.efree.algertv.data.LyricLine

object Lrc {
    private val timeTag = Regex("\\[(\\d{1,2}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")

    fun parse(lrc: String): List<LyricLine> {
        if (lrc.isBlank()) return emptyList()
        val out = ArrayList<LyricLine>()
        lrc.lineSequence().forEach { line ->
            val matches = timeTag.findAll(line).toList()
            if (matches.isEmpty()) return@forEach
            val text = line.substring(matches.last().range.last + 1).trim()
            // 有时间戳但没文字的「空行」不当作歌词：它会让播放页多出一堆 ♪ 占位，
            // 也会把「当前句」定位卡在一个什么都不显示的空行上
            if (text.isEmpty()) return@forEach
            matches.forEach { m ->
                val min = m.groupValues[1].toLongOrNull() ?: return@forEach
                val sec = m.groupValues[2].toLongOrNull() ?: return@forEach
                val msRaw = m.groupValues[3]
                val ms = when (msRaw.length) {
                    0 -> 0L
                    1 -> msRaw.toLong() * 100
                    2 -> msRaw.toLong() * 10
                    else -> msRaw.toLong()
                }
                out.add(LyricLine((min * 60 + sec) * 1000 + ms, text))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /** 把翻译歌词按时间对齐合并成 "原文\\n翻译" */
    fun merge(origin: List<LyricLine>, translation: List<LyricLine>): List<LyricLine> {
        if (translation.isEmpty()) return origin
        val map = translation.associateBy { it.timeMs }
        return origin.map { line ->
            val t = map[line.timeMs]?.text
            if (!t.isNullOrBlank() && t != line.text) line.copy(text = line.text + "\n" + t) else line
        }
    }
}
