package com.sanguo.card.ai

import com.sanguo.card.core.Action
import com.sanguo.card.core.Agent
import com.sanguo.card.core.DiscardRequest
import com.sanguo.card.core.GameState
import com.sanguo.card.core.PickRequest
import com.sanguo.card.core.PlayOption
import com.sanguo.card.core.PlayRequest
import com.sanguo.card.core.PlayerView
import com.sanguo.card.core.Request
import com.sanguo.card.core.RespondKind
import com.sanguo.card.core.RespondRequest
import com.sanguo.card.core.Role
import com.sanguo.card.core.Slot
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tanh

// AI：只读公开信息 + 自己的身份，通过「行为证据」推测敌友，绝不偷看他人身份
private val VALUE: Map<String, Double> = mapOf(
    "桃" to 5.0, "闪" to 4.0, "杀" to 3.0, "无中生有" to 3.5, "八卦阵" to 3.0,
    "决斗" to 2.5, "顺手牵羊" to 2.5, "过河拆桥" to 2.5, "诸葛连弩" to 2.5, "青釭剑" to 2.5,
    "乐不思蜀" to 2.0, "南蛮入侵" to 2.0, "万箭齐发" to 2.0, "桃园结义" to 2.0,
    "的卢" to 1.5, "赤兔" to 1.5, "闪电" to 1.0, "无懈可击" to 3.5,
)

private fun dist(state: GameState, a: PlayerView, b: PlayerView): Int {
    val alive = state.players.filter { it.alive }.sortedBy { it.seat }
    if (alive.size < 2) return 99
    val ia = alive.indexOfFirst { it.id == a.id }
    val ib = alive.indexOfFirst { it.id == b.id }
    if (ia < 0 || ib < 0) return 99
    val d = abs(ia - ib)
    var r = min(d, alive.size - d)
    if (a.equips[Slot.MINUS_HORSE] != null) r -= 1
    if (b.equips[Slot.PLUS_HORSE] != null) r += 1
    return max(1, r)
}

/** 敌意：+1 是死敌，-1 是盟友，基于公开事件推断 */
fun hostility(me: PlayerView, other: PlayerView, state: GameState): Double {
    if (other.id == me.id) return -1.0
    val lord = state.players.first { it.role == Role.LORD }

    if (me.role == Role.REBEL && other.id == lord.id) return 1.0
    if (me.role == Role.LOYAL && other.id == lord.id) return -0.8

    var s = 0.0
    for (e in state.events) {
        if (e.a == other.id && e.b == me.id && e.kind == "harm") s += 3
        if (e.a == other.id && e.b == me.id && e.kind == "help") s -= 2
        if (e.a == other.id && e.b == lord.id) {
            if (me.role == Role.REBEL || me.role == Role.SPY) s -= if (e.kind == "harm") 1.0 else -1.5
            else s += if (e.kind == "harm") 2.2 else -2.2
        }
    }
    if (me.role == Role.SPY) {
        val others = state.players.count { it.alive && it.id != me.id && it.role != Role.LORD }
        val lordWeak = lord.hp <= 2
        if (other.id == lord.id) return if (lordWeak) -0.4 else 0.5
        val raw = tanh(s / 2.5)
        return if (others > 2) max(raw, 0.2) else raw
    }
    return tanh(s / 2.5)
}

class Ai(private val pacingMs: Long = 0) : Agent {

    override suspend fun choose(playerId: Int, req: Request, state: GameState): Action {
        if (pacingMs > 0) delay(pacingMs)
        val me = state.players[playerId]
        return when (req) {
            is PlayRequest -> play(me, req, state)
            is RespondRequest -> respond(me, req, state)
            is DiscardRequest -> discard(me, req)
            is PickRequest -> pick(me, req, state)
        }
    }

    private fun play(me: PlayerView, req: PlayRequest, state: GameState): Action {
        var best: PlayOption? = null
        var bestScore = 0.9
        for (a in req.actions) {
            val card = me.hand.firstOrNull { it.uid == a.cardId } ?: continue
            val tgt = a.targets.firstOrNull()?.let { state.players[it] }
            val score = scoreCard(me, card.name, tgt, state)
            if (score > bestScore) {
                bestScore = score
                best = a
            }
        }
        if (best != null) return Action.PlayCard(best.cardId, best.targets)
        // 没牌可出时考虑卖血摸牌：苦肉（体力 ≥ 2 才用，避免把自己卖进濒死）
        val kurou = req.skills.firstOrNull { it.id == "苦肉" }
        if (kurou != null && me.hp >= 2) return Action.UseSkill(kurou.id)
        return Action.EndPlay
    }

