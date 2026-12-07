package com.devilroulette.wear.game

import kotlin.random.Random

/** 弹种：实弹会造成伤害，空弹不会。 */
enum class Shell(val label: String) {
    LIVE("实弹"),
    BLANK("空弹")
}

/** 五种道具，顺序与界面底部道具栏一一对应。 */
enum class ItemType(val label: String) {
    BEER("啤酒"),
    CIGARETTE("香烟"),
    SAW("手锯"),
    INVERTER("逆变器"),
    GLASS("放大镜")
}

/** 对局阶段：开局展示 → 瞄准 → 结果 → 下一局 / 终局。 */
enum class Phase {
    ROUND_INTRO,
    AIM,
    RESULT,
    GAME_OVER
}

data class Player(var hp: Int) {
    val alive: Boolean get() = hp > 0
}

/**
 * 《恶魔轮盘》核心规则引擎。
 *
 * 纯 Kotlin 逻辑，不依赖 Android 框架，因此可以脱离界面单独测试。
 * 所有随机性走同一个 Random 实例，便于用固定种子复现对局。
 */
class GameEngine(seed: Int? = null, difficultyLevel: Int = 3) {

    private val rng: Random = seed?.let { Random(it) } ?: Random.Default

    /** 单人难度 1..6，越高越难；最高档玩家只有 2 命。 */
    var difficulty: Int = difficultyLevel.coerceIn(1, 6)
        private set

    val playerMaxHp: Int get() = PLAYER_HP[difficulty - 1]
    val dealerMaxHp: Int get() = DEALER_HP[difficulty - 1]
    val dealerErrorRate: Double get() = DEALER_ERROR[difficulty - 1]

    var round: Int = 1
        private set
    var player: Player = Player(playerMaxHp)
        private set
    var dealer: Player = Player(dealerMaxHp)
        private set
    var turn: Int = TURN_PLAYER
        private set
    var phase: Phase = Phase.ROUND_INTRO
        private set
    var message: String = ""
        private set

    /** 尚未发射的弹，index 0 是下一发。 */
    val chamber: MutableList<Shell> = ArrayList(MAX_CHAMBER)

    /** 已发射的弹，按时间顺序保存，用于界面展示已知弹种。 */
    val history: MutableList<Shell> = ArrayList(MAX_CHAMBER)

    /** 放大镜效果：仅对当前这一发有效。 */
    var revealed: Boolean = false
        private set

    /** 手锯效果：对下一次实弹生效，发射后清空。 */
    var sawArmed: Boolean = false
        private set
    private var sawOwner: Int = TURN_PLAYER

    /** 最近一发的伤害与受害者，供界面触发红屏/倒地动画；0 表示空弹。 */
    var lastDamage: Int = 0
        private set
    var lastVictim: Int = -1
        private set

    /** 玩家道具（单机与联机通用），dealerItems 仅在联机时由远程玩家使用。 */
    val items: MutableMap<ItemType, Int> = HashMap()
    val dealerItems: MutableMap<ItemType, Int> = HashMap()

    /** 联机模式：荷官位由远程玩家控制，跳过本地 AI。 */
    var dealerIsRemote: Boolean = false

    companion object {
        const val MAX_HP = 4
        const val TURN_PLAYER = 0
        const val TURN_DEALER = 1
        const val MAX_CHAMBER = 8
        const val MAX_DIFFICULTY = 6

        /** 六档：玩家血量 / 荷官血量 / 荷官失误率。 */
        private val PLAYER_HP = intArrayOf(6, 5, 4, 4, 3, 2)
        private val DEALER_HP = intArrayOf(3, 4, 4, 5, 6, 7)
        private val DEALER_ERROR = doubleArrayOf(0.35, 0.28, 0.20, 0.12, 0.06, 0.0)
    }

    init {
        startRound()
    }

    private fun startRound() {
        chamber.clear()
        history.clear()

        // 第 1 局 2 实弹，之后逐局加难；第 5 档起额外加一发实弹
        val liveCount = minOf(1 + round + if (difficulty >= 5) 1 else 0, 6)
        val blankCount = 2
        repeat(liveCount) { chamber.add(Shell.LIVE) }
        repeat(blankCount) { chamber.add(Shell.BLANK) }
        chamber.shuffle(rng)

        revealed = false
        sawArmed = false
        sawOwner = TURN_PLAYER
        phase = Phase.ROUND_INTRO
        message = "第 $round 局 · ${liveCount} 实 / ${blankCount} 空"

        items.clear()
        dealerItems.clear()
        val itemCount = minOf(1 + round, MAX_CHAMBER - 3)
        repeat(itemCount) {
            val types = ItemType.values()
            val type = types[rng.nextInt(types.size)]
            items[type] = (items[type] ?: 0) + 1
        }
        if (dealerIsRemote) {
            repeat(itemCount) {
                val types = ItemType.values()
                val type = types[rng.nextInt(types.size)]
                dealerItems[type] = (dealerItems[type] ?: 0) + 1
            }
        }

        turn = if (round == 1) {
            TURN_PLAYER
        } else {
            if (rng.nextBoolean()) TURN_PLAYER else TURN_DEALER
        }
    }

    /** 开局展示页点击后进入瞄准阶段。 */
    fun beginRound() {
        if (phase != Phase.ROUND_INTRO) return
        phase = Phase.AIM
        message = "轮到${turnName()}行动"
    }

    private fun turnName(): String =
        if (turn == TURN_PLAYER) "你" else "荷官"

