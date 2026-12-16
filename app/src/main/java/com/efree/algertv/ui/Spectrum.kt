package com.efree.algertv.ui

import android.media.audiofx.Visualizer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 播放页频谱：挂到 ExoPlayer 的 audio session 上，用系统 Visualizer 取 FFT，
 * 画成对数分频的柱状频谱。没权限或设备不支持时只显示一条安静的底线，不崩也不装作有声音。
 *
 * 2.6.1 起电平算法改成「每根柱子各自的 dB 包络」：
 * 旧版用全局峰值做归一化，低频段的绝对幅度比高频段大两三个数量级，
 * 高频带全被压到最小值附近、8 位量化后连整数都一样，看起来就是一排同高的小短柱。
 */
@Composable
fun SpectrumBars(
    sessionId: Int,
    playing: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 48,
) {
    var levels by remember { mutableStateOf(FloatArray(barCount)) }
    var status by remember { mutableStateOf("等待音频会话") }
    val smoothing = 0.55f

    DisposableEffect(sessionId) {
        var vis: Visualizer? = null
        var lastLog = 0L
        // Visualizer 的回调跑在音频线程，Compose 的 snapshot state 只能在主线程写，
        // 否则会出现「频谱偶发卡住不动」甚至 snapshot 冲突。
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        // 每根柱子各自的包络峰值与谷值（dB），换歌、换段落都能自己跟上去
        val peak = FloatArray(barCount) { 0f }
        val floor = FloatArray(barCount) { 0f }
        if (sessionId > 0) {
            runCatching {
                val range = Visualizer.getCaptureSizeRange()
                val size = range[1].coerceAtMost(1024).coerceAtLeast(range[0])
                val v = Visualizer(sessionId)
                v.captureSize = size
                v.setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            visualizer: Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int,
                        ) = Unit

                        override fun onFftDataCapture(
                            visualizer: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int,
                        ) {
                            if (fft == null || fft.size < 8) return
                            val db = bandDb(fft, barCount)
                            if (DEBUG_SPECTRUM) {
                                val nowMs = System.currentTimeMillis()
                                if (nowMs - lastLog > 1000) {
                                    lastLog = nowMs
                                    android.util.Log.i(
                                        "AlgerTvSpectrumDb",
                                        db.joinToString(" ") { String.format("%.1f", it) },
                                    )
                                }
                            }
                            val old = levels
                            val next = FloatArray(barCount)
                            for (i in 0 until barCount) {
                                val cur = db[i]
                                // 每根柱子各自跟自己的最高点与最低点（dB 包络）
                                peak[i] = if (cur > peak[i]) cur else (peak[i] - 0.40f).coerceAtLeast(0f)
                                floor[i] = if (cur < floor[i]) cur else (floor[i] + 0.12f).coerceAtMost(peak[i])
                                val span = (peak[i] - floor[i]).coerceAtLeast(1.2f)
                                // 相对自身起伏（高频段信息量小，靠它撑起变化）
                                val rel = ((cur - floor[i]) / span).coerceIn(0f, 1f)
                                // 绝对电平（保证低频段本来就更壮，整体有形状）
                                val abs = ((cur - 4f) / 36f).coerceIn(0f, 1f)
                                // 该频带本身没有内容（8 位 FFT 在 6 kHz 以上常只剩 0~2 个量化单位）就别硬撑
                                val active = ((peak[i] - 5f) / 4f).coerceIn(0f, 1f)
                                // 低频段更看重「本来就更壮」的绝对电平，高频段更看重自身起伏，
                                // 否则 6 kHz 以上那点 1~2 dB 的差别会被低频压成一条直线
                                val hi = i.toFloat() / (barCount - 1).coerceAtLeast(1)
                                val wRel = 0.25f + 0.45f * hi
                                val mixed = ((1f - wRel) * abs + wRel * rel) * active
                                val target = sqrt(mixed)
                                next[i] = if (target > old[i]) {
                                    old[i] + (target - old[i]) * 0.80f
                                } else {
                                    old[i] + (target - old[i]) * smoothing
                                }
                            }
                            // 回到主线程再落到 Compose 状态（回调每秒 20 次左右，不必做合并）
                            main.post {
                                levels = next
                                status = "ok"
                            }
                        }
                    },
                    Visualizer.getMaxCaptureRate(),
                    false,
                    true,
                )
                v.enabled = true
                vis = v
                status = "已接入会话 $sessionId"
                android.util.Log.i("AlgerTvSpectrum", "attached session=$sessionId size=$size")
            }.onFailure { t ->
                runCatching { vis?.release() }
                vis = null
                status = "不可用：${t.javaClass.simpleName} ${t.message}"
                android.util.Log.e("AlgerTvSpectrum", "attach failed session=$sessionId", t)
            }
        } else {
            status = "音频会话为 0"
        }
        onDispose {
            main.removeCallbacksAndMessages(null)
            runCatching {
                vis?.enabled = false
                vis?.release()
            }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14FFFFFF)),
    ) {
        if (status != "ok") {
            androidx.compose.material3.Text(
                text = "频谱不可用（$status）",
                color = TextDim,
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            val gap = size.width * 0.012f
            val barWidth = (size.width - gap * (barCount - 1)) / barCount
            val radius = barWidth / 2f
            for (i in 0 until barCount) {
                val raw = if (playing) levels.getOrElse(i) { 0f } else 0f
                val level = raw.coerceIn(0f, 1f)
                val h = (size.height * (0.05f + level * 0.95f)).coerceAtMost(size.height)
                val x = i * (barWidth + gap)
                // 每根柱子一个色相：低频青 → 中频绿黄 → 高频紫粉
                val hue = 168f + 172f * (i.toFloat() / (barCount - 1))
                val base = Color.hsv(hue % 360f, 0.72f, 1f)
                val brush = Brush.verticalGradient(
                    colors = listOf(base, base.copy(alpha = 0.30f)),
                    startY = size.height - h,
                    endY = size.height,
                )
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(x, size.height - h),
                    size = Size(barWidth, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                )
            }
        }
    }
}

