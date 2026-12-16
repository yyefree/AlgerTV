package com.efree.algertv

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.efree.algertv.data.Settings
import com.efree.algertv.player.PlayerEngine
import com.efree.algertv.ui.AlgerTvTheme
import com.efree.algertv.ui.App
import com.efree.algertv.voice.VoiceAssistant
import com.efree.algertv.voice.VoiceCommands

import kotlinx.coroutines.flow.MutableStateFlow

/** 窗口拿到焦点时给 UI 发个信号，让当前页重新抢一次焦点 */
object UiFocus {
    val signal = MutableStateFlow(0)
    fun kick() {
        signal.value += 1
    }
}

class MainActivity : ComponentActivity() {

    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // 用户拒绝也能用在线播放，只是扫不到本地音乐
    }

    private val recordPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // 拒绝只是没有频谱，播放不受影响
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        PlayerEngine.init(this)
        askAudioPermission()
        askRecordPermission()
        setContent {
            AlgerTvTheme {
                App()
            }
        }
        handleVoiceIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleVoiceIntent(intent)
    }

    /**
     * 应用在前台时用动态接收器接点播广播。targetSdk 34 下清单里注册的隐式广播并不可靠，
     * 动态注册这条路才稳（小智 / adb / 自动化都能打进来）。
     */
    private val voiceReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val i = intent ?: return
            if (i.action == VoiceCommands.ACTION_TEXT) {
                VoiceAssistant.showExternal(i.getStringExtra("text").orEmpty())
                return
            }
            // 外部助手（独立语音 App / adb / 自动化）送来的一句话：先浮层显示，再执行
            if (i.action == VoiceCommands.ACTION_PLAY) {
                VoiceAssistant.onRecognized(
                    this@MainActivity,
                    i.getStringExtra(VoiceCommands.EXTRA_KW).orEmpty(),
                )
                return
            }
            VoiceCommands.handle(
                this@MainActivity,
                i.action,
                i.getStringExtra(VoiceCommands.EXTRA_KW),
                i.getStringExtra(VoiceCommands.EXTRA_KIND),
                i.getStringExtra(VoiceCommands.EXTRA_CMD),
            )
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(VoiceCommands.ACTION_PLAY)
            addAction(VoiceCommands.ACTION_CMD)
            addAction(VoiceCommands.ACTION_TEXT)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(voiceReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(voiceReceiver, filter)
            }
        }
    }

    override fun onStop() {
        runCatching { unregisterReceiver(voiceReceiver) }
        super.onStop()
    }

    /** 外部（小智 / adb / 自动化）点播：Activity 直接带 action 拉起时走这里 */
    private fun handleVoiceIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == VoiceCommands.ACTION_TEXT) {
            VoiceAssistant.showExternal(intent.getStringExtra("text").orEmpty())
            intent.action = null
            return
        }
        if (action != VoiceCommands.ACTION_PLAY && action != VoiceCommands.ACTION_CMD) return
        VoiceCommands.handle(
            this,
            action,
            intent.getStringExtra(VoiceCommands.EXTRA_KW),
            intent.getStringExtra(VoiceCommands.EXTRA_KIND),
            intent.getStringExtra(VoiceCommands.EXTRA_CMD),
        )
        intent.action = null // 避免配置变更重新走一遍
    }

    private fun askRecordPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            recordPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun askAudioPermission() {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            audioPermission.launch(permission)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // 冷启动时 Compose 可能比窗口更早准备好，焦点会丢；每次拿到窗口焦点就重新点一次
        if (hasFocus) UiFocus.kick()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                PlayerEngine.toggle()
                return true
            }

            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                PlayerEngine.getPlayer().play()
                return true
            }

            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                PlayerEngine.pause()
                return true
            }

            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                PlayerEngine.next()
                return true
            }

            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                PlayerEngine.prev()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
