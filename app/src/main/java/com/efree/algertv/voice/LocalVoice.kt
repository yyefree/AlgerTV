package com.efree.algertv.voice

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * 本地语音点播：不经过小智、不依赖任何账号或云端服务。
 *
 * 取流：遥控器蓝色话筒键 → BLE → 音频 HAL 解码 → com.android.cmremote
 *      → UDP 127.0.0.1:50860（16 kHz / 16 bit / 单声道 PCM）→ 这里
 *
 * 识别：sherpa-onnx 流式 Zipformer 中文模型（assets/sherpa-cn-14m，首次启动解压到私有目录）。
 * 边收边解码，松手即出结果；结果交给 VoiceCommands，与外部广播走同一条点播管线。
 *
 * 注意：HAL 侧必须先拿到有效的遥控器句柄，否则本机收不到任何音频帧。
 * 盒子上表现为「按键有反应但一直 0 帧」，处理办法是先重启蓝牙等 hidraw 重连、
 * 再重启 audioserver（顺序不能反）。
 */
object LocalVoice {

    private const val TAG = "AlgerTVVoice"
    private const val PORT = 50860
    private const val SAMPLE_RATE = 16000
    private const val ASSET_DIR = "sherpa-cn-14m"
    private const val MODEL_DIR = "sherpa-cn-14m"

    /**
     * cmremote 只在「按住话筒键」期间推流，松手即断流。
     * 所以直接用断流时长断句，比能量 VAD 可靠得多：说话中间的停顿不会被切碎。
     */
    private const val GAP_MS = 700L
    private const val MAX_MS = 15000L
    private const val MIN_MS = 300L
    private const val RECV_TIMEOUT_MS = 200

    /** 临时结果多久刷一次给浮层 */
    private const val PARTIAL_MS = 200L

    /** 队列里的两种控制标记 */
    private val START = ByteArray(1)
    private val END = ByteArray(0)

    private val queue = LinkedBlockingQueue<ByteArray>(16384)

    @Volatile private var recognizer: OnlineRecognizer? = null
    private var socket: DatagramSocket? = null
    private var worker: Thread? = null
    private var decoder: Thread? = null

    fun start(ctx: Context) {
        if (worker != null) return
        val app = ctx.applicationContext
        worker = thread(name = "algertv-voice", isDaemon = true) { receiveLoop(app) }
        if (decoder == null) {
            decoder = thread(name = "algertv-voice-asr", isDaemon = true) { decoderLoop(app) }
        }
        loadModel(app)
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        worker = null
    }

    /** 模型是否已可用（设置页/调试用） */
    fun ready(): Boolean = recognizer != null

