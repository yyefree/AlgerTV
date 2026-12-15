package com.efree.algertv

import android.app.Application
import com.efree.algertv.data.Settings
import com.efree.algertv.player.PlayerEngine
import com.efree.algertv.voice.BridgeService
import com.efree.algertv.voice.MusicBridge

/**
 * 进程一起来就把「假 xz-music」服务挂上，这样即使 AlgerTV 没在前台，
 * 盒子上的小智一说「播放 XX」也能把关键词交过来。
 */
class TvApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        PlayerEngine.init(this)
        MusicBridge.start(this)
        BridgeService.start(this)
    }
}
