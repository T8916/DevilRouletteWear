package com.devilroulette.wear.ui

import android.content.Context

/** 轻量设置持久化：音效、震动、联机昵称。用系统 SharedPreferences，无第三方依赖。 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("devilroulette_settings", Context.MODE_PRIVATE)

    var soundOn: Boolean
        get() = prefs.getBoolean("sound", true)
        set(value) = prefs.edit().putBoolean("sound", value).apply()

    var vibrateOn: Boolean
        get() = prefs.getBoolean("vibrate", true)
        set(value) = prefs.edit().putBoolean("vibrate", value).apply()

    var nickIndex: Int
        get() = prefs.getInt("nick", 0) % NICKS.size
        set(value) = prefs.edit().putInt("nick", value % NICKS.size).apply()

    val nickname: String get() = NICKS[nickIndex]

    companion object {
        val NICKS = arrayOf("烤龟", "恶魔", "玩家", "工作 buddy", "表盘客")
    }
}