    private fun loadModel(app: Context) {
        if (recognizer != null) return
        thread(name = "algertv-voice-model", isDaemon = true) {
            try {
                val dir = ensureModel(app) ?: return@thread
                val hotwords = File(dir, "hotwords.txt")
                val hasHot = hotwords.length() > 0
                val config = OnlineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = OnlineModelConfig(
                        transducer = OnlineTransducerModelConfig(
                            encoder = "$dir/encoder-epoch-99-avg-1.int8.onnx",
                            decoder = "$dir/decoder-epoch-99-avg-1.int8.onnx",
                            joiner = "$dir/joiner-epoch-99-avg-1.int8.onnx",
                        ),
                        tokens = "$dir/tokens.txt",
                        numThreads = 2,
                        modelType = "zipformer",
                        // 中文单字模型必须显式声明 cjkchar，否则热词编码直接 abort
                        modelingUnit = "cjkchar",
                    ),
                    // 热词 + beam 搜索：实测把「陈一训/下一手」这类错误压掉一大半
                    decodingMethod = if (hasHot) "modified_beam_search" else "greedy_search",
                    maxActivePaths = 4,
                    hotwordsFile = if (hasHot) hotwords.absolutePath else "",
                    hotwordsScore = if (hasHot) 2.5f else 1.5f,
                    enableEndpoint = false,
                )
                val t0 = System.currentTimeMillis()
                recognizer = OnlineRecognizer(config = config)
                Log.i(TAG, "本地识别模型就绪（${System.currentTimeMillis() - t0}ms，热词${if (hasHot) "已加载" else "缺失"}）")
            } catch (t: Throwable) {
                Log.e(TAG, "本地识别模型加载失败：${t.message}", t)
            }
        }
    }

    /** 首次把 assets 里的模型落到私有目录，sherpa 只认真实路径 */
    private fun ensureModel(app: Context): String? {
        val dir = File(app.filesDir, MODEL_DIR)
        val tokens = File(dir, "tokens.txt")
        val encoder = File(dir, "encoder-epoch-99-avg-1.int8.onnx")
        if (tokens.length() > 0 && encoder.length() > 0) {
            // 老版本解包过的目录里没有热词表，单独补一次
            ensureAssetFile(app, dir, "hotwords.txt")
            return dir.absolutePath
        }
        val t0 = System.currentTimeMillis()
        dir.mkdirs()
        val names = app.assets.list(ASSET_DIR) ?: return null
        if (names.isEmpty()) {
            Log.e(TAG, "assets/$ASSET_DIR 为空，模型没打进包里")
            return null
        }
        names.forEach { name ->
            app.assets.open("$ASSET_DIR/$name").use { input ->
                File(dir, name).outputStream().use { output -> input.copyTo(output) }
            }
        }
        Log.i(TAG, "识别模型解包完成（${System.currentTimeMillis() - t0}ms，${names.size} 个文件）")
        return dir.absolutePath
    }

    /** 把 assets 里指定的小文件同步到模型目录：内容变了就覆盖（热词表会随版本更新） */
    private fun ensureAssetFile(app: Context, dir: File, name: String) {
        runCatching {
            val data = app.assets.open("$ASSET_DIR/$name").use { it.readBytes() }
            val target = File(dir, name)
            if (target.length() == data.size.toLong()) return
            target.writeBytes(data)
            Log.i(TAG, "同步 $name（${data.size} 字节）")
        }.onFailure { Log.w(TAG, "同步 $name 失败：${it.message}") }
    }

    /** 只负责收包：第一个包开一段，断流即收尾，全程不碰解码，免得拖慢接收 */
    private fun receiveLoop(app: Context) {
        val s = try {
            DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress("127.0.0.1", PORT))
                soTimeout = RECV_TIMEOUT_MS
                receiveBufferSize = 512 * 1024
            }
        } catch (t: Throwable) {
            // 端口被别的语音助手抢占时只记一条，不反复刷屏
            Log.w(TAG, "语音流端口 $PORT 绑定失败：${t.message}")
            worker = null
            return
        }
        socket = s
        Log.i(TAG, "语音流已监听 127.0.0.1:$PORT")

        val buf = ByteArray(8192)
        var active = false
        var startAt = 0L
        var lastAt = 0L
        var bytes = 0
        val capture = java.io.ByteArrayOutputStream(512 * 1024)

        while (true) {
            val packet = DatagramPacket(buf, buf.size)
            val got = try {
                s.receive(packet)
                true
            } catch (_: java.net.SocketTimeoutException) {
                false
            } catch (t: Throwable) {
                Log.i(TAG, "语音流收包结束：${t.message}")
                break
            }

            val now = System.currentTimeMillis()
            if (got && packet.length > 0) {
                if (!active) {
                    active = true
                    startAt = now
                    bytes = 0
                    capture.reset()
                    queue.offer(START)
                }
                queue.offer(packet.data.copyOf(packet.length))
                if (capture.size() < 16 * 1024 * 1024) capture.write(packet.data, 0, packet.length)
                bytes += packet.length
                lastAt = now
            }

            if (!active) continue

            val total = now - startAt
            if (now - lastAt >= GAP_MS || total >= MAX_MS) {
                active = false
                Log.i(TAG, "一句话结束：${total}ms / $bytes 字节，交给解码线程")
                dumpCapture(app, capture.toByteArray(), bytes, total)
                queue.offer(END)
            }
        }
        runCatching { s.close() }
    }

    /**
     * 存下这一句的原始 PCM（16k/16bit/单声道），并打一行统计。
     *
     * 识别不准的时候，先把「模型听得到什么」拿到手：采样率对不对、音量是不是太小、
     * 有没有被断成半句，光看识别结果文本是查不出来的。
     * 只留最近 5 条，免得悄悄把存储吃满。
     */
    private fun dumpCapture(app: Context, data: ByteArray, bytes: Int, ms: Long) {
        if (data.isEmpty()) return
        runCatching {
            var peak = 0
            var sum = 0.0
            var i = 0
            while (i + 1 < data.size) {
                val v = ((data[i].toInt() and 0xFF) or (data[i + 1].toInt() shl 8)).toShort().toInt()
                val a = kotlin.math.abs(v)
                if (a > peak) peak = a
                sum += v.toDouble() * v
                i += 2
            }
            val rms = kotlin.math.sqrt(sum / (data.size / 2).coerceAtLeast(1))
            val dir = File(app.getExternalFilesDir(null), "voice-capture").apply { mkdirs() }
            val f = File(dir, "cap-${System.currentTimeMillis()}.raw")
            f.writeBytes(data)
            Log.i(
                TAG,
                "语音样本：${data.size / 32}ms 峰值 $peak RMS ${rms.toInt()} " +
                    "（按 16k 计 ${data.size / 32}ms，按 8k 计 ${data.size / 16}ms）-> ${f.absolutePath}",
            )
            dir.listFiles()?.sortedBy { it.lastModified() }?.dropLast(5)?.forEach { it.delete() }
        }.onFailure { Log.w(TAG, "样本落盘失败：${it.message}") }
    }

    /** 常驻解码线程：边收边解，松手后只取一次结果 */
    private fun decoderLoop(app: Context) {
        var stream: OnlineStream? = null
        var bytes = 0
        var decodeMs = 0L
        var speaking = false
        var lastPartialAt = 0L
        var lastPartial = ""
        var peakEnv = 0.05f

        while (true) {
            val item = try {
                queue.take()
            } catch (t: Throwable) {
                break
            }

            if (item === START) {
                speaking = true
                bytes = 0
                decodeMs = 0L
                lastPartialAt = 0L
                lastPartial = ""
                peakEnv = 0.05f
                VoiceAssistant.begin()
                val r = recognizer
                if (r != null) {
                    var st = stream
                    if (st == null) {
                        st = r.createStream()
                        stream = st
                    }
                    runCatching { r.reset(st) }
                }
                continue
            }

            if (item === END) {
                speaking = false
                val r = recognizer
                val s = stream
                var text = ""
                if (r != null && s != null && bytes > 0) {
                    val t0 = System.currentTimeMillis()
                    text = runCatching { r.getResult(s).text.trim() }.getOrDefault("")
                    val cost = System.currentTimeMillis() - t0
                    Log.i(
                        TAG,
                        "本地识别（解码 ${decodeMs}ms + 收尾 ${cost}ms，音频 ${bytes / 32}ms）：$text",
                    )
                    runCatching { r.reset(s) }
                }
                // 空结果也要收尾：浮层要摆出「没听清」再自己淡出，
                // 否则会一直停在「正在聆听…」
                VoiceAssistant.onRecognized(app, text)
                bytes = 0
                continue
            }

            if (!speaking) continue
            val r = recognizer
            val s = stream
            if (r == null || s == null) {
                // 模型还没就绪，这段直接丢掉，避免队列越积越多
                bytes = 0
                continue
            }
            val t0 = System.currentTimeMillis()
            val samples = FloatArray(item.size / 2) { i ->
                (((item[i * 2].toInt() and 0xFF) or (item[i * 2 + 1].toInt() shl 8)).toShort()) / 32768.0f
            }
            // 音量归一：遥控器远场拾音出来的波形很扁，特征吃不到能量就掉字。
            // 按滑动峰值补回来，最多补 8 倍，补过头会把底噪一起放大，所以不无限补。
            var peak = 0f
            for (v in samples) {
                val a = if (v < 0f) -v else v
                if (a > peak) peak = a
            }
            peakEnv = if (peak > peakEnv * 0.98f) peak else peakEnv * 0.98f
            if (peakEnv < 0.02f) peakEnv = 0.02f
            if (peakEnv < 0.2f) {
                val gain = (0.6f / peakEnv).coerceAtMost(8f)
                for (i in samples.indices) {
                    samples[i] = (samples[i] * gain).coerceIn(-1f, 1f)
                }
            }
            runCatching {
                s.acceptWaveform(samples, SAMPLE_RATE)
                while (r.isReady(s)) r.decode(s)
            }
            decodeMs += System.currentTimeMillis() - t0
            bytes += item.size

            // 边说边把临时结果喂给浮层：每 200ms 取一次，取太勤只是白耗 CPU
            val now = System.currentTimeMillis()
            if (speaking && now - lastPartialAt >= PARTIAL_MS) {
                lastPartialAt = now
                val partial = runCatching { r.getResult(s).text.trim() }.getOrDefault("")
                if (partial.isNotEmpty() && partial != lastPartial) {
                    lastPartial = partial
                    VoiceAssistant.partial(partial)
                }
            }
        }
    }
}