    private fun scoreCard(me: PlayerView, name: String, tgt: PlayerView?, state: GameState): Double {
        val h = if (tgt != null) hostility(me, tgt, state) else 0.0
        val others = state.players.filter { it.alive && it.id != me.id }

        return when (name) {
            "杀" -> {
                if (tgt == null) return 0.0
                if (h < -0.2) return -5.0
                var s = 3 + h * 4
                if (tgt.hp <= 1) s += 3
                if (tgt.equips[Slot.ARMOR]?.name == "八卦阵") s -= 0.8
                if (h > 0.6) s += 1
                s
            }
            "决斗" -> {
                if (tgt == null) return 0.0
                val mySha = me.hand.count { it.name == "杀" }
                (if (h > 0.1) 3 + h * 4 else -5.0) + (if (mySha >= 2) 1.5 else -1.0)
            }
            "过河拆桥", "顺手牵羊" -> {
                if (tgt == null) return 0.0
                if (h < 0) return -4.0
                val hasGoodEquip = tgt.equips[Slot.WEAPON] != null || tgt.equips[Slot.ARMOR] != null
                2.5 + h * 3 + (if (hasGoodEquip) 1.5 else 0.0)
            }
            "无中生有" -> 6.5
            "桃园结义" -> {
                val myGain = (me.maxHp - me.hp) * 2.2
                val enemyGain = others.filter { hostility(me, it, state) > 0.2 }
                    .sumOf { (it.maxHp - it.hp) } * 1.6
                myGain - enemyGain
            }
            "万箭齐发", "南蛮入侵" -> {
                var s = 0.0
                for (o in others) {
                    s += hostility(me, o, state) * 2.2
                    if (o.hp <= 1 && hostility(me, o, state) > 0.2) s += 1.5
                }
                s
            }
            "乐不思蜀" -> if (tgt == null) 0.0 else if (h > 0.2) 2.5 + h * 3 else -4.0
            "闪电" -> 0.6
            "诸葛连弩" -> if (me.equips[Slot.WEAPON] != null) 3.5 else 4.5
            "青釭剑" -> if (me.equips[Slot.WEAPON] != null) 2.8 else 4.2
            "八卦阵" -> if (me.equips[Slot.ARMOR] != null) 1.0 else 5.0
            "的卢", "赤兔" -> 2.6
            else -> 0.0
        }
    }

    private fun respond(me: PlayerView, req: RespondRequest, state: GameState): Action {
        val playable = req.actions.filter { it.kind != RespondKind.PASS }
        if (playable.isEmpty()) return Action.Pass

        if (req.need == "闪") {
            val a = playable[0]
            return if (a.kind == RespondKind.BAGUA) Action.Bagua else Action.RespondCard(a.cardId)
        }
        if (req.need == "杀") {
            return Action.RespondCard(playable[0].cardId)
        }
        if (req.need == "桃") {
            val dying = state.players.getOrNull(req.dyingId) ?: return Action.Pass
            val h = hostility(me, dying, state)
            if (dying.id == me.id) return Action.RespondCard(playable[0].cardId)
            if (h < -0.15) return Action.RespondCard(playable[0].cardId)
            return Action.Pass
        }
        if (req.need == "无懈可击") {
            return if (wantNegate(me, req, state)) Action.RespondCard(playable[0].cardId) else Action.Pass
        }
        return Action.Pass
    }

    /** 是否值得打出无懈可击：抵消敌人的增益 / 保护盟友不被减益 */
    private fun wantNegate(me: PlayerView, req: RespondRequest, state: GameState): Boolean {
        val user = state.players.getOrNull(req.trickUser) ?: return false
        val target = state.players.getOrNull(req.trickTarget)
        return when (req.trickCard) {
            "无中生有" -> hostility(me, user, state) > 0.3
            "决斗", "过河拆桥", "顺手牵羊", "乐不思蜀" -> {
                if (target == null || target.id == me.id) false
                else hostility(me, target, state) < -0.15
            }
            "南蛮入侵", "万箭齐发" -> {
                // 敌人放的全场伤害且自己血少时才无懈
                val h = hostility(me, user, state)
                h > 0.25 && me.hp <= 2 && me.hand.none { it.name == if (req.trickCard == "万箭齐发") "闪" else "杀" }
            }
            else -> false
        }
    }

    private fun discard(me: PlayerView, req: DiscardRequest): Action {
        val hand = me.hand.sortedBy { VALUE[it.name] ?: 2.0 }
        return Action.Discard(hand.take(req.count).map { it.uid })
    }

    private fun pick(me: PlayerView, req: PickRequest, state: GameState): Action {
        val tgt = state.players[req.targetId]
        val equip = req.options.firstOrNull { it.id != "hand" }
        val h = hostility(me, tgt, state)
        if (equip != null && (h > 0 || req.options.size == 1)) return Action.Pick(equip.id)
        return Action.Pick(req.options[0].id)
    }
}