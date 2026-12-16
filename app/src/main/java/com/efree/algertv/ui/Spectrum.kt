package com.efree.algertv.ui

import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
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
 * 频谱电平的唯一来源，只给底部频谱柱用。
 *
 * 系统对同一个 audio session 只允许挂一个 Visualizer，第二个实例会直接失败，
 * 所以这里做成单例 + 引用计数：谁要用谁 acquire，不用了就 release。
 * 播放页的梦幻曲线是纯装饰动画，不读这里的数据（2.26.0 起）。
 */
object AudioLevels {
    const val BAR_COUNT = 48

    private val _levels = mutableStateOf(FloatArray(BAR_COUNT))
    private val _status = mutableStateOf("等待音频会话")

    /** 各频带电平，0..1，低频在前 */
    val levels: FloatArray get() = _levels.value
    val status: String get() = _status.value

    // Visualizer 的回调跑在音频线程，Compose 的 snapshot state 只能在主线程写，
    // 否则会出现「频谱偶发卡住不动」甚至 snapshot 冲突。
    private val main = Handler(Looper.getMainLooper())
    private var vis: Visualizer? = null
    private var session = 0
    private var refs = 0
    private val peak = FloatArray(BAR_COUNT)
    private val floor = FloatArray(BAR_COUNT)

    @Synchronized
    fun acquire(sessionId: Int) {
        refs++
        if (sessionId <= 0) {
            _status.value = "音频会话为 0"
            return
        }
        if (vis != null && session == sessionId) return
        releaseVisualizer()
        attach(sessionId)
    }

    @Synchronized
    fun release() {
        refs--
        if (refs <= 0) {
            refs = 0
            releaseVisualizer()
        }
    }

    private fun releaseVisualizer() {
        runCatching {
            vis?.enabled = false
            vis?.release()
        }
        vis = null
        session = 0
        for (i in 0 until BAR_COUNT) {
            peak[i] = 0f
            floor[i] = 0f
        }
        // 电平也一起清掉：不然换歌/重进播放页时，新会话收到第一帧之前
        // 界面会把上一首的柱高再画一遍（看着像卡住了）
        _levels.value = FloatArray(BAR_COUNT)
    }

    private fun attach(sessionId: Int) {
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
                        val db = bandDb(fft, BAR_COUNT)
                        if (DEBUG_SPECTRUM) {
                            android.util.Log.i(
                                "AlgerTvSpectrumDb",
                                db.joinToString(" ") { String.format("%.1f", it) },
                            )
                        }
                        val old = _levels.value
                        val next = FloatArray(BAR_COUNT)
                        for (i in 0 until BAR_COUNT) {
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
                            // 低频段更看重「本来就更壮」的绝对电平，高频段更看重自身起伏
                            val hi = i.toFloat() / (BAR_COUNT - 1).coerceAtLeast(1)
                            val wRel = 0.25f + 0.45f * hi
                            val mixed = ((1f - wRel) * abs + wRel * rel) * active
                            val target = sqrt(mixed)
                            next[i] = if (target > old[i]) {
                                old[i] + (target - old[i]) * 0.80f
                            } else {
                                old[i] + (target - old[i]) * 0.55f
                            }
                        }
                        // 回到主线程再落到 Compose 状态（回调每秒 20 次左右，不必做合并）
                        main.post {
                            _levels.value = next
                            _status.value = "ok"
                        }
                    }
                },
                // 采样率取满速的一半（约 10 Hz）：柱子高度照样跟得上，
                // 播放页每秒的重绘次数却能少一半——盒子只有 4×A55
                (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(1),
                false,
                true,
            )
            v.enabled = true
            vis = v
            session = sessionId
            // 这里必须直接落 "ok"：原来写的是「已接入会话 $sessionId」，
            // 而界面判的是 `status != "ok"` 就显示「频谱不可用」——
            // 接得好好的，却要在第一帧数据到达前闪一句「不可用（已接入会话 512）」
            _status.value = "ok"
            android.util.Log.i("AlgerTvSpectrum", "attached session=$sessionId size=$size")
        }.onFailure { t ->
            runCatching { vis?.release() }
            vis = null
            session = 0
            _status.value = "不可用：${t.javaClass.simpleName} ${t.message}"
            android.util.Log.e("AlgerTvSpectrum", "attach failed session=$sessionId", t)
        }
    }
}

/**
 * 播放页底部频谱：把 [AudioLevels] 的电平画成对数分频的柱状频谱。
 * 没权限或设备不支持时只显示一条安静的底线，不崩也不装作有声音。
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
    barCount: Int = AudioLevels.BAR_COUNT,
) {
    DisposableEffect(sessionId) {
        AudioLevels.acquire(sessionId)
        onDispose { AudioLevels.release() }
    }
    val levels = AudioLevels.levels
    val status = AudioLevels.status

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14FFFFFF)),
    ) {
        if (status != "ok") {
            Text(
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
                    cornerRadius = CornerRadius(radius, radius),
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
