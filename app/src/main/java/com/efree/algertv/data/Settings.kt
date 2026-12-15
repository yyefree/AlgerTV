package com.efree.algertv.data

import android.content.Context
import android.content.SharedPreferences

/**
 * 轻量配置：API 服务地址、下载记录、播放偏好。
 */
object Settings {
    private const val PREF = "alger_tv_prefs"
    private const val KEY_API = "api_base"
    private const val KEY_DOWNLOADS = "downloads_json"

    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    }

    var apiBase: String
        get() = sp.getString(KEY_API, "") ?: ""
        set(value) {
            sp.edit().putString(KEY_API, value.trim().trimEnd('/')).apply()
        }

    var downloadsJson: String
        get() = sp.getString(KEY_DOWNLOADS, "[]") ?: "[]"
        set(value) {
            sp.edit().putString(KEY_DOWNLOADS, value).apply()
        }
}
