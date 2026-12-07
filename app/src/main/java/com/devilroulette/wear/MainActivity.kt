package com.devilroulette.wear

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import com.devilroulette.wear.ui.GameView

/**
 * 单一 Activity 承载整个游戏，避免多页面与 Fragment 带来的额外内存开销。
 * 同一份 APK 同时服务手机和 WearOS；圆表差异全部由资源限定符与虚拟坐标缩放处理。
 */
class MainActivity : Activity() {

    private lateinit var gameView: GameView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // 让内容可以绘制到圆表外缘区域，实际安全区由 safe_margin 资源控制。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        gameView = GameView(this)
        gameView.isFocusable = true
        setContentView(gameView)
    }

    override fun onBackPressed() {
        if (!gameView.onBack()) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }
}
