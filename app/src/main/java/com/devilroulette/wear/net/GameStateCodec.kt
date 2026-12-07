package com.devilroulette.wear.net

import com.devilroulette.wear.game.GameEngine
import com.devilroulette.wear.game.ItemType
import com.devilroulette.wear.game.Shell
import org.json.JSONArray
import org.json.JSONObject

/** 客机收到的权威状态快照。事件字段驱动动画与音效，避免双方各算一遍规则。 */
data class GameSnapshot(
    val phase: Int,
    val round: Int,
    val turn: Int,
    val playerHp: Int,
    val dealerHp: Int,
    val playerMaxHp: Int,
    val dealerMaxHp: Int,
    val message: String,
    val chamber: IntArray,
    val history: IntArray,
    val revealed: Boolean,
    val sawArmed: Boolean,
    val itemsPlayer: IntArray,
    val itemsDealer: IntArray,
    val event: String,
    val seq: Int
)

/** 规则引擎 ↔ JSON 的薄编解码层，只用 Android 自带的 org.json，零第三方依赖。 */
object GameStateCodec {

    private fun shellCode(shell: Shell): Int = if (shell == Shell.LIVE) 0 else 1
    private fun codeShell(code: Int): Shell = if (code == 0) Shell.LIVE else Shell.BLANK

    private fun shellArray(list: List<Shell>): JSONArray {
        val arr = JSONArray()
        for (shell in list) arr.put(shellCode(shell))
        return arr
    }

    private fun readShells(arr: JSONArray): IntArray {
        val result = IntArray(arr.length())
        for (i in 0 until arr.length()) result[i] = arr.optInt(i, 1)
        return result
    }

    private fun itemsObject(map: Map<ItemType, Int>): JSONObject {
        val obj = JSONObject()
        for ((type, count) in map) obj.put(type.ordinal.toString(), count)
        return obj
    }

    private fun readItems(obj: JSONObject): IntArray {
        val result = IntArray(ItemType.values().size)
        for (type in ItemType.values()) result[type.ordinal] = obj.optInt(type.ordinal.toString(), 0)
        return result
    }

    fun encode(engine: GameEngine, event: String, seq: Int): JSONObject {
        val obj = JSONObject()
        obj.put("phase", engine.phase.ordinal)
        obj.put("round", engine.round)
        obj.put("turn", engine.turn)
        obj.put("playerHp", engine.player.hp)
        obj.put("dealerHp", engine.dealer.hp)
        obj.put("playerMaxHp", engine.playerMaxHp)
        obj.put("dealerMaxHp", engine.dealerMaxHp)
        obj.put("message", engine.message)
        obj.put("chamber", shellArray(engine.chamber))
        obj.put("history", shellArray(engine.history))
        obj.put("revealed", engine.revealed)
        obj.put("sawArmed", engine.sawArmed)
        obj.put("itemsPlayer", itemsObject(engine.items))
        obj.put("itemsDealer", itemsObject(engine.dealerItems))
        obj.put("event", event)
        obj.put("seq", seq)
        return obj
    }

    fun decode(obj: JSONObject): GameSnapshot = GameSnapshot(
        phase = obj.optInt("phase", 0),
        round = obj.optInt("round", 1),
        turn = obj.optInt("turn", 0),
        playerHp = obj.optInt("playerHp", 4),
        dealerHp = obj.optInt("dealerHp", 4),
        playerMaxHp = obj.optInt("playerMaxHp", 4),
        dealerMaxHp = obj.optInt("dealerMaxHp", 4),
        message = obj.optString("message", ""),
        chamber = readShells(obj.optJSONArray("chamber") ?: JSONArray()),
        history = readShells(obj.optJSONArray("history") ?: JSONArray()),
        revealed = obj.optBoolean("revealed", false),
        sawArmed = obj.optBoolean("sawArmed", false),
        itemsPlayer = readItems(obj.optJSONObject("itemsPlayer") ?: JSONObject()),
        itemsDealer = readItems(obj.optJSONObject("itemsDealer") ?: JSONObject()),
        event = obj.optString("event", ""),
        seq = obj.optInt("seq", 0)
    )

    fun shells(snapshot: GameSnapshot, which: Int): List<Shell> {
        val codes = if (which == 0) snapshot.chamber else snapshot.history
        return codes.map(::codeShell)
    }
}
