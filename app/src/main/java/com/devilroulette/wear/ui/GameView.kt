package com.devilroulette.wear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.devilroulette.wear.R
import com.devilroulette.wear.game.GameEngine
import com.devilroulette.wear.game.ItemType
import com.devilroulette.wear.game.Phase
import com.devilroulette.wear.game.Shell
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 游戏主视图：主菜单 / 新手教程 / 对局 / 关于 四个界面共用一套自适应布局。
 *
 * 布局策略（v0.1.1 起）：
 * - 所有控件使用 0..1 归一化坐标，映射到 content 区域。
 * - 近方形屏幕（含圆形手表）使用内切安全正方形，四角不会被表盘切掉；
 *   长方形屏幕（手机）使用全宽矩形。同一套绘制代码覆盖圆表与方屏。
 * - 恶魔脸、道具图标全部为矢量路径，无位图资源。
 */
class GameView(context: Context) : View(context) {

    private enum class Screen { MENU, TUTORIAL, GAME, ABOUT }
    private enum class Action {
        MENU_START, MENU_TUTORIAL, MENU_ABOUT,
        TUT_PREV, TUT_NEXT, TUT_BACK,
        ABOUT_BACK,
        GAME_BACK, SELF, DEALER, CONFIRM,
        ITEM0, ITEM1, ITEM2, ITEM3, ITEM4
    }

    private val engine = GameEngine()
    private val sound = SoundManager(context)
    private val handler = Handler(Looper.getMainLooper())

    private var screen = Screen.MENU
    private var tutorialPage = 0

    private var contentLeft = 0f
    private var contentTop = 0f
    private var contentW = 1f
    private var contentH = 1f
    private var unit = 1f
    private var textScale = 1f
    private var shakeUntil = 0L
    private var dealerScheduled = false

    private val actions = Action.values()
    private val rects = Array(actions.size) { RectF() }

