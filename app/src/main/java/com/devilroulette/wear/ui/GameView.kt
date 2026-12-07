package com.devilroulette.wear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.View
import com.devilroulette.wear.R
import com.devilroulette.wear.game.GameEngine
import com.devilroulette.wear.game.ItemType
import com.devilroulette.wear.game.Phase
import com.devilroulette.wear.game.Shell
import kotlin.math.max
import kotlin.math.min

/**
 * 纯 Canvas 游戏界面。
 *
 * 设计要点：
 * 1. 不使用任何图片资源，全部由基本图形绘制，位图内存接近 0。
 * 2. 所有 Paint / RectF / 数组在构造时预分配，onDraw 内不产生新对象。
 * 3. 采用 200x200 的虚拟坐标系，按可用安全半径整体缩放，
 *    因此同一套布局可覆盖 1.2 英寸小圆表到大屏手表和手机。
 * 4. 圆形屏幕通过 values-round / values-sw240dp-round 提供更大的安全边距，
 *    内容始终落在内切圆内，避开外缘与下巴。
 */
class GameView(context: Context) : View(context) {

    private val engine = GameEngine()
    private val handler = Handler(Looper.getMainLooper())

    private enum class Action {
        SELF, DEALER, CONFIRM,
        ITEM0, ITEM1, ITEM2, ITEM3, ITEM4
    }

    private val actions = Action.values()
    private val rects = Array(actions.size) { RectF() }

    // 虚拟坐标：原点在中心，可视圆半径 VIRTUAL_R
    private var cx = 0f
    private var cy = 0f
    private var scale = 1f
    private var textScale = 1f
    private var minControl = 0f
    private var shakeUntil = 0L
    private var dealerScheduled = false

