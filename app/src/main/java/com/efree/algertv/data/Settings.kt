package com.efree.algertv.data

import android.content.Context
import android.content.SharedPreferences

/**
 * 轻量配置：API 服务地址、下载记录、播放偏好。
 */
object Settings {
    private const val PREF = "alger_tv_prefs"
    private const val KEY_API = "api_base"
    private const val KEY_SOURCE = "audio_source"
    private const val KEY_DOWNLOADS = "downloads_json"
    private const val KEY_PLAY_MODE = "play_mode"
    private const val KEY_MUSIC_SOURCE = "music_source"

    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    }

    var apiBase: String
        get() = sp.getString(KEY_API, "") ?: ""
        set(value) {
            sp.edit().putString(KEY_API, value.trim().trimEnd('/')).apply()
        }

    /** builtin = 内置公开音源（免配置）；custom = 自建 NeteaseCloudMusicApi */
    var sourceMode: String
        get() = sp.getString(KEY_SOURCE, "builtin") ?: "builtin"
        set(value) {
            sp.edit().putString(KEY_SOURCE, value).apply()
        }

    /** 没选自建、或者选了自建却还没填地址，都退回内置音源 */
    val useBuiltin: Boolean
        get() = sourceMode != "custom" || apiBase.isBlank()

    var downloadsJson: String
        get() = sp.getString(KEY_DOWNLOADS, "[]") ?: "[]"
        set(value) {
            sp.edit().putString(KEY_DOWNLOADS, value).apply()
        }

    /** 播放模式：ORDER / LOOP / SHUFFLE */
    var playModeName: String
        get() = sp.getString(KEY_PLAY_MODE, "LOOP") ?: "LOOP"
        set(value) {
            sp.edit().putString(KEY_PLAY_MODE, value).apply()
        }

    /** 内置音源用哪个音乐库：netease / kugou / tencent / kuwo / migu */
    var musicSource: String
        get() = sp.getString(KEY_MUSIC_SOURCE, "netease") ?: "netease"
        set(value) {
            sp.edit().putString(KEY_MUSIC_SOURCE, value).apply()
        }
}