    // region 预分配绘制对象，onDraw 内零分配
    private val bgPaint = Paint().apply { color = BG }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = RING
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TEXT
        textAlign = Paint.Align.CENTER
    }
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TEXT_DIM
        textAlign = Paint.Align.CENTER
    }
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val buttonTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val path = Path()
    private val tmpRect = RectF()

    private val itemTypes = ItemType.values()
    private val itemXs = floatArrayOf(0.10f, 0.30f, 0.50f, 0.70f, 0.90f)
    // endregion

    companion object {
        const val APP_VERSION = "v0.1.1"
        const val DEVELOPER = "WorkBuddy"
        private const val TUTORIAL_PAGES = 4

        private val BG = 0xFF0B0B10.toInt()
        private val RING = 0xFF2A2A36.toInt()
        private val TEXT = 0xFFF2F2F7.toInt()
        private val TEXT_DIM = 0xFFAAAAB8.toInt()
        private val LIVE = 0xFFE23B3B.toInt()
        private val BLANK = 0xFF35C08A.toInt()
        private val UNKNOWN = 0xFF4A4A5A.toInt()
        private val DEMON_SKIN = 0xFF7A1F2B.toInt()
        private val DEMON_DARK = 0xFF3B0E18.toInt()
        private val DEMON_HORN = 0xFFD9C7A3.toInt()
        private val DEMON_EYE = 0xFFFFC93C.toInt()
        private val PLAYER_TINT = 0xFF26455C.toInt()
        private val BTN_MAIN = 0xFFA82C2C.toInt()
        private val BTN_ALT = 0xFF3B3B4A.toInt()
        private val BTN_SELF = 0xFF7A2E2E.toInt()
        private val BTN_DEALER = 0xFF933838.toInt()
        private val BTN_OFF = 0xFF1C1C25.toInt()
    }

    // region 生命周期与自适应布局
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val margin = resources.getDimension(R.dimen.safe_margin)
        textScale = resources.getInteger(R.integer.text_scale_pct) / 100f

        val usableW = max(1f, w - 2f * margin)
        val usableH = max(1f, h - 2f * margin)

        if (abs(w - h) < h * 0.12f) {
            val r = min(w, h) / 2f - margin
            val side = max(60f, r * 1.32f)
            contentW = min(side, usableW)
            contentH = min(side, usableH)
        } else {
            contentW = usableW
            contentH = usableH
        }
        contentLeft = (w - contentW) / 2f
        contentTop = (h - contentH) / 2f
        unit = min(contentW, contentH)
        linePaint.strokeWidth = max(1f, unit * 0.006f)
        relayout()
    }

    private fun x(u: Float): Float = contentLeft + u * contentW
    private fun y(v: Float): Float = contentTop + v * contentH
    private fun s(v: Float): Float = v * unit

    private fun relayout() {
        when (screen) {
            Screen.MENU -> {
                setNorm(Action.MENU_START, 0.5f, 0.68f, 0.62f, 0.095f)
                setNorm(Action.MENU_TUTORIAL, 0.5f, 0.80f, 0.62f, 0.085f)
                setNorm(Action.MENU_ABOUT, 0.5f, 0.90f, 0.40f, 0.070f)
            }
            Screen.TUTORIAL -> {
                setNorm(Action.TUT_PREV, 0.22f, 0.91f, 0.28f, 0.075f)
                setNorm(Action.TUT_NEXT, 0.56f, 0.91f, 0.28f, 0.075f)
                setNorm(Action.TUT_BACK, 0.86f, 0.91f, 0.20f, 0.075f)
            }
            Screen.ABOUT -> {
                setNorm(Action.ABOUT_BACK, 0.5f, 0.88f, 0.50f, 0.085f)
            }
            Screen.GAME -> {
                setNorm(Action.GAME_BACK, 0.07f, 0.05f, 0.14f, 0.055f)
                setNorm(Action.SELF, 0.27f, 0.91f, 0.42f, 0.085f)
                setNorm(Action.DEALER, 0.73f, 0.91f, 0.42f, 0.085f)
                setNorm(Action.CONFIRM, 0.5f, 0.91f, 0.66f, 0.085f)
                for (i in itemXs.indices) {
                    val r = s(0.052f)
                    val ix = x(itemXs[i])
                    val iy = y(0.77f)
                    rects[Action.ITEM0.ordinal + i].set(ix - r, iy - r, ix + r, iy + r)
                }
            }
        }
    }

    private fun setNorm(action: Action, uc: Float, vc: Float, wf: Float, hf: Float) {
        val w = contentW * wf
        val h = max(s(hf), s(0.055f))
        val ax = x(uc)
        val ay = y(vc)
        rects[action.ordinal].set(ax - w / 2f, ay - h / 2f, ax + w / 2f, ay + h / 2f)
    }

    private fun switchScreen(next: Screen) {
        screen = next
        relayout()
        invalidate()
    }
    // endregion

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BG)
        canvas.save()
        if (System.currentTimeMillis() < shakeUntil) {
            val d = s(0.008f)
            canvas.translate(
                (Math.random().toFloat() * 2f - 1f) * d,
                (Math.random().toFloat() * 2f - 1f) * d
            )
        }
        when (screen) {
            Screen.MENU -> drawMenu(canvas)
            Screen.TUTORIAL -> drawTutorial(canvas)
            Screen.GAME -> drawGame(canvas)
            Screen.ABOUT -> drawAbout(canvas)
        }
        canvas.restore()
    }

    private fun button(canvas: Canvas, action: Action, text: String, color: Int, size: Float = 0.045f) {
        val r = rects[action.ordinal]
        buttonPaint.color = color
        canvas.drawRoundRect(r, s(0.025f), s(0.025f), buttonPaint)
        buttonTextPaint.textSize = s(size) * textScale
        canvas.drawText(text, r.centerX(), r.centerY() + s(0.016f), buttonTextPaint)
    }

    // region 主菜单
    private fun drawMenu(canvas: Canvas) {
        drawDemon(canvas, x(0.5f), y(0.27f), s(0.16f), angry = false)

        dimPaint.textSize = s(0.05f) * textScale
        canvas.drawText("恶 魔 轮 盘", x(0.5f), y(0.47f), dimPaint)
        textPaint.textSize = s(0.038f) * textScale
        canvas.drawText("腕上版 $APP_VERSION", x(0.5f), y(0.535f), textPaint)

        button(canvas, Action.MENU_START, "开始游戏", BTN_MAIN, 0.048f)
        button(canvas, Action.MENU_TUTORIAL, "新手教程", BTN_ALT, 0.042f)
        button(canvas, Action.MENU_ABOUT, "关于", BTN_ALT, 0.036f)
    }
    // endregion

    // region 新手教程
    private val tutorialTitles = arrayOf("目标", "开枪", "道具", "胜负")
    private val tutorialLines = arrayOf(
        arrayOf("让荷官先倒下，", "别让自己先没血。"),
        arrayOf("选打自己或打荷官。", "空弹安全，", "空弹打自己可继续。"),
        arrayOf("啤酒拆弹，香烟回血，", "手锯双倍，逆转变弹，", "放大镜看下一发。"),
        arrayOf("弹仓打空会重新装弹", "并逐局加难。", "谁先掉光 4 格血谁输。")
    )

    private fun drawTutorial(canvas: Canvas) {
        textPaint.textSize = s(0.052f) * textScale
        canvas.drawText("新手教程 ${tutorialPage + 1}/$TUTORIAL_PAGES", x(0.5f), y(0.10f), textPaint)
        dimPaint.textSize = s(0.042f) * textScale
        canvas.drawText(tutorialTitles[tutorialPage], x(0.5f), y(0.18f), dimPaint)

        drawTutorialArt(canvas, tutorialPage)

        textPaint.textSize = s(0.034f) * textScale
        val lines = tutorialLines[tutorialPage]
        for (i in lines.indices) {
            canvas.drawText(lines[i], x(0.5f), y(0.60f + i * 0.065f), textPaint)
        }

        val prev = if (tutorialPage > 0) "上一页" else "返回"
        button(canvas, Action.TUT_PREV, prev, BTN_ALT, 0.038f)
        button(canvas, Action.TUT_NEXT, "下一页", BTN_MAIN, 0.038f)
        button(canvas, Action.TUT_BACK, "退出", BTN_ALT, 0.032f)
    }

    private fun drawTutorialArt(canvas: Canvas, page: Int) {
        when (page) {
            0 -> {
                drawDemon(canvas, x(0.28f), y(0.37f), s(0.085f), angry = true)
                drawPlayer(canvas, x(0.72f), y(0.37f), s(0.070f), 4)
                drawHp(canvas, x(0.28f), y(0.48f), s(0.010f), 2, 4)
                drawHp(canvas, x(0.72f), y(0.48f), s(0.010f), 4, 4)
            }
            1 -> {
                drawShell(canvas, x(0.35f), y(0.34f), s(0.030f), Shell.LIVE, true)
                drawShell(canvas, x(0.65f), y(0.34f), s(0.030f), Shell.BLANK, true)
                drawDemoButton(canvas, 0.30f, 0.46f, 0.34f, "打自己")
                drawDemoButton(canvas, 0.70f, 0.46f, 0.34f, "打荷官")
            }
            2 -> {
                for (i in itemXs.indices) {
                    drawItemIcon(canvas, itemTypes[i], x(itemXs[i]), y(0.36f), s(0.048f), true)
                }
            }
            3 -> {
                val shells = arrayOf(Shell.LIVE, Shell.BLANK, Shell.LIVE, Shell.BLANK)
                val step = s(0.075f)
                for (i in shells.indices) {
                    drawShell(canvas, x(0.5f) + (i - 1.5f) * step, y(0.34f), s(0.028f), shells[i], true)
                }
                drawHp(canvas, x(0.5f), y(0.47f), s(0.014f), 2, 4)
            }
        }
    }

    private fun drawDemoButton(canvas: Canvas, uc: Float, vc: Float, wf: Float, text: String) {
        val w = contentW * wf
        val h = s(0.075f)
        tmpRect.set(x(uc) - w / 2f, y(vc) - h / 2f, x(uc) + w / 2f, y(vc) + h / 2f)
        buttonPaint.color = BTN_MAIN
        canvas.drawRoundRect(tmpRect, s(0.02f), s(0.02f), buttonPaint)
        buttonTextPaint.textSize = s(0.032f) * textScale
        canvas.drawText(text, x(uc), y(vc) + s(0.012f), buttonTextPaint)
    }
    // endregion

    // region 对局界面
    private fun drawGame(canvas: Canvas) {
        button(canvas, Action.GAME_BACK, "菜单", BTN_ALT, 0.028f)

        drawDemon(canvas, x(0.5f), y(0.21f), s(0.085f), angry = engine.phase == Phase.RESULT)
        drawHp(canvas, x(0.5f), y(0.31f), s(0.011f), engine.dealer.hp, GameEngine.MAX_HP)

        drawShellRow(canvas, engine.history, 0.42f, true, false)
        drawShellRow(canvas, engine.chamber, 0.49f, false, engine.revealed)

        textPaint.textSize = s(0.032f) * textScale
        canvas.drawText(engine.message, x(0.5f), y(0.57f), textPaint)

        drawPlayer(canvas, x(0.5f), y(0.66f), s(0.060f), engine.player.hp)
        drawHp(canvas, x(0.5f), y(0.73f), s(0.011f), engine.player.hp, GameEngine.MAX_HP)

        drawItemTray(canvas)

        when (engine.phase) {
            Phase.AIM -> {
                if (engine.turn == GameEngine.TURN_DEALER) {
                    textPaint.textSize = s(0.032f) * textScale
                    canvas.drawText("荷官行动中…", x(0.5f), y(0.91f), textPaint)
                } else {
                    button(canvas, Action.SELF, "打自己", BTN_SELF, 0.038f)
                    button(canvas, Action.DEALER, "打荷官", BTN_DEALER, 0.038f)
                }
            }
            Phase.ROUND_INTRO -> button(canvas, Action.CONFIRM, "开始第 ${engine.round} 局", BTN_MAIN, 0.036f)
            Phase.RESULT -> button(canvas, Action.CONFIRM, "继续", BTN_MAIN, 0.036f)
            Phase.GAME_OVER -> button(canvas, Action.CONFIRM, "再来一局", BTN_MAIN, 0.036f)
        }
    }

    private fun drawItemTray(canvas: Canvas) {
        if (engine.phase != Phase.AIM) return
        for (i in itemXs.indices) {
            val r = rects[Action.ITEM0.ordinal + i]
            val count = engine.items[itemTypes[i]] ?: 0
            buttonPaint.color = if (count > 0) BTN_ALT else BTN_OFF
            canvas.drawCircle(r.centerX(), r.centerY(), s(0.052f), buttonPaint)
            drawItemIcon(canvas, itemTypes[i], r.centerX(), r.centerY(), s(0.034f), count > 0)

            dimPaint.textSize = s(0.022f) * textScale
            dimPaint.color = if (count > 0) LIVE else 0xFF666672.toInt()
            canvas.drawText("x$count", r.centerX(), r.centerY() + s(0.072f), dimPaint)
            dimPaint.color = TEXT_DIM
        }
    }

    private fun drawHp(canvas: Canvas, cx: Float, cy: Float, r: Float, hp: Int, maxHp: Int) {
        val step = r * 3.2f
        for (i in 0 until maxHp) {
            fillPaint.color = if (i < hp) LIVE else UNKNOWN
            canvas.drawCircle(cx + (i - (maxHp - 1) / 2f) * step, cy, r, fillPaint)
        }
    }

    private fun drawShellRow(canvas: Canvas, list: List<Shell>, vc: Float, knownAll: Boolean, revealFirst: Boolean) {
        if (list.isEmpty()) return
        val step = s(0.062f)
        val startX = x(0.5f) - (list.size - 1) * step / 2f
        for (i in list.indices) {
            val known = knownAll || (revealFirst && i == 0)
            drawShell(canvas, startX + i * step, y(vc), s(0.024f), list[i], known)
        }
    }

    private fun drawShell(canvas: Canvas, cx: Float, cy: Float, r: Float, shell: Shell, known: Boolean) {
        fillPaint.color = when {
            !known -> UNKNOWN
            shell == Shell.LIVE -> LIVE
            else -> BLANK
        }
        canvas.drawCircle(cx, cy, r, fillPaint)
    }
    // endregion

    // region 矢量美术：恶魔脸 / 玩家 / 道具图标
    private fun drawDemon(canvas: Canvas, cx: Float, cy: Float, r: Float, angry: Boolean) {
        // 双角
        fillPaint.color = DEMON_HORN
        path.reset()
        path.moveTo(cx - r * 0.72f, cy - r * 0.55f)
        path.quadTo(cx - r * 1.25f, cy - r * 1.55f, cx - r * 0.30f, cy - r * 1.02f)
        path.close()
        path.moveTo(cx + r * 0.72f, cy - r * 0.55f)
        path.quadTo(cx + r * 1.25f, cy - r * 1.55f, cx + r * 0.30f, cy - r * 1.02f)
        path.close()
        canvas.drawPath(path, fillPaint)

        // 尖耳
        path.reset()
        path.moveTo(cx - r * 0.85f, cy - r * 0.05f)
        path.lineTo(cx - r * 1.28f, cy - r * 0.42f)
        path.lineTo(cx - r * 0.88f, cy + r * 0.38f)
        path.close()
        path.moveTo(cx + r * 0.85f, cy - r * 0.05f)
        path.lineTo(cx + r * 1.28f, cy - r * 0.42f)
        path.lineTo(cx + r * 0.88f, cy + r * 0.38f)
        path.close()
        canvas.drawPath(path, fillPaint)

        // 脸与眉骨阴影
        fillPaint.color = DEMON_SKIN
        tmpRect.set(cx - r * 0.92f, cy - r * 0.88f, cx + r * 0.92f, cy + r * 0.92f)
        canvas.drawOval(tmpRect, fillPaint)
        fillPaint.color = DEMON_DARK
        tmpRect.set(cx - r * 0.78f, cy - r * 0.62f, cx + r * 0.78f, cy - r * 0.08f)
        canvas.drawOval(tmpRect, fillPaint)

        // 发光眼 + 竖瞳
        fillPaint.color = DEMON_EYE
        tmpRect.set(cx - r * 0.58f, cy - r * 0.34f, cx - r * 0.12f, cy - r * 0.06f)
        canvas.drawOval(tmpRect, fillPaint)
        tmpRect.set(cx + r * 0.12f, cy - r * 0.34f, cx + r * 0.58f, cy - r * 0.06f)
        canvas.drawOval(tmpRect, fillPaint)
        fillPaint.color = DEMON_DARK
        tmpRect.set(cx - r * 0.39f, cy - r * 0.32f, cx - r * 0.29f, cy - r * 0.08f)
        canvas.drawOval(tmpRect, fillPaint)
        tmpRect.set(cx + r * 0.29f, cy - r * 0.32f, cx + r * 0.39f, cy - r * 0.08f)
        canvas.drawOval(tmpRect, fillPaint)

        // 鼻
        path.reset()
        path.moveTo(cx, cy + r * 0.06f)
        path.lineTo(cx - r * 0.14f, cy + r * 0.30f)
        path.lineTo(cx + r * 0.14f, cy + r * 0.30f)
        path.close()
        canvas.drawPath(path, fillPaint)

        // 嘴与獠牙
        tmpRect.set(cx - r * 0.52f, cy + r * 0.38f, cx + r * 0.52f, cy + r * 0.82f)
        canvas.drawOval(tmpRect, fillPaint)
        fillPaint.color = 0xFFF2E9D8.toInt()
        path.reset()
        path.moveTo(cx - r * 0.40f, cy + r * 0.42f)
        path.lineTo(cx - r * 0.23f, cy + r * 0.42f)
        path.lineTo(cx - r * 0.31f, cy + r * 0.70f)
        path.close()
        path.moveTo(cx + r * 0.23f, cy + r * 0.42f)
        path.lineTo(cx + r * 0.40f, cy + r * 0.42f)
        path.lineTo(cx + r * 0.31f, cy + r * 0.70f)
        path.close()
        canvas.drawPath(path, fillPaint)

        if (angry) {
            linePaint.color = LIVE
            canvas.drawLine(cx - r * 0.60f, cy - r * 0.48f, cx - r * 0.14f, cy - r * 0.28f, linePaint)
            canvas.drawLine(cx + r * 0.60f, cy - r * 0.48f, cx + r * 0.14f, cy - r * 0.28f, linePaint)
        }
    }

    private fun drawPlayer(canvas: Canvas, cx: Float, cy: Float, r: Float, hp: Int) {
        fillPaint.color = PLAYER_TINT
        canvas.drawCircle(cx, cy, r, fillPaint)
        fillPaint.color = BG
        canvas.drawCircle(cx - r * 0.34f, cy - r * 0.12f, r * 0.11f, fillPaint)
        canvas.drawCircle(cx + r * 0.34f, cy - r * 0.12f, r * 0.11f, fillPaint)
        if (hp <= 1) {
            linePaint.color = TEXT_DIM
            canvas.drawLine(cx - r * 0.35f, cy + r * 0.42f, cx + r * 0.35f, cy + r * 0.42f, linePaint)
        }
    }

    /** 道具图标：全部为矢量路径，界面上不显示道具文字。 */
    private fun drawItemIcon(canvas: Canvas, type: ItemType, cx: Float, cy: Float, r: Float, on: Boolean) {
        fillPaint.color = if (on) TEXT else 0xFF666672.toInt()
        when (type) {
            ItemType.BEER -> {
                tmpRect.set(cx - r * 0.55f, cy - r * 0.25f, cx + r * 0.45f, cy + r * 0.75f)
                canvas.drawRect(tmpRect, fillPaint)
                linePaint.color = fillPaint.color
                linePaint.strokeWidth = max(1f, r * 0.14f)
                tmpRect.set(cx + r * 0.40f, cy - r * 0.10f, cx + r * 0.82f, cy + r * 0.50f)
                canvas.drawArc(tmpRect, 270f, 180f, false, linePaint)
                fillPaint.color = if (on) 0xFFF2E9D8.toInt() else 0xFF55555F.toInt()
                tmpRect.set(cx - r * 0.58f, cy - r * 0.52f, cx + r * 0.48f, cy - r * 0.18f)
                canvas.drawOval(tmpRect, fillPaint)
            }
            ItemType.CIGARETTE -> {
                tmpRect.set(cx - r * 0.70f, cy - r * 0.18f, cx + r * 0.35f, cy + r * 0.12f)
                canvas.drawRect(tmpRect, fillPaint)
                fillPaint.color = if (on) 0xFFFF9A3C.toInt() else 0xFF55555F.toInt()
                tmpRect.set(cx + r * 0.35f, cy - r * 0.18f, cx + r * 0.62f, cy + r * 0.12f)
                canvas.drawRect(tmpRect, fillPaint)
            }
            ItemType.SAW -> {
                path.reset()
                path.moveTo(cx - r * 0.75f, cy + r * 0.05f)
                path.lineTo(cx + r * 0.35f, cy - r * 0.45f)
                path.lineTo(cx + r * 0.75f, cy + r * 0.05f)
                path.lineTo(cx + r * 0.35f, cy + r * 0.32f)
                path.close()
                canvas.drawPath(path, fillPaint)
                fillPaint.color = if (on) 0xFFB9B9C6.toInt() else 0xFF55555F.toInt()
                tmpRect.set(cx - r * 0.85f, cy + r * 0.10f, cx - r * 0.35f, cy + r * 0.62f)
                canvas.drawRect(tmpRect, fillPaint)
            }
            ItemType.INVERTER -> {
                linePaint.color = fillPaint.color
                linePaint.strokeWidth = max(1f, r * 0.13f)
                canvas.drawCircle(cx, cy, r * 0.62f, linePaint)
                path.reset()
                path.moveTo(cx + r * 0.12f, cy - r * 0.46f)
                path.lineTo(cx - r * 0.28f, cy + r * 0.06f)
                path.lineTo(cx + r * 0.02f, cy + r * 0.06f)
                path.lineTo(cx - r * 0.12f, cy + r * 0.46f)
                path.lineTo(cx + r * 0.30f, cy - r * 0.08f)
                path.lineTo(cx, cy - r * 0.08f)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            ItemType.GLASS -> {
                linePaint.color = fillPaint.color
                linePaint.strokeWidth = max(1f, r * 0.15f)
                canvas.drawCircle(cx - r * 0.10f, cy - r * 0.10f, r * 0.46f, linePaint)
                canvas.drawLine(cx + r * 0.24f, cy + r * 0.24f, cx + r * 0.68f, cy + r * 0.68f, linePaint)
            }
        }
    }
    // endregion

    // region 关于
    private fun drawAbout(canvas: Canvas) {
        drawDemon(canvas, x(0.5f), y(0.24f), s(0.12f), angry = false)
        textPaint.textSize = s(0.045f) * textScale
        canvas.drawText("恶魔轮盘 · 腕上版", x(0.5f), y(0.40f), textPaint)
        dimPaint.textSize = s(0.032f) * textScale
        canvas.drawText("版本 $APP_VERSION", x(0.5f), y(0.50f), dimPaint)
        canvas.drawText("开发者 $DEVELOPER", x(0.5f), y(0.56f), dimPaint)
        textPaint.textSize = s(0.028f) * textScale
        canvas.drawText("低内存 · WearOS 自适应 · 矢量绘制", x(0.5f), y(0.66f), textPaint)
        canvas.drawText("包名 com.devilroulette.wear", x(0.5f), y(0.71f), textPaint)
        button(canvas, Action.ABOUT_BACK, "返回", BTN_MAIN, 0.040f)
    }
    // endregion

    // region 交互
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_UP) return true
        val tx = event.x
        val ty = event.y
        for (i in actions.indices) {
            if (!actionVisible(actions[i])) continue
            if (rects[i].contains(tx, ty)) {
                handle(actions[i])
                invalidate()
                return true
            }
        }
        if (screen == Screen.GAME) {
            advance()
            invalidate()
        }
        return true
    }

    private fun actionVisible(action: Action): Boolean = when (screen) {
        Screen.MENU -> action == Action.MENU_START || action == Action.MENU_TUTORIAL || action == Action.MENU_ABOUT
        Screen.TUTORIAL -> action == Action.TUT_PREV || action == Action.TUT_NEXT || action == Action.TUT_BACK
        Screen.ABOUT -> action == Action.ABOUT_BACK
        Screen.GAME -> when (action) {
            Action.GAME_BACK, Action.ITEM0, Action.ITEM1, Action.ITEM2, Action.ITEM3, Action.ITEM4 -> true
            Action.SELF, Action.DEALER -> engine.phase == Phase.AIM && engine.turn == GameEngine.TURN_PLAYER
            Action.CONFIRM -> engine.phase != Phase.AIM
            else -> false
        }
    }

    private fun handle(action: Action) {
        sound.playClick()
        when (action) {
            Action.MENU_START -> {
                engine.reset()
                switchScreen(Screen.GAME)
            }
            Action.MENU_TUTORIAL -> {
                tutorialPage = 0
                switchScreen(Screen.TUTORIAL)
            }
            Action.MENU_ABOUT -> switchScreen(Screen.ABOUT)
            Action.ABOUT_BACK -> switchScreen(Screen.MENU)
            Action.TUT_PREV -> {
                if (tutorialPage > 0) {
                    tutorialPage--
                    relayout()
                } else {
                    switchScreen(Screen.MENU)
                }
            }
            Action.TUT_NEXT -> {
                if (tutorialPage < TUTORIAL_PAGES - 1) {
                    tutorialPage++
                    relayout()
                } else {
                    engine.reset()
                    switchScreen(Screen.GAME)
                }
            }
            Action.TUT_BACK -> switchScreen(Screen.MENU)
            Action.GAME_BACK -> switchScreen(Screen.MENU)
            Action.SELF -> {
                if (engine.phase == Phase.AIM && engine.turn == GameEngine.TURN_PLAYER) {
                    engine.fire(true)
                    afterFire()
                }
            }
            Action.DEALER -> {
                if (engine.phase == Phase.AIM && engine.turn == GameEngine.TURN_PLAYER) {
                    engine.fire(false)
                    afterFire()
                }
            }
            Action.CONFIRM -> advance()
            else -> {
                val index = action.ordinal - Action.ITEM0.ordinal
                if (index in itemTypes.indices &&
                    engine.phase == Phase.AIM &&
                    engine.turn == GameEngine.TURN_PLAYER &&
                    engine.useItem(itemTypes[index])
                ) {
                    sound.playItem()
                } else if (screen == Screen.GAME) {
                    advance()
                }
            }
        }
    }

    private fun advance() {
        when (engine.phase) {
            Phase.ROUND_INTRO -> {
                engine.beginRound()
                scheduleDealer()
            }
            Phase.RESULT -> {
                engine.acknowledgeResult()
                scheduleDealer()
            }
            Phase.GAME_OVER -> engine.reset()
            else -> Unit
        }
    }

    private fun afterFire() {
        if (engine.history.lastOrNull() == Shell.LIVE) {
            sound.playLiveShot()
            sound.playHit()
        } else {
            sound.playBlankShot()
        }
        if (engine.phase == Phase.GAME_OVER) {
            if (engine.player.alive) sound.playWin() else sound.playLose()
        }
        buzz(45)
        shakeUntil = System.currentTimeMillis() + 160L
        handler.postDelayed({ invalidate() }, 80L)
        scheduleDealer()
    }

    private fun scheduleDealer() {
        if (dealerScheduled) return
        if (engine.phase != Phase.AIM || engine.turn != GameEngine.TURN_DEALER) return
        dealerScheduled = true
        handler.postDelayed({
            dealerScheduled = false
            if (screen == Screen.GAME && engine.phase == Phase.AIM && engine.turn == GameEngine.TURN_DEALER) {
                engine.dealerAct()
                afterFire()
                invalidate()
            }
        }, 850L)
    }

    @Suppress("DEPRECATION")
    private fun buzz(ms: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(android.os.VibratorManager::class.java)
            manager?.defaultVibrator?.vibrate(
                android.os.VibrationEffect.createOneShot(ms, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
            )
        } else {
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
            vibrator?.vibrate(ms)
        }
    }

    fun onBack(): Boolean {
        if (screen != Screen.MENU) {
            sound.playClick()
            switchScreen(Screen.MENU)
            return true
        }
        return false
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        sound.release()
    }
    // endregion
}
