package com.efree.algertv.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log

/**
 * 常驻的前台服务：只为把「假 xz-music」服务挂在进程里。
 * 同时拉起离线识别：小智在后台时由本应用自己识别，小智在前台时自动让位（见 LocalVoice）。
 * 盒子重启、或者 AlgerTV 界面被清掉之后，语音点歌依旧能转发过来。
 */
class BridgeService : Service() {

    override fun onCreate() {
        super.onCreate()
        startForegroundSafely()
        MusicBridge.start(this)
        LocalVoice.start(this)
        Log.i("AlgerTVVoice", "BridgeService 已启动")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MusicBridge.start(this)
        LocalVoice.start(this)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        // 服务真被销毁时把语音流端口与 4533 桥一起放掉，免得残留 socket 让别人绑不上
        LocalVoice.stop()
        MusicBridge.stop()
        super.onDestroy()
    }

    private fun startForegroundSafely() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    CHANNEL,
                    "外部点播桥",
                    NotificationManager.IMPORTANCE_MIN,
                ).apply { setShowBadge(false) }
                nm.createNotificationChannel(ch)
            }
            val n: Notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, CHANNEL)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }
                .setContentTitle("Alger TV 点播桥待命")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(true)
                .build()
            startForeground(NOTI_ID, n)
        }
    }

    companion object {
        private const val CHANNEL = "algertv_bridge"
        private const val NOTI_ID = 1001

        fun start(ctx: Context) {
            runCatching {
                val i = Intent(ctx, BridgeService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ctx.startForegroundService(i)
                } else {
                    ctx.startService(i)
                }
            }.onFailure { Log.w("AlgerTVVoice", "BridgeService 启动失败: $it") }
        }
    }
}

/** 开机就把桥挂上，不用先打开 AlgerTV */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            Log.i("AlgerTVVoice", "开机/更新后拉起 BridgeService: $action")
            BridgeService.start(ctx ?: return)
        }
    }
}