    // region 预分配绘制资源
    private val bgPaint = Paint().apply { color = BG }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = RING
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hpPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val btnPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TEXT
        textAlign = Paint.Align.CENTER
    }
    private val smallTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TEXT_DIM
        textAlign = Paint.Align.CENTER
    }
    private val btnTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
    }

    private val itemTypes = ItemType.values()
    private val itemLabels = arrayOf("啤", "烟", "锯", "逆", "镜")
    private val itemXs = floatArrayOf(-84f, -42f, 0f, 42f, 84f)
    // endregion

    companion object {
        private const val VIRTUAL_R = 200f
        private val BG = 0xFF0B0B10.toInt()
        private val RING = 0xFF262630.toInt()
        private val TEXT = 0xFFF2F2F7.toInt()
        private val TEXT_DIM = 0xFFB4B4C0.toInt()
        private val LIVE = 0xFFE23B3B.toInt()
        private val BLANK = 0xFF35C08A.toInt()
        private val UNKNOWN = 0xFF4A4A5A.toInt()
        private val DEALER_TINT = 0xFF3D2A46.toInt()
        private val PLAYER_TINT = 0xFF26455C.toInt()
        private val BTN_SELF = 0xFF7A2E2E.toInt()
        private val BTN_DEALER = 0xFF8C3B3B.toInt()
        private val BTN_MAIN = 0xFFB02E2E.toInt()
        private val BTN_OFF = 0xFF23232D.toInt()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cx = w / 2f
        cy = h / 2f

        val margin = resources.getDimension(R.dimen.safe_margin)
        textScale = resources.getInteger(R.integer.text_scale_pct) / 100f
        minControl = resources.getDimension(R.dimen.control_min)

        val usableRadius = max(40f, min(w, h) / 2f - margin)
        scale = usableRadius / VIRTUAL_R
        ringPaint.strokeWidth = px(1.5f)
        layoutControls()
    }

    private fun px(v: Float): Float = v * scale
    private fun x(v: Float): Float = cx + v * scale
    private fun y(v: Float): Float = cy + v * scale

    private fun layoutControls() {
        setRect(Action.SELF, -48f, 150f, 94f, 44f)
        setRect(Action.DEALER, 48f, 150f, 94f, 44f)
        // 确认按钮放在顶部道具栏位置：非瞄准阶段道具栏隐藏，
        // 这样结果页不会被按钮盖住弹仓，玩家能看清刚打出的弹种。
        setRect(Action.CONFIRM, 0f, -156f, 150f, 44f)

        for (i in itemXs.indices) {
            val action = Action.ITEM0.ordinal + i
            val radius = px(17f)
            val ix = x(itemXs[i])
            val iy = y(-156f)
            rects[action].set(ix - radius, iy - radius, ix + radius, iy + radius)
        }
    }

    private fun setRect(action: Action, vx: Float, vy: Float, vw: Float, vh: Float) {
        // 在极小表盘上保证按钮不会小于资源声明的触控高度的 45%，同时不越出安全圆。
        val w = max(px(vw), minControl * 0.45f)
        val h = max(px(vh), minControl * 0.4f)
        val ax = x(vx)
        val ay = y(vy)
        rects[action.ordinal].set(ax - w / 2f, ay - h / 2f, ax + w / 2f, ay + h / 2f)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BG)
        canvas.save()
        if (System.currentTimeMillis() < shakeUntil) {
            val d = px(3f)
            canvas.translate(
                (Math.random().toFloat() * 2f - 1f) * d,
                (Math.random().toFloat() * 2f - 1f) * d
            )
        }
        drawContent(canvas)
        canvas.restore()
    }

    private fun drawContent(canvas: Canvas) {
        canvas.drawCircle(cx, cy, px(VIRTUAL_R) - px(2f), ringPaint)

        drawItems(canvas)
        drawFigure(canvas, -100f, engine.dealer.hp, "荷官", DEALER_TINT)
        drawShellRow(canvas, engine.history, 12f, knownAll = true, revealFirst = false)
        drawShellRow(canvas, engine.chamber, -18f, knownAll = false, revealFirst = engine.revealed)
        drawFigure(canvas, 70f, engine.player.hp, "你", PLAYER_TINT)

        smallTextPaint.textSize = px(11f) * textScale
        smallTextPaint.color = TEXT
        canvas.drawText(engine.message, cx, y(42f) + px(4f), smallTextPaint)

        when (engine.phase) {
            Phase.AIM -> drawAim(canvas)
            Phase.ROUND_INTRO -> drawConfirm(canvas, "开始第 ${engine.round} 局")
            Phase.RESULT -> drawConfirm(canvas, "继续")
            Phase.GAME_OVER -> drawConfirm(canvas, "再来一局")
        }
    }

    private fun drawFigure(canvas: Canvas, vy: Float, hp: Int, name: String, tint: Int) {
        val fy = y(vy)
        fillPaint.color = tint
        canvas.drawCircle(cx, fy, px(24f), fillPaint)

        // 眼睛
        fillPaint.color = BG
        canvas.drawCircle(x(-8f), fy - px(4f), px(3f), fillPaint)
        canvas.drawCircle(x(8f), fy - px(4f), px(3f), fillPaint)

        smallTextPaint.textSize = px(11f) * textScale
        smallTextPaint.color = TEXT
        canvas.drawText(name, cx, fy + px(38f), smallTextPaint)

        // 4 格血量
        for (i in 0 until GameEngine.MAX_HP) {
            hpPaint.color = if (i < hp) LIVE else UNKNOWN
            val hx = x((i - (GameEngine.MAX_HP - 1) / 2f) * 16f)
            canvas.drawCircle(hx, fy + px(56f), px(4.5f), hpPaint)
        }
    }

    private fun drawShellRow(
        canvas: Canvas,
        shells: List<Shell>,
        vy: Float,
        knownAll: Boolean,
        revealFirst: Boolean
    ) {
        if (shells.isEmpty()) return
        val step = px(20f)
        val startX = cx - (shells.size - 1) * step / 2f
        for (i in shells.indices) {
            val sx = startX + i * step
            val known = knownAll || (revealFirst && i == 0)
            fillPaint.color = when {
                !known -> UNKNOWN
                shells[i] == Shell.LIVE -> LIVE
                else -> BLANK
            }
            canvas.drawCircle(sx, y(vy), px(7f), fillPaint)
            if (!known) {
                smallTextPaint.textSize = px(9f) * textScale
                smallTextPaint.color = TEXT
                canvas.drawText("?", sx, y(vy) + px(3f), smallTextPaint)
            }
        }
    }

    private fun drawItems(canvas: Canvas) {
        if (engine.phase != Phase.AIM) return
        for (i in itemXs.indices) {
            val r = rects[Action.ITEM0.ordinal + i]
            val count = engine.items[itemTypes[i]] ?: 0
            btnPaint.color = if (count > 0) BTN_OFF else 0xFF171720.toInt()
            canvas.drawCircle(r.centerX(), r.centerY(), px(17f), btnPaint)

            smallTextPaint.textSize = px(11f) * textScale
            smallTextPaint.color = if (count > 0) TEXT else 0xFF55555F.toInt()
            canvas.drawText(itemLabels[i], r.centerX(), r.centerY() - px(1f), smallTextPaint)

            smallTextPaint.textSize = px(8f) * textScale
            smallTextPaint.color = if (count > 0) LIVE else 0xFF55555F.toInt()
            canvas.drawText("x$count", r.centerX(), r.centerY() + px(10f), smallTextPaint)
        }
    }

    private fun drawAim(canvas: Canvas) {
        if (engine.turn == GameEngine.TURN_DEALER) {
            textPaint.textSize = px(13f) * textScale
            textPaint.color = TEXT_DIM
            canvas.drawText("荷官行动中…", cx, y(150f) + px(5f), textPaint)
            return
        }
        drawButton(canvas, Action.SELF, "打自己", BTN_SELF)
        drawButton(canvas, Action.DEALER, "打荷官", BTN_DEALER)
    }

    private fun drawButton(canvas: Canvas, action: Action, label: String, color: Int) {
        val r = rects[action.ordinal]
        btnPaint.color = color
        canvas.drawRoundRect(r, px(10f), px(10f), btnPaint)
        btnTextPaint.textSize = px(13f) * textScale
        canvas.drawText(label, r.centerX(), r.centerY() + px(5f), btnTextPaint)
    }

    private fun drawConfirm(canvas: Canvas, label: String) {
        val r = rects[Action.CONFIRM.ordinal]
        btnPaint.color = BTN_MAIN
        canvas.drawRoundRect(r, px(12f), px(12f), btnPaint)
        btnTextPaint.textSize = px(14f) * textScale
        canvas.drawText(label, r.centerX(), r.centerY() + px(5f), btnTextPaint)
    }

    // region 交互
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_UP) return true

        val tx = event.x
        val ty = event.y
        for (i in actions.indices) {
            // 瞄准时道具栏占据顶部区域，确认按钮不参与命中，避免抢走道具点击。
            if (i == Action.CONFIRM.ordinal && engine.phase == Phase.AIM) continue
            if (rects[i].contains(tx, ty)) {
                handle(actions[i])
                invalidate()
                return true
            }
        }
        // 点空白处等同于确认，方便小表盘误触
        advance()
        invalidate()
        return true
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

    private fun handle(action: Action) {
        when (action) {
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
                    engine.turn == GameEngine.TURN_PLAYER
                ) {
                    engine.useItem(itemTypes[index])
                } else {
                    // 非玩家瞄准阶段点道具栏，等同于点确认，避免小表盘上出现"点了没反应"。
                    advance()
                }
            }
        }
    }

    private fun afterFire() {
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
            if (engine.phase == Phase.AIM && engine.turn == GameEngine.TURN_DEALER) {
                engine.dealerAct()
                afterFire()
                invalidate()
            }
        }, 850L)
    }

    @Suppress("DEPRECATION")
    private fun buzz(ms: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(VibratorManager::class.java)
            manager?.defaultVibrator?.vibrate(
                VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
            )
        } else {
            @Suppress("DEPRECATION")
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            vibrator?.vibrate(ms)
        }
    }

    /** 返回页由 Activity 调用，终局时按返回键可直接重开。 */
    fun onBack(): Boolean {
        if (engine.phase == Phase.GAME_OVER) {
            engine.reset()
            invalidate()
            return true
        }
        return false
    }
    // endregion
}
