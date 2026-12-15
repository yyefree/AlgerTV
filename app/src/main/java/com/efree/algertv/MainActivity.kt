package com.efree.algertv

import android.Manifest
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

class MainActivity : ComponentActivity() {

    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // 用户拒绝也能用在线播放，只是扫不到本地音乐
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        PlayerEngine.init(this)
        askAudioPermission()
        setContent {
            AlgerTvTheme {
                App()
            }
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
