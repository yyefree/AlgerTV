package com.efree.algertv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import kotlin.random.Random

/**
 * 无歌词时的梦幻可视化：几条缓慢漂移的彩色波线 + 闪烁星点 + 中心脉动光晕，
 * 强度实时跟着当前歌曲的低 / 中 / 高频能量走（数据来自 [AudioLevels] 的同一份电平）。
 *
 * 绘制全部发生在 draw 阶段，状态变化只触发重绘、不触发重组，盒子上也不掉帧。
 */
@Composable
fun DreamWave(
    sessionId: Int,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    // 引用计数共享同一个 Visualizer；播放页底部频谱也在用，谁先谁后都没关系
    DisposableEffect(sessionId) {
        AudioLevels.acquire(sessionId)
        onDispose { AudioLevels.release() }
    }
    var time by remember { mutableFloatStateOf(0f) }
    // 固定种子的星点，避免每帧重新随机导致「闪成一片噪点」
    val stars = remember {
        List(28) {
            val r = Random(it * 7919 + 13)
            Triple(r.nextFloat(), r.nextFloat(), 0.35f + r.nextFloat() * 1.4f)
        }
    }
    val paths = remember { List(4) { Path() } }

    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = 0L
        var frame = 0
        while (true) {
            withFrameNanos { now ->
                frame++
                // 盒子只有 4×A55，这条曲线按 30 fps 推进就够顺滑，
                // 每帧都重绘会直接把主线程喂满（实测 60 fps 掉帧一半）
                if (frame % 2 == 0) {
                    if (last != 0L) {
                        // 用真实帧间隔推进，丢帧时曲线也不会瞬移
                        time += ((now - last) / 1_000_000_000f * 2f).coerceIn(0f, 0.12f)
                        if (time > 1000f) time = 0f
                    }
                }
                last = now
            }
        }
    }

    Canvas(modifier.fillMaxSize()) {
        val t = time
        val lv = AudioLevels.levels

        fun band(from: Int, to: Int): Float {
            var sum = 0f
            var n = 0
            for (i in from until to.coerceAtMost(lv.size)) {
                sum += lv[i]
                n++
            }
            return if (n > 0) (sum / n).coerceIn(0f, 1f) else 0f
        }

        val low = band(0, 9)
        val mid = band(9, 26)
        val high = band(26, lv.size)
        val energy = (low * 0.55f + mid * 0.30f + high * 0.15f).coerceIn(0f, 1f)

        // 背景：纯色两层（全屏径向渐变在 A55 上太贵，实测一帧就吃掉十几毫秒），
        // 亮度随能量整体提亮
        drawRect(Color(0xFF0A0C16))
        drawRect(Color(0xFF1B1836).copy(alpha = 0.30f + 0.40f * energy))

        // 中心光晕：低频重击时明显鼓一下
        val halo = minOf(size.width, size.height) * (0.26f + 0.10f * low)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF9A6BFF).copy(alpha = 0.16f + 0.22f * energy),
                    Color(0x00000000),
                ),
                center = Offset(size.width * 0.5f, size.height * 0.48f),
                radius = halo,
            ),
            radius = halo,
            center = Offset(size.width * 0.5f, size.height * 0.48f),
        )

        // 星点：高频越强越亮越大
        stars.forEachIndexed { i, s ->
            val twinkle = 0.5f + 0.5f * sin(t * s.third + i * 1.7f)
            val alpha = (0.06f + 0.55f * twinkle * (0.25f + 0.75f * high + 0.35f * energy)).coerceIn(0f, 1f)
            val radius = (0.8f + 2.2f * high) * (0.6f + 0.6f * twinkle) * density
            drawCircle(
                color = Color(0xFFE9E4FF).copy(alpha = alpha),
                radius = radius,
                center = Offset(s.first * size.width, s.second * size.height),
            )
        }

        // 四条波线：低频决定振幅，中频决定细节抖动，色相随时间缓慢漂移
        for (k in 0 until 4) {
            val baseY = size.height * (0.24f + k * 0.145f)
            val amp = size.height * (0.020f + 0.085f * low + 0.03f * mid) * (0.8f + 0.18f * k)
            val speed = 0.42f + k * 0.22f
            val freq = 1.2f + k * 0.62f
            // 色相在青→蓝紫→紫→品红之间缓慢来回摆，不要整圈转（转起来会整体变成一片绿/黄）
            val hue = (205f + k * 48f + 26f * sin(t * 0.07f + k * 0.9f) + 360f) % 360f
            val color = Color.hsv(hue, 0.60f, 1f)
            val stroke = (1.4f + 3.2f * low + 1.2f * mid) * density

            val path = paths[k]
            path.reset()
            val steps = 56
            for (s in 0..steps) {
                val u = s.toFloat() / steps
                val x = size.width * u
                val phase = t * speed + k * 1.9f
                val y = baseY +
                    sin(u * 6.28318f * freq + phase) * amp +
                    sin(u * 6.28318f * freq * 2.37f - phase * 1.55f) * amp * 0.42f +
                    sin(u * 6.28318f * freq * 0.51f + phase * 0.7f) * amp * 0.26f
                if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            // 纯色描边比每帧新建渐变 brush 便宜很多，视觉上差别看不出来
            drawPath(path = path, color = color.copy(alpha = 0.82f), style = Stroke(width = stroke))
        }

        // 底部一层镜像尾巴，做出「水面倒影」的柔光
        drawMirror(t, low, mid, paths[0])
    }
}

/** 最下方那条波线的柔光倒影，复用传入的 Path 免得每帧新建对象 */
private fun DrawScope.drawMirror(t: Float, low: Float, mid: Float, path: Path) {
    val amp = size.height * (0.012f + 0.05f * low)
    path.reset()
    val steps = 40
    val baseY = size.height * 0.92f
    for (s in 0..steps) {
        val u = s.toFloat() / steps
        val x = size.width * u
        val y = baseY + sin(u * 6.28318f * 1.6f + t * 0.5f) * amp +
            sin(u * 6.28318f * 3.1f - t * 0.8f) * amp * 0.5f
        if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(
        path = path,
        color = Color(0xFF6FD3FF).copy(alpha = 0.10f + 0.22f * low),
        style = Stroke(width = (1.0f + 2.0f * mid) * density),
    )
}
