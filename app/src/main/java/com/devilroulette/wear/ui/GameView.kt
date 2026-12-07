package com.devilroulette.wear.ui

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import com.devilroulette.wear.R
import com.devilroulette.wear.game.GameEngine
import com.devilroulette.wear.game.ItemType
import com.devilroulette.wear.game.Phase
import com.devilroulette.wear.game.Shell
import com.devilroulette.wear.net.GameSnapshot
import com.devilroulette.wear.net.GameStateCodec
import com.devilroulette.wear.net.HostInfo
import com.devilroulette.wear.net.NetRole
import com.devilroulette.wear.net.NetSession
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.PI

/**
 * 游戏主视图：菜单 / 教程 / 对局 / 关于 / 联机 / 设置 六个页面。
 *
 * v0.1.3b 起支持局域网双人联机：
 * - 房主运行权威规则引擎，通过 TCP 广播状态快照；访客只发送动作并渲染快照。
 * - 访客扮演荷官位，双方各有独立道具池。
 * - 发现走 UDP 定向广播，同一 Wi-Fi 或一方热点即可，无第三方依赖。
 */
class GameView(context: Context) : View(context), NetSession.Listener {

    private enum class Screen { MENU, TUTORIAL, GAME, ABOUT, NETWORK, SETTINGS }
    private enum class Action {
        MENU_START, MENU_NETWORK, MENU_TUTORIAL, MENU_SETTINGS, MENU_ABOUT,
        TUT_PREV, TUT_NEXT, TUT_BACK,
        ABOUT_BACK,
        SET_SOUND, SET_VIBRATE, SET_NICK, SET_DIFFICULTY, SET_BG, SET_ABOUT, SET_BACK,
        NET_HOST, NET_JOIN, NET_BACK, NET_HOST0, NET_HOST1, NET_HOST2, NET_HOST3,
        GAME_BACK, SELF, DEALER, CONFIRM,
        ITEM0, ITEM1, ITEM2, ITEM3, ITEM4
    }

    private data class VS(
        val phase: Phase,
        val round: Int,
        val turn: Int,
        val playerHp: Int,
        val dealerHp: Int,
        val playerMaxHp: Int,
        val dealerMaxHp: Int,
        val message: String,
        val chamber: List<Shell>,
        val history: List<Shell>,
        val revealed: Boolean,
        val sawArmed: Boolean,
        val myItems: IntArray,
        val opponentItems: IntArray
    )

    private val engine = GameEngine()
    private val sound = SoundManager(context)
    private val settings = SettingsStore(context)
    private val net = NetSession(context, this)
    private val handler = Handler(Looper.getMainLooper())

    private var screen = Screen.MENU
    private var tutorialPage = 0

    private var netRole = NetRole.NONE
    private var snapshot: GameSnapshot? = null
    private var netStatus = "未连接"
    private var discovered: List<HostInfo> = emptyList()
    private var seq = 0

    private var contentLeft = 0f
    private var contentTop = 0f
    private var contentW = 1f
    private var contentH = 1f
    private var unit = 1f
    private var textScale = 1f
    private var minHit = 40f

    private var shakeUntil = 0L
    private var dealerScheduled = false

    private var flashStart = 0L
    private var flashDuration = 420L
    private var flashMaxAlpha = 150

    private var playerFallStart = 0L
    private var dealerFallStart = 0L

    private var fxType: ItemType? = null
    private var fxStart = 0L

    private var animEnd = 0L
    private var ticking = false
    private val ticker = object : Runnable {
        override fun run() {
            invalidate()
            if (System.currentTimeMillis() < animEnd) {
                handler.postDelayed(this, 32L)
            } else {
                ticking = false
            }
        }
    }

    private val actions = Action.values()
    private val rects = Array(actions.size) { RectF() }
    private val hitRect = RectF()

    // region 预分配绘制对象，onDraw 内零分配
    private val bgPaint = Paint()
    private val feltPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val woodPaint = Paint(Paint.ANTI_ALIAS_FLAG)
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
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val tmpRect = RectF()

    private val itemTypes = ItemType.values()
    private val itemXs = floatArrayOf(0.10f, 0.30f, 0.50f, 0.70f, 0.90f)
    // endregion

    companion object {
        const val APP_VERSION = "v1.0.0"
        const val APP_NAME = "恶魔轻量转盘"
        const val DEVELOPER = "巴西烤龟 & WorkBuddy"
        private const val TUTORIAL_PAGES = 4
        private const val FX_DURATION = 780L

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

    init {
        sound.enabled = settings.soundOn
        applyTheme()
    }

    // region 生命周期与自适应布局
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val margin = resources.getDimension(R.dimen.safe_margin)
        minHit = resources.getDimension(R.dimen.control_min)
        textScale = resources.getInteger(R.integer.text_scale_pct) / 100f

        val usableW = max(1f, w - 2f * margin)
        val usableH = max(1f, h - 2f * margin)

        if (abs(w - h) < h * 0.12f) {
            val r = min(w, h) / 2f - margin
            val side = min(usableW, min(usableH, r * 1.414f))
            contentW = side
            contentH = side
        } else {
            contentW = usableW
            contentH = usableH
        }
        contentLeft = (w - contentW) / 2f
        contentTop = (h - contentH) / 2f
        unit = min(contentW, contentH)
        linePaint.strokeWidth = max(1f, unit * 0.006f)
        applyTheme()
        relayout()
    }

    private fun x(u: Float): Float = contentLeft + u * contentW
    private fun y(v: Float): Float = contentTop + v * contentH
    private fun s(v: Float): Float = v * unit