    /**
     * 使用道具。只能在自己的瞄准阶段使用；联机时荷官位由远程玩家控制。
     * @param role TURN_PLAYER 或 TURN_DEALER
     * @return 是否成功消耗了一次道具。
     */
    fun useItem(type: ItemType, role: Int = TURN_PLAYER): Boolean {
        if (phase != Phase.AIM) return false
        if (role == TURN_PLAYER && turn != TURN_PLAYER) return false
        if (role == TURN_DEALER && (!dealerIsRemote || turn != TURN_DEALER)) return false

        val bag = if (role == TURN_PLAYER) items else dealerItems
        val owned = bag[type] ?: 0
        if (owned <= 0) return false

        when (type) {
            ItemType.BEER -> {
                if (chamber.isEmpty()) return false
                chamber.removeAt(rng.nextInt(chamber.size))
                message = "啤酒：随机弹出一发"
            }
            ItemType.CIGARETTE -> {
                val target = if (role == TURN_PLAYER) player else dealer
                val cap = if (role == TURN_PLAYER) playerMaxHp else dealerMaxHp
                if (target.hp >= cap) return false
                target.hp += 1
                message = "香烟：恢复 1 点体力"
            }
            ItemType.SAW -> {
                sawArmed = true
                sawOwner = role
                message = "手锯：下一发实弹造成 2 点伤害"
            }
            ItemType.INVERTER -> {
                if (chamber.isEmpty()) return false
                chamber[0] = opposite(chamber[0])
                message = "逆变器：当前弹种已反转"
            }
            ItemType.GLASS -> {
                if (chamber.isEmpty()) return false
                revealed = true
                message = "放大镜：下一发是${chamber[0].label}"
            }
        }
        bag[type] = owned - 1
        return true
    }

    private fun opposite(shell: Shell): Shell =
        if (shell == Shell.LIVE) Shell.BLANK else Shell.LIVE

    /**
     * 开枪。
     * @param targetSelf true 表示朝自己开枪，false 表示朝对手开枪。
     */
    fun fire(targetSelf: Boolean) {
        if (phase != Phase.AIM) return
        if (chamber.isEmpty()) {
            nextRound()
            return
        }

        val shell = chamber.removeAt(0)
        history.add(shell)

        val shooterIsPlayer = turn == TURN_PLAYER
        val victim = if (targetSelf) {
            if (shooterIsPlayer) player else dealer
        } else {
            if (shooterIsPlayer) dealer else player
        }

        val shooterRole = if (shooterIsPlayer) TURN_PLAYER else TURN_DEALER
        val damage = if (shell == Shell.LIVE) {
            if (sawArmed && sawOwner == shooterRole) 2 else 1
        } else {
            0
        }

        lastDamage = damage
        lastVictim = if (shooterIsPlayer xor targetSelf) TURN_DEALER else TURN_PLAYER

        if (damage > 0) {
            victim.hp = maxOf(0, victim.hp - damage)
            message = "${shell.label}！${if (targetSelf) "自伤" else "命中"} -$damage"
        } else {
            message = if (targetSelf) "空弹，安全 · 继续行动" else "空弹，安全 · 换手"
        }

        sawArmed = false
        revealed = false
        phase = Phase.RESULT

        if (!player.alive || !dealer.alive) {
            phase = Phase.GAME_OVER
            message = when {
                !player.alive && !dealer.alive -> "同归于尽"
                !dealer.alive -> "你赢了！"
                else -> "你输了…"
            }
            return
        }

        // 朝自己开枪且是空弹时可以继续行动，其余情况换手。
        if (!(shell == Shell.BLANK && targetSelf)) {
            turn = if (turn == TURN_PLAYER) TURN_DEALER else TURN_PLAYER
        }
    }

    /** 结果页点击后继续：弹仓打空则进入下一局，否则回到瞄准。 */
    fun acknowledgeResult() {
        if (phase != Phase.RESULT) return
        if (chamber.isEmpty()) {
            nextRound()
            return
        }
        phase = Phase.AIM
        message = "轮到${turnName()}行动"
    }

    private fun nextRound() {
        round += 1
        startRound()
    }

    /**
     * 荷官行动。荷官知道当前弹种：
     * 实弹打玩家，空弹打自己以保留回合；失误率随难度从 35% 降到 0%。
     */
    fun dealerAct() {
        if (dealerIsRemote || phase != Phase.AIM || turn != TURN_DEALER) return
        val current = chamber.firstOrNull() ?: return
        val optimalSelfShot = current == Shell.BLANK
        val targetSelf = if (rng.nextDouble() < dealerErrorRate) !optimalSelfShot else optimalSelfShot
        fire(targetSelf)
    }

    /** 联机模式：房主收到远程玩家的动作后代替荷官位开枪。 */
    fun fireAsDealer(targetSelf: Boolean): Boolean {
        if (!dealerIsRemote || phase != Phase.AIM || turn != TURN_DEALER) return false
        fire(targetSelf)
        return true
    }

    /** 切换单人难度并按新血量重开整场对局。 */
    fun setDifficulty(level: Int) {
        difficulty = level.coerceIn(1, MAX_DIFFICULTY)
        reset()
    }

    /** 终局点击后重开整场对局。 */
    fun reset() {
        round = 1
        player = Player(playerMaxHp)
        dealer = Player(dealerMaxHp)
        turn = TURN_PLAYER
        startRound()
    }
}
