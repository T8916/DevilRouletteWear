package com.devilroulette.wear.ui

import android.content.Context
import android.media.SoundPool
import com.devilroulette.wear.R
import com.devilroulette.wear.game.ItemType

/**
 * 轻量音效管理器。
 *
 * 所有音效都是 res/raw 下的短 WAV，由 SoundPool 一次性加载，
 * 不引入任何第三方音频库，也不会在播放时分配大块内存。
 * v0.1.2 起五种道具各有专属音效。
 */
class SoundManager(context: Context) {

    private val soundPool = SoundPool.Builder().setMaxStreams(4).build()

    private val live = soundPool.load(context, R.raw.sfx_live, 1)
    private val blank = soundPool.load(context, R.raw.sfx_blank, 1)
    private val hit = soundPool.load(context, R.raw.sfx_hit, 1)
    private val item = soundPool.load(context, R.raw.sfx_item, 1)
    private val win = soundPool.load(context, R.raw.sfx_win, 1)
    private val lose = soundPool.load(context, R.raw.sfx_lose, 1)
    private val click = soundPool.load(context, R.raw.sfx_click, 1)

    private val beer = soundPool.load(context, R.raw.sfx_beer, 1)
    private val cigarette = soundPool.load(context, R.raw.sfx_cigarette, 1)
    private val saw = soundPool.load(context, R.raw.sfx_saw, 1)
    private val inverter = soundPool.load(context, R.raw.sfx_inverter, 1)
    private val glass = soundPool.load(context, R.raw.sfx_glass, 1)

    var enabled: Boolean = true

    fun playLiveShot() = play(live)
    fun playBlankShot() = play(blank)
    fun playHit() = play(hit)
    fun playItem() = play(item)
    fun playWin() = play(win)
    fun playLose() = play(lose)
    fun playClick() = play(click)

    fun playItem(type: ItemType) = play(
        when (type) {
            ItemType.BEER -> beer
            ItemType.CIGARETTE -> cigarette
            ItemType.SAW -> saw
            ItemType.INVERTER -> inverter
            ItemType.GLASS -> glass
        }
    )

    private fun play(id: Int) {
        if (enabled) soundPool.play(id, 0.9f, 0.9f, 1, 0, 1f)
    }

    fun release() = soundPool.release()
}
