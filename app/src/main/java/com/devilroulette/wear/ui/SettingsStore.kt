package com.devilroulette.wear.ui

import android.content.Context
import kotlin.random.Random

/** 轻量设置持久化：音效、震动、三位数字昵称、难度、背景。用系统 SharedPreferences，无第三方依赖。 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("devilroulette_settings", Context.MODE_PRIVATE)

    var soundOn: Boolean
        get() = prefs.getBoolean("sound", true)
        set(value) = prefs.edit().putBoolean("sound", value).apply()

    var vibrateOn: Boolean
        get() = prefs.getBoolean("vibrate", true)
        set(value) = prefs.edit().putBoolean("vibrate", value).apply()

    /** 联机昵称：随机三位数字，首次使用生成，点设置项重新随机。 */
    var nickname: String
        get() {
            val saved = prefs.getString("nick3", "") ?: ""
            if (saved.length == 3 && saved.all { it in '0'..'9' }) return saved
            return randomizeNickname()
        }
        private set(value) = prefs.edit().putString("nick3", value).apply()

    fun randomizeNickname(): String {
        val value = Random.nextInt(100, 1000).toString()
        nickname = value
        return value
    }

    /** 单人难度 1..6，默认第 3 档。 */
    var difficulty: Int
        get() = (prefs.getInt("difficulty", 3)).coerceIn(1, 6)
        set(value) = prefs.edit().putInt("difficulty", value.coerceIn(1, 6)).apply()

    /** 主题背景 0..2。 */
    var background: Int
        get() = (prefs.getInt("background", 0)).coerceIn(0, 2)
        set(value) = prefs.edit().putInt("background", value.coerceIn(0, 2)).apply()
}
