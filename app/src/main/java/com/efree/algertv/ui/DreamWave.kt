package com.efree.algertv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.sin
import kotlin.random.Random

/**
 * 无歌词时的梦幻可视化：几条缓慢漂移的彩色波线 + 静态星点 + 柔光。
 *
 * 2.26.0 起**不再取音频电平**：它只是装饰动画，靠一条极慢的时间轴自己流动。
 * 这样既不占 Visualizer（系统对同一会话只允许挂一个，留给底部频谱柱用），
 * 也不需要每秒 20 次的 FFT 回调——整块画面只有 15 fps 的轻量重绘。
 */
@Composable
fun DreamWave(modifier: Modifier = Modifier) {
    var time by remember { mutableFloatStateOf(0f) }
    // 固定种子的星点，位置和大小不变，只有亮度缓慢起伏
    val stars = remember {
        List(18) {
            val r = Random(it * 7919 + 13)
            Triple(r.nextFloat(), r.nextFloat(), 0.35f + r.nextFloat() * 1.4f)
        }
    }
    val paths = remember { List(3) { Path() } }

    LaunchedEffect(Unit) {
        var last = 0L
        var frame = 0
        while (true) {
            withFrameNanos { now ->
                frame++
                // 线本来就走得慢，10 fps 看起来完全一致，重绘次数降到 1/6
                if (frame % 6 == 0) {
                    if (last != 0L) {
                        time += ((now - last) / 1_000_000_000f * 6f).coerceIn(0f, 0.35f)
                        if (time > 1000f) time = 0f
                    }
                }
                last = now
            }
        }
    }

    // 底色放在组合层（静态，不参与每帧重绘），Canvas 只画会动的东西
    Box(modifier.background(Color(0xFF0A0C16))) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time
            val w = size.width
            val h = size.height

            // 中心柔光：只有一小块用径向渐变（面积小，10 fps 下开销可以忽略），
            // 硬边纯色圆看起来像个盘子，不能用
            val breath = 0.5f + 0.5f * sin(t * 0.55f)
            val cx = w * 0.5f
            val cy = h * 0.46f
            val base = minOf(w, h)
            val haloR = base * (0.30f + 0.015f * breath)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF7A5BFF).copy(alpha = 0.22f),
                        Color(0xFF6A4FD8).copy(alpha = 0.10f),
                        Color(0x00000000),
                    ),
                    center = Offset(cx, cy),
                    radius = haloR,
                ),
                radius = haloR,
                center = Offset(cx, cy),
            )

            // 星点：位置固定，只有亮度在极慢地呼吸
            stars.forEachIndexed { i, s ->
                val twinkle = 0.5f + 0.5f * sin(t * s.third * 0.8f + i * 1.7f)
                drawCircle(
                    color = Color(0xFFE9E4FF).copy(alpha = 0.05f + 0.20f * twinkle),
                    radius = (0.6f + 1.0f * s.third) * density,
                    center = Offset(s.first * w, s.second * h),
                )
            }

            // 三条波线：色相在青紫品红之间缓慢来回摆，不整圈转
            for (k in 0 until 3) {
                val baseY = h * (0.30f + k * 0.19f)
                val amp = h * (0.075f + 0.018f * k)
                val speed = 0.30f + k * 0.14f
                val freq = 1.1f + k * 0.55f
                val hue = (208f + k * 62f + 22f * sin(t * 0.06f + k * 0.9f) + 360f) % 360f
                val color = Color.hsv(hue, 0.62f, 1f)

                val path = paths[k]
                path.reset()
                val steps = 44
                for (s in 0..steps) {
                    val u = s.toFloat() / steps
                    val x = w * u
                    val phase = t * speed + k * 1.9f
                    val y = baseY +
                        sin(u * 6.28318f * freq + phase) * amp +
                        sin(u * 6.28318f * freq * 2.37f - phase * 1.55f) * amp * 0.40f +
                        sin(u * 6.28318f * freq * 0.51f + phase * 0.7f) * amp * 0.24f
                    if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path = path, color = color.copy(alpha = 0.80f), style = Stroke(width = 2.4f * density))
            }

            // 底部柔光倒影，复用第一条线的 Path
            drawMirror(t, paths[0])
        }
    }
}

/** 最下方那条波线的柔光倒影，复用传入的 Path 免得每帧新建对象 */
private fun DrawScope.drawMirror(t: Float, path: Path) {
    val amp = size.height * 0.035f
    path.reset()
    val steps = 32
    val baseY = size.height * 0.92f
    for (s in 0..steps) {
        val u = s.toFloat() / steps
        val x = size.width * u
        val y = baseY + sin(u * 6.28318f * 1.6f + t * 0.5f) * amp +
            sin(u * 6.28318f * 3.1f - t * 0.8f) * amp * 0.5f
        if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path = path, color = Color(0xFF6FD3FF).copy(alpha = 0.14f), style = Stroke(width = 1.6f * density))
}
