package com.efree.algertv.ui

import android.media.audiofx.Visualizer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import kotlin.math.ln
import kotlin.math.pow

/**
 * 播放页频谱：直接挂到 ExoPlayer 的 audio session 上，
 * 用系统 Visualizer 拿 FFT，画成对数列的柱状频谱。
 * 没权限或设备不支持时就是一条安静的底线，不会崩也不会装作有声音。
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
        var gmax = 0f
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
                            if (fft == null || fft.size < 4) return
                            val raw = toBars(fft, barCount)
                            // 自动增益：跟随当前曲目电平，换歌或换音源都不用手调
                            var frameMax = 0f
                            for (v in raw) if (v > frameMax) frameMax = v
                            gmax = if (frameMax > gmax) frameMax else gmax * 0.985f
                            val scale = 1f / gmax.coerceAtLeast(10f)
                            val old = levels
                            val next = FloatArray(barCount)
                            for (i in 0 until barCount) {
                                val lv = (raw[i] * scale).coerceIn(0f, 1f)
                                val target = kotlin.math.sqrt(lv)
                                next[i] = if (target > old[i]) {
                                    old[i] + (target - old[i]) * 0.75f
                                } else {
                                    old[i] + (target - old[i]) * smoothing
                                }
                            }
                            levels = next
                            status = "ok"
                        }
                    },
                    Visualizer.getMaxCaptureRate() / 2,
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

/** 把 Visualizer 的 FFT 字节流按对数分布压成 barCount 根柱子，取值 0..1 */
private fun toBars(fft: ByteArray, barCount: Int): FloatArray {
    val bins = fft.size / 2
    val out = FloatArray(barCount)
    if (bins < 4) return out
    val minBin = 1.0
    val maxBin = bins.toDouble()
    for (i in 0 until barCount) {
        val from = (minBin * (maxBin / minBin).pow(i.toDouble() / barCount)).toInt().coerceIn(1, bins - 1)
        val to = (minBin * (maxBin / minBin).pow((i + 1).toDouble() / barCount)).toInt().coerceIn(from + 1, bins)
        var peak = 0f
        for (b in from until to) {
            // FFT 的实部/虚部是有符号 8 位（-128..127），不能按无符号读
            val re = fft[b * 2].toFloat()
            val im = fft[b * 2 + 1].toFloat()
            val mag = hypot(re, im)
            if (mag > peak) peak = mag
        }
        out[i] = peak
    }
    return out
}