/** 打开后按 1 Hz 把各频带 dB 打到 logcat（调算法用，正式包关掉） */
private const val DEBUG_SPECTRUM = false

/**
 * 把 Visualizer 的 FFT 字节流压成 barCount 个频带，每个频带取平均幅度并转 dB。
 *
 * 三个关键点：
 * 1. 频带边界用「游标顺序切分」，每根柱子至少吃掉 1 个 bin、且互不重叠。
 *    旧版用 `pow()` 直接截断取整，低频端好几根柱子落到同一个 bin，读出来当然一模一样。
 * 2. 用频带内**平均**幅度而不是峰值：单个强 bin 会泄漏到相邻频带，峰值法会让一片柱子同高。
 * 3. 只用到 34% 的 bin（约 7.5 kHz）。盒子的 Visualizer 是 8 位输出，实测 6 kHz 以上
 *    平均幅度只剩 1~2 个量化单位，全在底噪里，画出来必然是一排同高的小短柱。
 */
private fun bandDb(fft: ByteArray, barCount: Int): FloatArray {
    val bins = fft.size / 2
    val out = FloatArray(barCount)
    if (bins < 8) return out
    // 丢掉 DC 与第一个超低频 bin（盒子上多数是直流偏置与盆架的隆隆声）
    val first = 2
    val top = (bins * 0.34f).roundToInt().coerceIn(first + barCount, bins)
    val usable = (top - first).toFloat()
    var cursor = first
    for (i in 0 until barCount) {
        val edge = first + usable * ((i + 1).toFloat() / barCount).pow(1.5f)
        var to = edge.roundToInt().coerceAtLeast(cursor + 1).coerceAtMost(top)
        if (to <= cursor) to = (cursor + 1).coerceAtMost(top)
        var sum = 0f
        var n = 0
        for (b in cursor until to) {
            // FFT 的实部/虚部是有符号 8 位（-128..127），不能按无符号读
            val re = fft[b * 2].toFloat()
            val im = fft[b * 2 + 1].toFloat()
            sum += hypot(re, im)
            n++
        }
        val avg = if (n > 0) sum / n else 0f
        out[i] = 20f * log10(avg + 1f) // 0 dB（1 个量化单位）…约 45 dB（满幅）
        cursor = to
        if (cursor >= top) {
            // 分到头的柱子共享最后一个频带值，避免越界
            val tail = out[i]
            for (k in i + 1 until barCount) out[k] = tail
            break
        }
    }
    return out
}