    private fun relayout() {
        when (screen) {
            Screen.MENU -> {
                setNorm(Action.MENU_START, 0.5f, 0.59f, 0.64f, 0.068f)
                setNorm(Action.MENU_NETWORK, 0.5f, 0.68f, 0.64f, 0.068f)
                setNorm(Action.MENU_TUTORIAL, 0.5f, 0.77f, 0.64f, 0.068f)
                setNorm(Action.MENU_SETTINGS, 0.5f, 0.86f, 0.64f, 0.068f)
                setNorm(Action.MENU_ABOUT, 0.5f, 0.95f, 0.34f, 0.060f)
            }
            Screen.TUTORIAL -> {
                setNorm(Action.TUT_PREV, 0.22f, 0.91f, 0.28f, 0.075f)
                setNorm(Action.TUT_NEXT, 0.56f, 0.91f, 0.28f, 0.075f)
                setNorm(Action.TUT_BACK, 0.86f, 0.91f, 0.20f, 0.075f)
            }
            Screen.ABOUT -> setNorm(Action.ABOUT_BACK, 0.5f, 0.91f, 0.42f, 0.075f)
            Screen.SETTINGS -> {
                setNorm(Action.SET_SOUND, 0.5f, 0.19f, 0.72f, 0.070f)
                setNorm(Action.SET_VIBRATE, 0.5f, 0.29f, 0.72f, 0.070f)
                setNorm(Action.SET_NICK, 0.5f, 0.39f, 0.72f, 0.070f)
                setNorm(Action.SET_DIFFICULTY, 0.5f, 0.49f, 0.72f, 0.070f)
                setNorm(Action.SET_BG, 0.5f, 0.59f, 0.72f, 0.070f)
                setNorm(Action.SET_ABOUT, 0.5f, 0.70f, 0.56f, 0.065f)
                setNorm(Action.SET_BACK, 0.5f, 0.87f, 0.42f, 0.070f)
            }
            Screen.NETWORK -> {
                setNorm(Action.NET_HOST, 0.5f, 0.70f, 0.62f, 0.075f)
                setNorm(Action.NET_JOIN, 0.5f, 0.80f, 0.62f, 0.070f)
                setNorm(Action.NET_BACK, 0.5f, 0.91f, 0.42f, 0.070f)
                val rows = arrayOf(Action.NET_HOST0, Action.NET_HOST1, Action.NET_HOST2, Action.NET_HOST3)
                for (i in rows.indices) setNorm(rows[i], 0.5f, 0.38f + i * 0.075f, 0.88f, 0.060f)
            }
            Screen.GAME -> {
                setNorm(Action.GAME_BACK, 0.08f, 0.05f, 0.16f, 0.060f)
                setNorm(Action.SELF, 0.27f, 0.91f, 0.42f, 0.085f)
                setNorm(Action.DEALER, 0.73f, 0.91f, 0.42f, 0.085f)
                setNorm(Action.CONFIRM, 0.5f, 0.91f, 0.66f, 0.085f)
                val r = min(s(0.052f), contentW * 0.085f)
                for (i in itemXs.indices) {
                    val ix = x(itemXs[i])
                    val iy = y(0.78f)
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

    // region 当前视图数据：主机读引擎，访客读快照
    private fun itemCounts(map: Map<ItemType, Int>): IntArray {
        val arr = IntArray(itemTypes.size)
        for ((t, count) in map) arr[t.ordinal] = count
        return arr
    }

    private fun vs(): VS {
        val snap = snapshot
        if (netRole == NetRole.GUEST && snap != null) {
            return VS(
                phase = Phase.values()[snap.phase.coerceIn(0, Phase.values().size - 1)],
                round = snap.round,
                turn = snap.turn,
                playerHp = snap.playerHp,
                dealerHp = snap.dealerHp,
                playerMaxHp = snap.playerMaxHp,
                dealerMaxHp = snap.dealerMaxHp,
                message = snap.message,
                chamber = GameStateCodec.shells(snap, 0),
                history = GameStateCodec.shells(snap, 1),
                revealed = snap.revealed,
                sawArmed = snap.sawArmed,
                myItems = snap.itemsDealer,
                opponentItems = snap.itemsPlayer
            )
        }
        return VS(
            phase = engine.phase,
            round = engine.round,
            turn = engine.turn,
            playerHp = engine.player.hp,
            dealerHp = engine.dealer.hp,
            playerMaxHp = engine.playerMaxHp,
            dealerMaxHp = engine.dealerMaxHp,
            message = engine.message,
            chamber = engine.chamber,
            history = engine.history,
            revealed = engine.revealed,
            sawArmed = engine.sawArmed,
            myItems = itemCounts(engine.items),
            opponentItems = itemCounts(engine.dealerItems)
        )
    }

    private fun myTurn(st: VS): Boolean {
        val myRole = if (netRole == NetRole.GUEST) GameEngine.TURN_DEALER else GameEngine.TURN_PLAYER
        return st.phase == Phase.AIM && st.turn == myRole
    }
    // endregion

    override fun onDraw(canvas: Canvas) {
        drawTable(canvas)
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
            Screen.GAME -> {
                drawGame(canvas)
                drawFx(canvas)
            }
            Screen.ABOUT -> drawAbout(canvas)
            Screen.NETWORK -> drawNetwork(canvas)
            Screen.SETTINGS -> drawSettings(canvas)
        }
        canvas.restore()

        val fp = flashProgress()
        if (fp > 0f) {
            val alpha = (flashMaxAlpha * fp).toInt() shl 24
            canvas.drawColor(alpha or 0x00FF0000)
        }
    }

    private fun button(canvas: Canvas, action: Action, text: String, color: Int, size: Float = 0.045f) {
        val r = rects[action.ordinal]
        buttonPaint.color = color
        canvas.drawRoundRect(r, s(0.025f), s(0.025f), buttonPaint)
        buttonTextPaint.textSize = s(size) * textScale
        canvas.drawText(text, r.centerX(), r.centerY() + s(0.014f), buttonTextPaint)
    }

    // region 主题背景（三套，全部矢量绘制，无位图）
    private fun applyTheme() {
        if (width <= 0 || height <= 0) return
        val inner: Int
        val outer: Int
        when (settings.background) {
            0 -> { inner = 0xFF3A1018.toInt(); outer = BG }
            1 -> { inner = 0xFF4A080C.toInt(); outer = 0xFF080306.toInt() }
            else -> { inner = 0xFF12352B.toInt(); outer = 0xFF050C0A.toInt() }
        }
        bgPaint.shader = RadialGradient(
            width / 2f, height * 0.40f, max(width, height) * 0.78f,
            inner, outer, Shader.TileMode.CLAMP
        )
    }

    private fun drawTable(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        when (settings.background) {
            0 -> drawFeltTheme(canvas, 0xFF241318.toInt(), 0xFF3A1018.toInt(), 0xFF8A3038.toInt(), false)
            1 -> drawInfernoTheme(canvas)
            else -> drawFeltTheme(canvas, 0xFF2A1A0C.toInt(), 0xFF12352B.toInt(), 0xFFB08A3C.toInt(), true)
        }
    }

    private fun drawFrame(canvas: Canvas, wood: Int, felt: Int, trim: Int) {
        val pad = unit * 0.045f
        tmpRect.set(
            contentLeft - pad, contentTop - pad,
            contentLeft + contentW + pad, contentTop + contentH + pad
        )
        woodPaint.color = wood
        canvas.drawRoundRect(tmpRect, unit * 0.10f, unit * 0.10f, woodPaint)
        tmpRect.inset(unit * 0.022f, unit * 0.022f)
        feltPaint.color = felt
        canvas.drawRoundRect(tmpRect, unit * 0.09f, unit * 0.09f, feltPaint)
        linePaint.color = trim
        linePaint.strokeWidth = max(1f, unit * 0.005f)
        canvas.drawRoundRect(tmpRect, unit * 0.09f, unit * 0.09f, linePaint)
    }

    /** 红绒赌桌 / 黄金赌场：木框 + 台呢 + 筹码 + 扑克。 */
    private fun drawFeltTheme(canvas: Canvas, wood: Int, felt: Int, trim: Int, gold: Boolean) {
        drawFrame(canvas, wood, felt, trim)
        if (gold) drawWheel(canvas) else drawPentagram(canvas)
        drawChips(canvas)
        drawCards(canvas)
        if (gold) {
            drawGoldSparks(canvas)
        } else {
            drawBlood(canvas)
            drawCandles(canvas)
        }
    }

    /** 血月地狱：血月、恶魔角、锁链与余烬。 */
    private fun drawInfernoTheme(canvas: Canvas) {
        drawFrame(canvas, 0xFF1A0A0C.toInt(), 0xFF2A0A10.toInt(), 0xFF8A2028.toInt())
        val cx = x(0.5f)
        val cy = y(0.31f)
        fxPaint.color = 0x55FF3A1E.toInt()
        canvas.drawCircle(cx, cy, s(0.24f), fxPaint)
        fillPaint.color = 0xFFB42326.toInt()
        canvas.drawCircle(cx, cy, s(0.16f), fillPaint)
        fillPaint.color = 0xFF5A1015.toInt()
        canvas.drawCircle(cx - s(0.04f), cy - s(0.03f), s(0.030f), fillPaint)
        canvas.drawCircle(cx + s(0.05f), cy + s(0.02f), s(0.020f), fillPaint)

        // 恶魔角剪影
        fillPaint.color = 0xFF1B070A.toInt()
        path.reset()
        path.moveTo(cx - s(0.15f), cy - s(0.08f))
        path.quadTo(cx - s(0.30f), cy - s(0.34f), cx - s(0.34f), cy - s(0.10f))
        path.quadTo(cx - s(0.26f), cy - s(0.20f), cx - s(0.11f), cy - s(0.02f))
        path.close()
        path.moveTo(cx + s(0.15f), cy - s(0.08f))
        path.quadTo(cx + s(0.30f), cy - s(0.34f), cx + s(0.34f), cy - s(0.10f))
        path.quadTo(cx + s(0.26f), cy - s(0.20f), cx + s(0.11f), cy - s(0.02f))
        path.close()
        canvas.drawPath(path, fillPaint)

        // 锁链
        linePaint.color = 0x66B9AFA0.toInt()
        linePaint.strokeWidth = max(1f, unit * 0.010f)
        canvas.drawLine(x(0.02f), y(0.05f), x(0.28f), y(0.22f), linePaint)
        canvas.drawLine(x(0.98f), y(0.05f), x(0.72f), y(0.22f), linePaint)
        linePaint.strokeWidth = max(1f, unit * 0.005f)
        drawBlood(canvas)
        drawEmbers(canvas)
    }

    /** 黄金赌场的轮盘圈。 */
    private fun drawWheel(canvas: Canvas) {
        val cx = x(0.5f)
        val cy = y(0.48f)
        val r = s(0.29f)
        linePaint.color = 0x44D6C05A.toInt()
        linePaint.strokeWidth = max(1f, unit * 0.006f)
        canvas.drawCircle(cx, cy, r, linePaint)
        canvas.drawCircle(cx, cy, r * 0.72f, linePaint)
        for (i in 0 until 8) {
            val a = i * PI / 4f
            canvas.drawLine(
                cx + cos(a).toFloat() * r * 0.72f, cy + sin(a).toFloat() * r * 0.72f,
                cx + cos(a).toFloat() * r, cy + sin(a).toFloat() * r, linePaint
            )
        }
        fxPaint.color = 0x33D6C05A.toInt()
        canvas.drawCircle(cx, cy, r * 0.18f, fxPaint)
    }

    private fun drawGoldSparks(canvas: Canvas) {
        fillPaint.color = 0x88D6C05A.toInt()
        for (i in 0 until 6) {
            val u = 0.10f + (i % 3) * 0.40f
            val v = 0.30f + (i / 3) * 0.42f
            canvas.drawCircle(x(u), y(v), s(0.006f), fillPaint)
        }
    }

    private fun drawEmbers(canvas: Canvas) {
        fillPaint.color = 0x99FF7A2C.toInt()
        for (i in 0 until 8) {
            val u = 0.08f + (i % 4) * 0.28f
            val v = 0.42f + (i / 4) * 0.30f
            canvas.drawCircle(x(u), y(v), s(0.004f + (i % 3) * 0.002f), fillPaint)
        }
    }

    private fun drawPentagram(canvas: Canvas) {
        val cx = x(0.5f)
        val cy = y(0.48f)
        val r = s(0.29f)
        linePaint.color = 0x2AFFFFFF.toInt()
        path.reset()
        for (i in 0..5) {
            val a = -PI / 2 + i * 2 * PI / 5
            val px = cx + cos(a).toFloat() * r
            val py = cy + sin(a).toFloat() * r
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        canvas.drawPath(path, linePaint)
    }

    private fun drawChips(canvas: Canvas) {
        val spots = floatArrayOf(0.13f, 0.15f, 0.87f, 0.15f, 0.13f, 0.63f, 0.87f, 0.63f)
        val colors = intArrayOf(0xFFD6C05A.toInt(), 0xFF3C6FA8.toInt(), 0xFF9A2C34.toInt(), 0xFFD6C05A.toInt())
        val r = s(0.032f)
        for (i in 0 until 4) {
            val cx = x(spots[i * 2])
            val cy = y(spots[i * 2 + 1])
            fillPaint.color = colors[i]
            canvas.drawCircle(cx, cy, r, fillPaint)
            linePaint.color = 0xFFFFFFFF.toInt()
            linePaint.strokeWidth = max(1f, r * 0.18f)
            canvas.drawCircle(cx, cy, r * 0.62f, linePaint)
            fillPaint.color = 0xFFF2F2F7.toInt()
            canvas.drawCircle(cx, cy, r * 0.14f, fillPaint)
        }
    }

    private fun drawCards(canvas: Canvas) {
        drawCard(canvas, 0.18f, 0.56f, -18f, 0xFFE23B3B.toInt())
        drawCard(canvas, 0.82f, 0.56f, 16f, 0xFF202028.toInt())
    }

    private fun drawCard(canvas: Canvas, u: Float, v: Float, deg: Float, mark: Int) {
        val w = s(0.075f)
        val h = s(0.105f)
        canvas.save()
        canvas.rotate(deg, x(u), y(v))
        tmpRect.set(x(u) - w / 2f, y(v) - h / 2f, x(u) + w / 2f, y(v) + h / 2f)
        fillPaint.color = 0xFFEDE8DE.toInt()
        canvas.drawRoundRect(tmpRect, s(0.008f), s(0.008f), fillPaint)
        fillPaint.color = mark
        canvas.drawCircle(x(u), y(v) - h * 0.12f, s(0.014f), fillPaint)
        buttonTextPaint.color = mark
        buttonTextPaint.textSize = s(0.036f) * textScale
        canvas.drawText("A", x(u), y(v) + h * 0.30f, buttonTextPaint)
        buttonTextPaint.color = 0xFFFFFFFF.toInt()
        canvas.restore()
    }

    private fun drawBlood(canvas: Canvas) {
        fxPaint.color = 0x55220B10.toInt()
        val spots = floatArrayOf(0.24f, 0.82f, 0.31f, 0.86f, 0.78f, 0.79f, 0.85f, 0.83f)
        for (i in 0 until 4) {
            val cx = x(spots[i * 2])
            val cy = y(spots[i * 2 + 1])
            tmpRect.set(cx - s(0.035f), cy - s(0.012f), cx + s(0.035f), cy + s(0.012f))
            canvas.drawOval(tmpRect, fxPaint)
        }
    }

    private fun drawCandles(canvas: Canvas) {
        for (u in floatArrayOf(0.055f, 0.945f)) {
            val cx = x(u)
            val cy = y(0.32f)
            fillPaint.color = 0xFFD8CBB0.toInt()
            tmpRect.set(cx - s(0.012f), cy - s(0.045f), cx + s(0.012f), cy + s(0.045f))
            canvas.drawRoundRect(tmpRect, s(0.004f), s(0.004f), fillPaint)
            fillPaint.color = 0xFFFFB03C.toInt()
            tmpRect.set(cx - s(0.014f), cy - s(0.085f), cx + s(0.014f), cy - s(0.048f))
            canvas.drawOval(tmpRect, fillPaint)
            fxPaint.color = 0x66FF9A3C.toInt()
            canvas.drawCircle(cx, cy - s(0.065f), s(0.045f), fxPaint)
        }
    }
    // endregion

    // region 主菜单
    private fun drawMenu(canvas: Canvas) {
        drawDemon(canvas, x(0.5f), y(0.23f), s(0.125f), angry = false)
        dimPaint.textSize = s(0.032f) * textScale
        canvas.drawText("恶 魔 轻 量", x(0.5f), y(0.385f), dimPaint)
        textPaint.textSize = s(0.055f) * textScale
        canvas.drawText("转 盘", x(0.5f), y(0.44f), textPaint)
        dimPaint.textSize = s(0.026f) * textScale
        canvas.drawText(APP_VERSION, x(0.5f), y(0.485f), dimPaint)

        button(canvas, Action.MENU_START, "开始游戏", BTN_MAIN, 0.040f)
        button(canvas, Action.MENU_NETWORK, "联机对战", 0xFF2F5E7A.toInt(), 0.040f)
        button(canvas, Action.MENU_TUTORIAL, "新手教程", BTN_ALT, 0.038f)
        button(canvas, Action.MENU_SETTINGS, "设置", BTN_ALT, 0.036f)
        button(canvas, Action.MENU_ABOUT, "关于", BTN_OFF, 0.028f)
    }
    // endregion

    // region 新手教程
    private val tutorialTitles = arrayOf("目标", "开枪", "道具", "胜负")
    private val tutorialLines = arrayOf(
        arrayOf("让对手先倒下，", "别让自己先没血。"),
        arrayOf("选打自己或打对手。", "空弹安全，", "空弹打自己可继续。"),
        arrayOf("啤酒拆弹，香烟回血，", "手锯双倍，逆转变弹，", "放大镜看下一发。"),
        arrayOf("弹仓打空会重新装弹", "并逐局加难。", "难度 6 档，最高档只有 2 命。")
    )
    private val difficultyNames = arrayOf(
        "难度 1 · 新手", "难度 2 · 轻松", "难度 3 · 标准",
        "难度 4 · 困难", "难度 5 · 噩梦", "难度 6 · 地狱(2命)"
    )
    private val backgroundNames = arrayOf("背景 · 红绒赌桌", "背景 · 血月地狱", "背景 · 黄金赌场")

    private fun drawTutorial(canvas: Canvas) {
        textPaint.textSize = s(0.048f) * textScale
        canvas.drawText("新手教程 ${tutorialPage + 1}/$TUTORIAL_PAGES", x(0.5f), y(0.09f), textPaint)
        dimPaint.textSize = s(0.040f) * textScale
        canvas.drawText(tutorialTitles[tutorialPage], x(0.5f), y(0.16f), dimPaint)

        drawTutorialArt(canvas, tutorialPage)

        textPaint.textSize = s(0.032f) * textScale
        val lines = tutorialLines[tutorialPage]
        for (i in lines.indices) {
            canvas.drawText(lines[i], x(0.5f), y(0.57f + i * 0.062f), textPaint)
        }

        val prev = if (tutorialPage > 0) "上一页" else "返回"
        button(canvas, Action.TUT_PREV, prev, BTN_ALT, 0.036f)
        button(canvas, Action.TUT_NEXT, "下一页", BTN_MAIN, 0.036f)
        button(canvas, Action.TUT_BACK, "退出", BTN_ALT, 0.032f)
    }

    private fun drawTutorialArt(canvas: Canvas, page: Int) {
        when (page) {
            0 -> {
                drawDemon(canvas, x(0.28f), y(0.33f), s(0.080f), angry = true)
                drawPlayer(canvas, x(0.72f), y(0.33f), s(0.065f), 4)
                drawHp(canvas, x(0.28f), y(0.45f), s(0.010f), 2, 4)
                drawHp(canvas, x(0.72f), y(0.45f), s(0.010f), 4, 4)
            }
            1 -> {
                drawShell(canvas, x(0.35f), y(0.32f), s(0.030f), Shell.LIVE, true)
                drawShell(canvas, x(0.65f), y(0.32f), s(0.030f), Shell.BLANK, true)
                drawDemoButton(canvas, 0.30f, 0.44f, 0.34f, "打自己")
                drawDemoButton(canvas, 0.70f, 0.44f, 0.34f, "打对手")
            }
            2 -> {
                for (i in itemXs.indices) {
                    drawItemIcon(canvas, itemTypes[i], x(itemXs[i]), y(0.34f), s(0.048f), true)
                }
            }
            3 -> {
                val shells = arrayOf(Shell.LIVE, Shell.BLANK, Shell.LIVE, Shell.BLANK)
                val step = s(0.075f)
                for (i in shells.indices) {
                    drawShell(canvas, x(0.5f) + (i - 1.5f) * step, y(0.33f), s(0.028f), shells[i], true)
                }
                drawHp(canvas, x(0.5f), y(0.46f), s(0.014f), 2, 4)
            }
        }
    }

    private fun drawDemoButton(canvas: Canvas, u: Float, v: Float, wf: Float, text: String) {
        val w = contentW * wf
        val h = s(0.072f)
        tmpRect.set(x(u) - w / 2f, y(v) - h / 2f, x(u) + w / 2f, y(v) + h / 2f)
        buttonPaint.color = BTN_MAIN
        canvas.drawRoundRect(tmpRect, s(0.02f), s(0.02f), buttonPaint)
        buttonTextPaint.textSize = s(0.030f) * textScale
        canvas.drawText(text, x(u), y(v) + s(0.012f), buttonTextPaint)
    }
    // endregion

    // region 对局界面
    private fun drawGame(canvas: Canvas) {
        val st = vs()
        button(canvas, Action.GAME_BACK, "菜单", BTN_ALT, 0.027f)

        dimPaint.textSize = s(0.024f) * textScale
        dimPaint.color = DEMON_EYE
        val roleText = when (netRole) {
            NetRole.HOST -> "房主 · 玩家位"
            NetRole.GUEST -> "访客 · 荷官位"
            else -> "单机"
        }
        canvas.drawText(roleText, x(0.5f), y(0.055f), dimPaint)
        dimPaint.color = TEXT_DIM

        drawDealerFigure(canvas, st)
        drawHp(canvas, x(0.5f), y(0.28f), s(0.011f), st.dealerHp, st.dealerMaxHp)

        drawShellRow(canvas, st.history, 0.38f, true, false)
        drawShellRow(canvas, st.chamber, 0.45f, false, st.revealed)

        textPaint.textSize = s(0.030f) * textScale
        canvas.drawText(st.message, x(0.5f), y(0.54f), textPaint)

        drawPlayerFigure(canvas, st)
        drawHp(canvas, x(0.5f), y(0.69f), s(0.011f), st.playerHp, st.playerMaxHp)

        drawItemTray(canvas, st)

        when (st.phase) {
            Phase.AIM -> {
                if (!myTurn(st)) {
                    textPaint.textSize = s(0.030f) * textScale
                    canvas.drawText(if (netRole == NetRole.GUEST) "房主行动中…" else "对手行动中…", x(0.5f), y(0.91f), textPaint)
                } else {
                    button(canvas, Action.SELF, "打自己", BTN_SELF, 0.036f)
                    button(canvas, Action.DEALER, if (netRole == NetRole.GUEST) "打对手" else "打荷官", BTN_DEALER, 0.036f)
                }
            }
            Phase.ROUND_INTRO -> button(canvas, Action.CONFIRM, "开始第 ${st.round} 局", BTN_MAIN, 0.034f)
            Phase.RESULT -> button(canvas, Action.CONFIRM, "继续", BTN_MAIN, 0.034f)
            Phase.GAME_OVER -> button(canvas, Action.CONFIRM, "再来一局", BTN_MAIN, 0.034f)
        }
    }

    private fun drawDealerFigure(canvas: Canvas, st: VS) {
        val cx = x(0.5f)
        val cy = y(0.19f)
        val r = s(0.075f)
        val p = fallProgress(dealerFallStart)
        if (p <= 0f) {
            drawDemon(canvas, cx, cy, r, angry = st.phase == Phase.RESULT || st.phase == Phase.GAME_OVER)
            return
        }
        canvas.save()
        canvas.translate(0f, s(0.06f) * p)
        canvas.rotate(-72f * p, cx, cy)
        drawDemon(canvas, cx, cy, r, angry = true)
        drawCrossEyes(canvas, cx, cy, r)
        canvas.restore()
        drawDust(canvas, cx, y(0.27f), p)
    }

    private fun drawPlayerFigure(canvas: Canvas, st: VS) {
        val cx = x(0.5f)
        val cy = y(0.62f)
        val r = s(0.055f)
        val p = fallProgress(playerFallStart)
        if (p <= 0f) {
            drawPlayer(canvas, cx, cy, r, st.playerHp)
            return
        }
        canvas.save()
        canvas.translate(0f, s(0.04f) * p)
        canvas.rotate(72f * p, cx, cy)
        drawPlayer(canvas, cx, cy, r, 0)
        drawCrossEyes(canvas, cx, cy, r * 0.8f)
        canvas.restore()
        drawDust(canvas, cx, y(0.68f), p)
    }

    private fun drawCrossEyes(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        linePaint.color = TEXT
        linePaint.strokeWidth = max(1f, r * 0.09f)
        val d = r * 0.12f
        for (ex in floatArrayOf(cx - r * 0.34f, cx + r * 0.34f)) {
            val ey = cy - r * 0.20f
            canvas.drawLine(ex - d, ey - d, ex + d, ey + d, linePaint)
            canvas.drawLine(ex - d, ey + d, ex + d, ey - d, linePaint)
        }
    }

    private fun drawDust(canvas: Canvas, cx: Float, cy: Float, p: Float) {
        fxPaint.color = 0x66B9AFA0.toInt()
        for (i in -1..1) {
            val rr = s(0.018f) * (0.6f + p * 0.7f)
            canvas.drawCircle(cx + i * s(0.035f), cy + abs(i) * s(0.006f), rr, fxPaint)
        }
    }

    private fun drawItemTray(canvas: Canvas, st: VS) {
        if (st.phase != Phase.AIM) return
        for (i in itemXs.indices) {
            val r = rects[Action.ITEM0.ordinal + i]
            val count = if (i < st.myItems.size) st.myItems[i] else 0
            buttonPaint.color = if (count > 0) BTN_ALT else BTN_OFF
            val radius = min(s(0.052f), contentW * 0.085f)
            canvas.drawCircle(r.centerX(), r.centerY(), radius, buttonPaint)
            drawItemIcon(canvas, itemTypes[i], r.centerX(), r.centerY(), radius * 0.68f, count > 0)

            dimPaint.textSize = s(0.020f) * textScale
            dimPaint.color = if (count > 0) LIVE else 0xFF666672.toInt()
            canvas.drawText("x$count", r.centerX() + radius * 0.8f, r.centerY() - radius * 0.8f, dimPaint)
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

    private fun drawShellRow(canvas: Canvas, list: List<Shell>, v: Float, knownAll: Boolean, revealFirst: Boolean) {
        if (list.isEmpty()) return
        val step = s(0.062f)
        val startX = x(0.5f) - (list.size - 1) * step / 2f
        for (i in list.indices) {
            val known = knownAll || (revealFirst && i == 0)
            drawShell(canvas, startX + i * step, y(v), s(0.024f), list[i], known)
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

    // region 道具专属拟真特效
    private fun drawFx(canvas: Canvas) {
        val type = fxType ?: return
        val elapsed = System.currentTimeMillis() - fxStart
        if (elapsed < 0L || elapsed > FX_DURATION) return
        val p = elapsed.toFloat() / FX_DURATION
        when (type) {
            ItemType.BEER -> fxBeer(canvas, p)
            ItemType.CIGARETTE -> fxCigarette(canvas, p)
            ItemType.SAW -> fxSaw(canvas, p)
            ItemType.INVERTER -> fxInverter(canvas, p)
            ItemType.GLASS -> fxGlass(canvas, p)
        }
    }

    private fun fxLabel(canvas: Canvas, text: String, p: Float) {
        val a = (200 * (1f - p)).toInt()
        fxPaint.color = (max(0, a) shl 24) or 0xFFFFD9A0.toInt()
        textPaint.color = fxPaint.color
        textPaint.textSize = s(0.032f) * textScale
        canvas.drawText(text, x(0.5f), y(0.60f) - s(0.03f) * p, textPaint)
        textPaint.color = TEXT
    }

    private fun fxBeer(canvas: Canvas, p: Float) {
        val bx = x(0.22f) - s(0.10f) * p
        val by = y(0.42f) + s(0.05f) * p
        canvas.save()
        canvas.translate(bx, by)
        canvas.rotate(-70f * p)
        fillPaint.color = 0xFFD6A441.toInt()
        tmpRect.set(-s(0.024f), -s(0.055f), s(0.024f), s(0.055f))
        canvas.drawRoundRect(tmpRect, s(0.006f), s(0.006f), fillPaint)
        fillPaint.color = 0xFFF2E9D8.toInt()
        tmpRect.set(-s(0.014f), -s(0.080f), s(0.014f), -s(0.052f))
        canvas.drawRect(tmpRect, fillPaint)
        canvas.restore()

        val sx = x(0.5f) - s(0.32f) * p
        val sy = y(0.45f) - sin(PI * p).toFloat() * s(0.13f)
        drawShell(canvas, sx, sy, s(0.020f), Shell.BLANK, true)

        fxPaint.color = 0xCCFFFFFF.toInt()
        for (i in 0..3) {
            val a = i * 1.7f + p * 2.2f
            canvas.drawCircle(
                bx + sin(a) * s(0.035f),
                by - s(0.09f) - (p * s(0.12f) + i * s(0.012f)),
                s(0.006f) * (1f - p * 0.5f), fxPaint
            )
        }
        fxLabel(canvas, "啤酒 · 弹壳飞出", p)
    }

    private fun fxCigarette(canvas: Canvas, p: Float) {
        val cx = x(0.78f)
        val cy = y(0.63f)
        canvas.save()
        canvas.rotate(24f, cx, cy)
        fillPaint.color = 0xFFEDE8DE.toInt()
        tmpRect.set(cx - s(0.055f), cy - s(0.010f), cx + s(0.020f), cy + s(0.010f))
        canvas.drawRect(tmpRect, fillPaint)
        fillPaint.color = 0xFFC07A32.toInt()
        tmpRect.set(cx + s(0.020f), cy - s(0.010f), cx + s(0.035f), cy + s(0.010f))
        canvas.drawRect(tmpRect, fillPaint)
        fxPaint.color = (200 shl 24) or 0xFFFF7A2C.toInt()
        canvas.drawCircle(cx + s(0.035f), cy, s(0.012f) * (1f + 0.2f * sin(p * 20f).toFloat()), fxPaint)
        canvas.restore()

        linePaint.color = 0x99FFFFFF.toInt()
        linePaint.strokeWidth = max(1f, s(0.007f))
        for (i in 0..2) {
            val ox = cx + (i - 1) * s(0.020f)
            path.reset()
            path.moveTo(ox, cy - s(0.025f))
            path.quadTo(
                ox + sin(p * 5f + i) * s(0.035f), cy - s(0.10f),
                ox + sin(p * 4f + i * 2f) * s(0.045f), cy - s(0.17f) * (0.4f + p)
            )
            canvas.drawPath(path, linePaint)
        }

        fxPaint.color = (max(0, (210 * (1f - p)).toInt()) shl 24) or 0xFF35C08A.toInt()
        textPaint.color = fxPaint.color
        textPaint.textSize = s(0.055f) * textScale
        canvas.drawText("+1", x(0.5f), y(0.69f) - s(0.08f) * p, textPaint)
        textPaint.color = TEXT
        fxLabel(canvas, "香烟 · 恢复体力", p)
    }

    private fun fxSaw(canvas: Canvas, p: Float) {
        val cx = x(0.5f)
        val cy = y(0.45f)
        val bladeR = s(0.062f)
        canvas.save()
        canvas.rotate(p * 1080f, cx, cy)
        fillPaint.color = 0xFFC9CBD6.toInt()
        canvas.drawCircle(cx, cy, bladeR * 0.72f, fillPaint)
        path.reset()
        for (i in 0 until 12) {
            val a = i * PI / 6f
            val a1 = a - 0.12f
            val a2 = a + 0.12f
            path.moveTo(cx + cos(a1).toFloat() * bladeR * 0.72f, cy + sin(a1).toFloat() * bladeR * 0.72f)
            path.lineTo(cx + cos(a).toFloat() * bladeR, cy + sin(a).toFloat() * bladeR)
            path.lineTo(cx + cos(a2).toFloat() * bladeR * 0.72f, cy + sin(a2).toFloat() * bladeR * 0.72f)
            path.close()
        }
        canvas.drawPath(path, fillPaint)
        canvas.restore()

        linePaint.color = 0xFFFFC93C.toInt()
        linePaint.strokeWidth = max(1f, s(0.006f))
        for (i in 0..5) {
            val a = i * PI / 3f + p * 3f
            val r0 = bladeR * 1.05f
            val r1 = bladeR * (1.35f + 0.2f * sin(p * 18f + i).toFloat())
            canvas.drawLine(
                cx + cos(a).toFloat() * r0, cy + sin(a).toFloat() * r0,
                cx + cos(a).toFloat() * r1, cy + sin(a).toFloat() * r1, linePaint
            )
        }
        fxLabel(canvas, "手锯 · 下一发双倍", p)
    }

    private fun fxInverter(canvas: Canvas, p: Float) {
        val y0 = y(0.45f)
        val x0 = x(0.28f)
        val x1 = x(0.72f)
        linePaint.color = (max(0, (255 * (1f - p * 0.6f)).toInt()) shl 24) or 0xFFFFE37A.toInt()
        linePaint.strokeWidth = max(1f, s(0.010f))
        path.reset()
        path.moveTo(x0, y0)
        for (i in 1..8) {
            val xx = x0 + (x1 - x0) * i / 8f
            val yy = y0 + (if (i % 2 == 0) -1f else 1f) * s(0.035f) * (1f - p * 0.4f)
            path.lineTo(xx, yy)
        }
        canvas.drawPath(path, linePaint)

        fxPaint.color = (max(0, (150 * (1f - p)).toInt()) shl 24) or 0xFFB6F7FF.toInt()
        canvas.drawCircle(x(0.5f), y0, s(0.07f) * (0.6f + p), fxPaint)
        fxLabel(canvas, "逆变器 · 弹种反转", p)
    }

    private fun fxGlass(canvas: Canvas, p: Float) {
        val step = s(0.062f)
        val chamber = vs().chamber
        val cx = x(0.5f) - (chamber.size - 1) * step / 2f
        val cy = y(0.45f)
        val lensR = s(0.075f)

        fxPaint.color = 0x3DFFFFFF.toInt()
        canvas.drawCircle(cx, cy, lensR, fxPaint)
        linePaint.color = 0xFFFFFFFF.toInt()
        linePaint.strokeWidth = max(1f, s(0.008f))
        canvas.drawCircle(cx, cy, lensR, linePaint)
        drawShell(canvas, cx, cy, s(0.038f), chamber.firstOrNull() ?: Shell.LIVE, true)

        linePaint.color = 0x66FFFFFF.toInt()
        linePaint.strokeWidth = max(1f, s(0.005f))
        canvas.drawLine(cx - lensR * 0.7f, cy - lensR * 0.7f, x(0.24f), y(0.22f), linePaint)
        canvas.drawLine(cx + lensR * 0.7f, cy - lensR * 0.7f, x(0.76f), y(0.22f), linePaint)
        fxLabel(canvas, "放大镜 · 看清下一发", p)
    }
    // endregion

    // region 矢量美术：恶魔脸 / 玩家 / 道具图标
    private fun drawDemon(canvas: Canvas, cx: Float, cy: Float, r: Float, angry: Boolean) {
        fillPaint.color = DEMON_HORN
        path.reset()
        path.moveTo(cx - r * 0.72f, cy - r * 0.55f)
        path.quadTo(cx - r * 1.25f, cy - r * 1.55f, cx - r * 0.30f, cy - r * 1.02f)
        path.close()
        path.moveTo(cx + r * 0.72f, cy - r * 0.55f)
        path.quadTo(cx + r * 1.25f, cy - r * 1.55f, cx + r * 0.30f, cy - r * 1.02f)
        path.close()
        canvas.drawPath(path, fillPaint)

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

        fillPaint.color = DEMON_SKIN
        tmpRect.set(cx - r * 0.92f, cy - r * 0.88f, cx + r * 0.92f, cy + r * 0.92f)
        canvas.drawOval(tmpRect, fillPaint)
        fillPaint.color = DEMON_DARK
        tmpRect.set(cx - r * 0.78f, cy - r * 0.62f, cx + r * 0.78f, cy - r * 0.08f)
        canvas.drawOval(tmpRect, fillPaint)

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

        path.reset()
        path.moveTo(cx, cy + r * 0.06f)
        path.lineTo(cx - r * 0.14f, cy + r * 0.30f)
        path.lineTo(cx + r * 0.14f, cy + r * 0.30f)
        path.close()
        canvas.drawPath(path, fillPaint)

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
            linePaint.strokeWidth = max(1f, r * 0.09f)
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

    // region 联机页 / 设置页 / 关于
    private fun drawNetwork(canvas: Canvas) {
        textPaint.textSize = s(0.046f) * textScale
        canvas.drawText("联机对战", x(0.5f), y(0.08f), textPaint)

        dimPaint.textSize = s(0.024f) * textScale
        dimPaint.color = DEMON_EYE
        canvas.drawText(netStatus, x(0.5f), y(0.16f), dimPaint)
        dimPaint.color = TEXT_DIM
        canvas.drawText("同一 Wi-Fi / 一方开热点 · 自动发现", x(0.5f), y(0.23f), dimPaint)

        val room = net.currentRoomCode
        if (netRole == NetRole.HOST) {
            textPaint.textSize = s(0.034f) * textScale
            canvas.drawText("房间码 $room", x(0.5f), y(0.31f), textPaint)
        }

        val rows = arrayOf(Action.NET_HOST0, Action.NET_HOST1, Action.NET_HOST2, Action.NET_HOST3)
        if (discovered.isEmpty()) {
            dimPaint.textSize = s(0.028f) * textScale
            canvas.drawText("未发现房间，点「重新搜索」", x(0.5f), y(0.44f), dimPaint)
        } else {
            for (i in rows.indices) {
                if (i >= discovered.size) break
                val h = discovered[i]
                button(canvas, rows[i], "${h.nick} · ${h.code} · ${h.ip}", BTN_ALT, 0.024f)
            }
        }

        button(canvas, Action.NET_HOST, "创建房间", BTN_MAIN, 0.038f)
        button(canvas, Action.NET_JOIN, "重新搜索", 0xFF2F5E7A.toInt(), 0.034f)
        button(canvas, Action.NET_BACK, "返回", BTN_ALT, 0.036f)
    }

    private fun drawSettings(canvas: Canvas) {
        textPaint.textSize = s(0.046f) * textScale
        canvas.drawText("设置", x(0.5f), y(0.10f), textPaint)

        button(canvas, Action.SET_SOUND, "音效：${if (settings.soundOn) "开" else "关"}", BTN_ALT, 0.034f)
        button(canvas, Action.SET_VIBRATE, "震动：${if (settings.vibrateOn) "开" else "关"}", BTN_ALT, 0.034f)
        button(canvas, Action.SET_NICK, "昵称：${settings.nickname}", BTN_ALT, 0.032f)
        button(canvas, Action.SET_DIFFICULTY, difficultyNames[settings.difficulty - 1], BTN_ALT, 0.030f)
        button(canvas, Action.SET_BG, backgroundNames[settings.background], BTN_ALT, 0.030f)
        button(canvas, Action.SET_ABOUT, "关于 / 版本信息", BTN_OFF, 0.028f)
        button(canvas, Action.SET_BACK, "返回", BTN_MAIN, 0.036f)
    }

    private fun drawAbout(canvas: Canvas) {
        drawDemon(canvas, x(0.5f), y(0.18f), s(0.10f), angry = false)
        textPaint.textSize = s(0.042f) * textScale
        canvas.drawText(APP_NAME, x(0.5f), y(0.30f), textPaint)
        dimPaint.textSize = s(0.030f) * textScale
        canvas.drawText("版本 $APP_VERSION", x(0.5f), y(0.40f), dimPaint)
        canvas.drawText("开发者 $DEVELOPER", x(0.5f), y(0.47f), dimPaint)
        textPaint.textSize = s(0.026f) * textScale
        canvas.drawText("低内存 · 局域网联机 · 矢量绘制", x(0.5f), y(0.56f), textPaint)
        canvas.drawText("包名 com.devilroulette.wear", x(0.5f), y(0.62f), textPaint)
        button(canvas, Action.ABOUT_BACK, "返回", BTN_MAIN, 0.036f)
    }

    private fun setWallpaper() {
        val bmp = Bitmap.createBitmap(480, 800, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = RadialGradient(240f, 260f, 640f, 0xFF42121B.toInt(), BG, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, 480f, 800f, p)
            p.shader = null
            drawDemon(c, 240f, 250f, 105f, false)
            p.textAlign = Paint.Align.CENTER
            p.color = 0xFFFFFFFF.toInt()
            p.textSize = 42f
            c.drawText(APP_NAME, 240f, 470f, p)
            p.color = DEMON_EYE
            p.textSize = 23f
            c.drawText(DEVELOPER, 240f, 520f, p)
            p.color = 0x66FFFFFF.toInt()
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f
            c.drawCircle(240f, 250f, 160f, p)
            WallpaperManager.getInstance(context).setBitmap(bmp)
            Toast.makeText(context, "桌面背景已设置", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "此设备不支持设置桌面背景", Toast.LENGTH_SHORT).show()
        } finally {
            bmp.recycle()
        }
    }
    // endregion

    // region NetSession 回调（已切回主线程）
    override fun onHosts(hosts: List<HostInfo>) {
        discovered = hosts
        if (screen == Screen.NETWORK) invalidate()
    }

    override fun onConnected(role: NetRole) {
        netRole = role
        snapshot = null
        seq = 0
        netStatus = if (role == NetRole.HOST) "房间已创建，等待对手…" else "已连接房主"
        resetBattle()
        switchScreen(Screen.GAME)
    }

    override fun onState(json: org.json.JSONObject) {
        val state = GameStateCodec.decode(json)
        if (state.seq <= (snapshot?.seq ?: -1)) return
        snapshot = state
        playRemoteEvent(state.event, state)
        if (screen == Screen.GAME) invalidate()
    }

    override fun onRemoteAction(action: String, value: String) {
        if (netRole != NetRole.HOST) return
        when (action) {
            "SELF", "DEALER" -> {
                if (engine.phase == Phase.AIM && engine.turn == GameEngine.TURN_DEALER) {
                    engine.fireAsDealer(action == "SELF")
                    afterFire(fireEvent())
                }
            }
            "ITEM" -> {
                val type = itemTypes.firstOrNull { it.name == value }
                if (type != null && engine.useItem(type, GameEngine.TURN_DEALER)) {
                    showItemFx(type)
                    publish("ITEM|${type.name}")
                }
            }
            "CONFIRM" -> advance()
        }
        invalidate()
    }

    override fun onStatus(text: String) {
        netStatus = text
        if (screen == Screen.NETWORK || screen == Screen.GAME) invalidate()
    }

    override fun onDisconnected(reason: String) {
        netRole = NetRole.NONE
        snapshot = null
        engine.dealerIsRemote = false
        engine.reset()
        netStatus = "已断开：$reason"
        Toast.makeText(context, netStatus, Toast.LENGTH_SHORT).show()
        switchScreen(Screen.NETWORK)
        net.startDiscover(settings.nickname)
    }
    // endregion

    // region 交互
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_UP) return true
        val tx = event.x
        val ty = event.y
        for (i in actions.indices) {
            if (!actionVisible(actions[i])) continue
            val r = rects[i]
            val halfW = max(r.width() / 2f, min(minHit, contentW * 0.18f) / 2f)
            val compact = screen == Screen.MENU || screen == Screen.SETTINGS || screen == Screen.NETWORK
            val halfH = max(r.height() / 2f, min(minHit, contentH * if (compact) 0.075f else 0.10f) / 2f)
            hitRect.set(r.centerX() - halfW, r.centerY() - halfH, r.centerX() + halfW, r.centerY() + halfH)
            if (hitRect.contains(tx, ty)) {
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
        Screen.MENU -> when (action) {
            Action.MENU_START, Action.MENU_NETWORK, Action.MENU_TUTORIAL, Action.MENU_SETTINGS, Action.MENU_ABOUT -> true
            else -> false
        }
        Screen.TUTORIAL -> action == Action.TUT_PREV || action == Action.TUT_NEXT || action == Action.TUT_BACK
        Screen.ABOUT -> action == Action.ABOUT_BACK
        Screen.SETTINGS -> when (action) {
            Action.SET_SOUND, Action.SET_VIBRATE, Action.SET_NICK,
            Action.SET_DIFFICULTY, Action.SET_BG, Action.SET_ABOUT, Action.SET_BACK -> true
            else -> false
        }
        Screen.NETWORK -> {
            if (action == Action.NET_HOST || action == Action.NET_JOIN || action == Action.NET_BACK) true
            else if (action.ordinal in Action.NET_HOST0.ordinal..Action.NET_HOST3.ordinal) {
                action.ordinal - Action.NET_HOST0.ordinal < discovered.size
            } else false
        }
        Screen.GAME -> when (action) {
            Action.GAME_BACK, Action.ITEM0, Action.ITEM1, Action.ITEM2, Action.ITEM3, Action.ITEM4 -> true
            Action.SELF, Action.DEALER -> myTurn(vs())
            Action.CONFIRM -> vs().phase != Phase.AIM
            else -> false
        }
    }

    private fun handle(action: Action) {
        sound.playClick()
        when (action) {
            Action.MENU_START -> {
                leaveNet()
                engine.dealerIsRemote = false
                engine.setDifficulty(settings.difficulty)
                resetBattle()
                switchScreen(Screen.GAME)
            }
            Action.MENU_NETWORK -> {
                netStatus = "正在搜索同一 Wi-Fi / 热点内的房间…"
                discovered = emptyList()
                switchScreen(Screen.NETWORK)
                net.startDiscover(settings.nickname)
            }
            Action.MENU_TUTORIAL -> {
                tutorialPage = 0
                switchScreen(Screen.TUTORIAL)
            }
            Action.MENU_SETTINGS -> switchScreen(Screen.SETTINGS)
            Action.MENU_ABOUT -> switchScreen(Screen.ABOUT)
            Action.TUT_PREV -> {
                // 第一页的「上一页」实际就是返回菜单
                if (tutorialPage > 0) tutorialPage -= 1 else switchScreen(Screen.MENU)
            }
            Action.TUT_NEXT -> {
                if (tutorialPage < TUTORIAL_PAGES - 1) tutorialPage += 1 else switchScreen(Screen.MENU)
            }
            Action.TUT_BACK -> switchScreen(Screen.MENU)
            Action.ABOUT_BACK -> switchScreen(Screen.MENU)
            Action.SET_ABOUT -> switchScreen(Screen.ABOUT)
            Action.SET_SOUND -> {
                settings.soundOn = !settings.soundOn
                sound.enabled = settings.soundOn
            }
            Action.SET_VIBRATE -> settings.vibrateOn = !settings.vibrateOn
            Action.SET_NICK -> settings.randomizeNickname()
            Action.SET_DIFFICULTY -> settings.difficulty = settings.difficulty % GameEngine.MAX_DIFFICULTY + 1
            Action.SET_BG -> {
                settings.background = (settings.background + 1) % 3
                applyTheme()
            }
            Action.SET_BACK -> switchScreen(Screen.MENU)
            Action.NET_HOST -> {
                netStatus = "创建房间中…"
                engine.setDifficulty(3) // 联机双方统一标准血量，难度分级只用于单人
                net.startHost(settings.nickname)
            }
            Action.NET_JOIN -> net.startDiscover(settings.nickname)
            Action.NET_BACK -> {
                net.stop()
                netRole = NetRole.NONE
                engine.dealerIsRemote = false
                engine.reset()
                switchScreen(Screen.MENU)
            }
            Action.NET_HOST0, Action.NET_HOST1, Action.NET_HOST2, Action.NET_HOST3 -> {
                val idx = action.ordinal - Action.NET_HOST0.ordinal
                if (idx < discovered.size) {
                    netStatus = "正在连接…"
                    net.join(discovered[idx], settings.nickname)
                }
            }
            Action.GAME_BACK -> {
                leaveNet()
                engine.dealerIsRemote = false
                engine.reset()
                switchScreen(Screen.MENU)
            }
            Action.SELF, Action.DEALER -> {
                if (myTurn(vs())) {
                    val targetSelf = action == Action.SELF
                    if (netRole == NetRole.GUEST) {
                        net.sendAction(if (targetSelf) "SELF" else "DEALER")
                    } else {
                        engine.fire(targetSelf)
                        afterFire(fireEvent())
                    }
                }
            }
            Action.CONFIRM -> advance()
            else -> {
                val index = action.ordinal - Action.ITEM0.ordinal
                if (index in itemTypes.indices && myTurn(vs())) {
                    val type = itemTypes[index]
                    if (netRole == NetRole.GUEST) {
                        net.sendAction("ITEM", type.name)
                    } else if (engine.useItem(type, GameEngine.TURN_PLAYER)) {
                        showItemFx(type)
                        publish("ITEM|${type.name}")
                    }
                } else if (screen == Screen.GAME) {
                    advance()
                }
            }
        }
    }

    private fun leaveNet() {
        net.stop()
        netRole = NetRole.NONE
        snapshot = null
        seq = 0
    }

    private fun fireEvent(): String {
        var event = if (engine.history.lastOrNull() == Shell.LIVE && engine.lastDamage > 0) {
            if (engine.lastVictim == GameEngine.TURN_PLAYER) "HIT_PLAYER" else "HIT_DEALER"
        } else {
            "BLANK"
        }
        if (engine.phase == Phase.GAME_OVER) {
            event += "|" + (if (!engine.player.alive && !engine.dealer.alive) "DRAW"
            else if (engine.player.alive) "WIN" else "LOSE")
        }
        return event
    }

    private fun publish(event: String) {
        if (netRole == NetRole.HOST) {
            seq += 1
            net.sendState(GameStateCodec.encode(engine, event, seq))
        }
    }

    private fun playRemoteEvent(event: String, state: GameSnapshot) {
        if (event.isEmpty()) return
        val parts = event.split("|")
        when (parts[0]) {
            "HIT_PLAYER", "HIT_DEALER" -> {
                sound.playLiveShot()
                sound.playHit()
                triggerFlash(parts[0] == "HIT_PLAYER")
                if (state.playerHp <= 0 && playerFallStart == 0L) playerFallStart = System.currentTimeMillis()
                if (state.dealerHp <= 0 && dealerFallStart == 0L) dealerFallStart = System.currentTimeMillis()
            }
            "BLANK" -> sound.playBlankShot()
            "ITEM" -> {
                val type = itemTypes.firstOrNull { it.name == parts.getOrNull(1) }
                if (type != null) showItemFx(type)
            }
        }
        if (parts.size > 1) {
            when (parts[1]) {
                "WIN" -> sound.playWin()
                "LOSE" -> sound.playLose()
            }
        }
        val now = System.currentTimeMillis()
        buzz(45L)
        shakeUntil = now + 160L
        startAnim(1000L)
    }

    private fun showItemFx(type: ItemType) {
        fxType = type
        fxStart = System.currentTimeMillis()
        startAnim(FX_DURATION + 60L)
        buzz(18L)
        sound.playItem(type)
    }

    private fun resetBattle() {
        engine.dealerIsRemote = netRole == NetRole.HOST
        engine.reset()
        playerFallStart = 0L
        dealerFallStart = 0L
        fxType = null
        flashStart = 0L
    }

    private fun advance() {
        when (vs().phase) {
            Phase.ROUND_INTRO -> {
                if (netRole == NetRole.GUEST) {
                    net.sendAction("CONFIRM")
                } else {
                    engine.beginRound()
                    scheduleDealer()
                    publish("")
                }
            }
            Phase.RESULT -> {
                if (netRole == NetRole.GUEST) {
                    net.sendAction("CONFIRM")
                } else {
                    engine.acknowledgeResult()
                    scheduleDealer()
                    publish("")
                }
            }
            Phase.GAME_OVER -> {
                if (netRole == NetRole.GUEST) {
                    net.sendAction("CONFIRM")
                } else {
                    resetBattle()
                    publish("")
                }
            }
            else -> Unit
        }
    }

    private fun afterFire(event: String) {
        val now = System.currentTimeMillis()
        if (engine.history.lastOrNull() == Shell.LIVE) {
            sound.playLiveShot()
            if (engine.lastDamage > 0) {
                sound.playHit()
                triggerFlash(engine.lastVictim == GameEngine.TURN_PLAYER)
            }
        } else {
            sound.playBlankShot()
        }
        if (engine.phase == Phase.GAME_OVER) {
            if (!engine.dealer.alive && dealerFallStart == 0L) dealerFallStart = now
            if (!engine.player.alive && playerFallStart == 0L) playerFallStart = now
            if (engine.player.alive) sound.playWin() else sound.playLose()
        }
        buzz(45L)
        shakeUntil = now + 160L
        startAnim(1000L)
        publish(event)
        handler.postDelayed({ invalidate() }, 80L)
        scheduleDealer()
    }

    private fun triggerFlash(strong: Boolean) {
        flashStart = System.currentTimeMillis()
        flashDuration = if (strong) 540L else 380L
        flashMaxAlpha = if (strong) 190 else 130
    }

    private fun flashProgress(): Float {
        if (flashStart == 0L) return 0f
        val elapsed = System.currentTimeMillis() - flashStart
        if (elapsed < 0L || elapsed >= flashDuration) return 0f
        return 1f - elapsed.toFloat() / flashDuration.toFloat()
    }

    private fun fallProgress(start: Long): Float {
        if (start == 0L) return 0f
        val raw = min(1f, max(0f, (System.currentTimeMillis() - start) / 650f))
        return raw * raw * (3f - 2f * raw)
    }

    private fun startAnim(duration: Long) {
        val end = System.currentTimeMillis() + duration
        if (end > animEnd) animEnd = end
        if (!ticking) {
            ticking = true
            handler.post(ticker)
        }
    }

    private fun scheduleDealer() {
        if (dealerScheduled) return
        if (netRole != NetRole.NONE) return
        if (engine.phase != Phase.AIM || engine.turn != GameEngine.TURN_DEALER) return
        dealerScheduled = true
        handler.postDelayed({
            dealerScheduled = false
            if (screen == Screen.GAME && netRole == NetRole.NONE &&
                engine.phase == Phase.AIM && engine.turn == GameEngine.TURN_DEALER
            ) {
                engine.dealerAct()
                afterFire(fireEvent())
                invalidate()
            }
        }, 850L)
    }

    @Suppress("DEPRECATION")
    private fun buzz(ms: Long) {
        if (!settings.vibrateOn) return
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
            if (screen == Screen.GAME) {
                leaveNet()
                engine.dealerIsRemote = false
                engine.reset()
            }
            switchScreen(Screen.MENU)
            return true
        }
        return false
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacksAndMessages(null)
        net.stop()
        ticking = false
        animEnd = 0L
        dealerScheduled = false
        sound.release()
    }
    // endregion
}
