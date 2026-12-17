package com.sanguo.card.ai

import com.sanguo.card.core.Action
import com.sanguo.card.core.Agent
import com.sanguo.card.core.Difficulty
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
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tanh

// AI：只读公开信息（含已阵亡者公开的身份）+ 自己的身份，绝不偷看未公开的他人的身份
private val VALUE: Map<String, Double> = mapOf(
    "桃" to 5.0, "闪" to 4.0, "杀" to 3.0, "无中生有" to 3.5, "八卦阵" to 3.0,
    "决斗" to 2.5, "顺手牵羊" to 2.5, "过河拆桥" to 2.5, "诸葛连弩" to 2.5, "青釭剑" to 2.5,
    "乐不思蜀" to 2.0, "南蛮入侵" to 2.0, "万箭齐发" to 2.0, "桃园结义" to 2.0,
    "的卢" to 1.5, "赤兔" to 1.5, "闪电" to 1.0, "无懈可击" to 3.5,
    "借刀杀人" to 2.2, "五谷丰登" to 2.0, "铁索连环" to 1.2, "火攻" to 2.4,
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

// ---------- 身份概率推断 ----------

/** 对某个座位的身份估计：三项之和为 1；已公开身份（主公 / 阵亡者）直接取 0 或 1 */
data class RoleBelief(val loyal: Double, val rebel: Double, val spy: Double)

/**
 * 纯函数：根据公开事件和已知身份，用贝叶斯式打分估计每个座位的身份概率。
 * 每次 choose() 重新计算，不保存内部状态——这样存档回放（同一 seed + 同一动作序列）时结果完全一致。
 */
fun beliefOf(me: PlayerView, state: GameState): Map<Int, RoleBelief> {
    val out = HashMap<Int, RoleBelief>()
    val lord = state.players.firstOrNull { it.role == Role.LORD } ?: return out
    for (p in state.players) {
        out[p.id] = when {
            p.id == me.id -> RoleBelief(0.0, 0.0, 0.0)
            p.id == lord.id -> RoleBelief(1.0, 0.0, 0.0)
            p.revealed -> RoleBelief(
                if (p.role == Role.LOYAL) 1.0 else 0.0,
                if (p.role == Role.REBEL) 1.0 else 0.0,
                if (p.role == Role.SPY) 1.0 else 0.0,
            )
            else -> estimateRole(me, p, lord, state)
        }
    }
    return out
}

private fun estimateRole(me: PlayerView, target: PlayerView, lord: PlayerView, state: GameState): RoleBelief {
    // 先验：总数 1 忠 / 2 反 / 1 内，扣掉主公、自己、已亮身份的其他阵亡者
    val remain = mutableMapOf(Role.LOYAL to 1, Role.REBEL to 2, Role.SPY to 1)
    if (me.role != Role.LORD) remain[me.role] = (remain[me.role] ?: 1) - 1
    for (p in state.players) {
        if (p.id == me.id || p.id == lord.id || p.id == target.id) continue
        if (p.revealed) remain[p.role] = (remain[p.role] ?: 0) - 1
    }

    var lLoyal = 0.0
    var lRebel = 0.0
    var lSpy = 0.0

    for (e in state.events) {
        if (e.a == me.id) continue // 自己做的事不算证据
        if (e.a != target.id && e.b != target.id) continue

        if (e.a == target.id && e.b == lord.id) {
            // 对主公出手 / 救主公：最强的公开信号
            if (e.kind == "harm") { lRebel += 2.2; lSpy += 0.2; lLoyal -= 1.6 }
            else { lLoyal += 2.0; lSpy += 0.6; lRebel -= 1.5 }
        } else if (e.a == lord.id && e.b == target.id) {
            // 主公打谁 / 救谁：中等信号（主公也可能判断错）
            if (e.kind == "harm") { lRebel += 1.0; lSpy += 0.3; lLoyal -= 0.6 }
            else { lLoyal += 0.9; lSpy += 0.4; lRebel -= 0.7 }
        } else if (e.b == me.id) {
            // 对我出手 / 救我：按我自己的身份反推
            val helped = e.kind == "help"
            when (me.role) {
                Role.LORD, Role.LOYAL ->
                    if (helped) { lLoyal += 1.2; lSpy += 0.5; lRebel -= 1.0 }
                    else { lRebel += 1.3; lSpy += 0.5; lLoyal -= 0.8 }
                Role.REBEL ->
                    if (helped) { lRebel += 1.2; lSpy += 0.4; lLoyal -= 1.0 }
                    else { lLoyal += 1.3; lSpy += 0.3; lRebel -= 0.8 }
                Role.SPY ->
                    if (helped) { lLoyal += 0.5; lRebel += 0.5; lSpy -= 0.2 }
                    else { lLoyal += 0.8; lRebel += 0.8; lSpy -= 0.2 }
            }
        }
    }

    val wLoyal = (max(0, remain[Role.LOYAL] ?: 0) + 0.02) * exp(lLoyal.coerceIn(-8.0, 8.0))
    val wRebel = (max(0, remain[Role.REBEL] ?: 0) + 0.02) * exp(lRebel.coerceIn(-8.0, 8.0))
    val wSpy = (max(0, remain[Role.SPY] ?: 0) + 0.02) * exp(lSpy.coerceIn(-8.0, 8.0))
    val sum = wLoyal + wRebel + wSpy
    return RoleBelief(wLoyal / sum, wRebel / sum, wSpy / sum)
}

private fun beliefHostility(me: PlayerView, other: PlayerView, state: GameState, beliefs: Map<Int, RoleBelief>): Double {
    if (other.id == me.id) return -1.0
    // 只剩两人时必有一方是敌人，避免互相观望到超时
    if (state.players.count { it.alive && it.id != me.id } <= 1) return 1.0
    val lord = state.players.firstOrNull { it.role == Role.LORD } ?: return 0.0
    val b = beliefs[other.id] ?: RoleBelief(0.0, 0.0, 0.0)
    val v = when (me.role) {
        Role.LORD, Role.LOYAL ->
            if (other.id == lord.id) -0.9
            else b.rebel * 1.0 + b.spy * 0.7 - b.loyal * 0.85
        Role.REBEL ->
            if (other.id == lord.id) 1.0
            else b.loyal * 0.9 + b.spy * 0.35 - b.rebel * 0.85
        Role.SPY -> {
            // 内奸：场上还有别的非主公角色时保主公、清反贼；只剩主公和自己时翻脸
            val nonLordOthers = state.players.count { it.alive && it.id != me.id && it.id != lord.id }
            if (other.id == lord.id) {
                if (nonLordOthers <= 1) 1.0 else -0.55
            } else {
                b.rebel * 0.95 + b.loyal * 0.15 + if (nonLordOthers <= 1) 0.25 else 0.0
            }
        }
    }
    return v.coerceIn(-1.0, 1.0)
}

/** 兼容旧接口：默认按身份概率推断计算敌意值 */
fun hostility(me: PlayerView, other: PlayerView, state: GameState): Double {
    if (other.id == me.id) return -1.0
    return beliefHostility(me, other, state, beliefOf(me, state))
}

/** 简单难度沿用的旧启发式：只记「谁打主公 / 谁救我」的敌意分 */
private fun legacyHostility(me: PlayerView, other: PlayerView, state: GameState): Double {
    if (other.id == me.id) return -1.0
    if (state.players.count { it.alive && it.id != me.id } <= 1) return 1.0
    val lord = state.players.firstOrNull { it.role == Role.LORD } ?: return 0.0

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
        val others = state.players.count { it.alive && it.id != me.id && it.id != lord.id }
        val lordWeak = lord.hp <= 2
        if (other.id == lord.id) return if (lordWeak) -0.4 else 0.5
        val raw = tanh(s / 2.5)
        return if (others > 2) max(raw, 0.2) else raw
    }
    return tanh(s / 2.5)
}

class Ai(
    private val pacingMs: Long = 0,
    val difficulty: Difficulty = Difficulty.NORMAL,
) : Agent {

    private class Ctx(val me: PlayerView, val state: GameState, val beliefs: Map<Int, RoleBelief>)

    private fun hostile(ctx: Ctx, other: PlayerView): Double =
        if (difficulty == Difficulty.EASY) legacyHostility(ctx.me, other, ctx.state)
        else beliefHostility(ctx.me, other, ctx.state, ctx.beliefs)

    override suspend fun choose(playerId: Int, req: Request, state: GameState): Action {
        if (pacingMs > 0) delay(pacingMs)
        val me = state.players[playerId]
        val ctx = Ctx(me, state, if (difficulty == Difficulty.EASY) emptyMap() else beliefOf(me, state))
        return when (req) {
            is PlayRequest -> play(ctx, req)
            is RespondRequest -> respond(ctx, req)
            is DiscardRequest -> discard(ctx.me, req)
            is PickRequest -> pick(ctx, req)
        }
    }

    private fun play(ctx: Ctx, req: PlayRequest): Action {
        val me = ctx.me
        var best: PlayOption? = null
        var bestScore = 0.9
        for (a in req.actions) {
            val card = me.hand.firstOrNull { it.uid == a.cardId } ?: continue
            // 重铸（铁索连环）：弃掉换一张，稳定小赚
            if (a.recast) {
                if (1.8 > bestScore) { bestScore = 1.8; best = a }
                continue
            }
            val targets = a.targets.mapNotNull { ctx.state.players.getOrNull(it) }
            // 转化牌按转化后的牌名估值（武圣 / 龙胆 当【杀】）
            val effName = a.asName.ifEmpty { card.name }
            val score = scoreCard(ctx, effName, targets)
            if (score > bestScore) {
                bestScore = score
                best = a
            }
        }
        if (best != null) return if (best.recast) Action.Recast(best.cardId) else Action.PlayCard(best.cardId, best.targets, best.asName)
        // 没牌可出时考虑卖血摸牌：苦肉（简单难度只在高血量时用，普通/困难血 ≥ 2 就用）
        val kurou = req.skills.firstOrNull { it.id == "苦肉" }
        if (kurou != null && me.hp >= if (difficulty == Difficulty.EASY) 3 else 2) return Action.UseSkill(kurou.id)
        return Action.EndPlay
    }

    private fun scoreCard(ctx: Ctx, name: String, targets: List<PlayerView>): Double {
        val me = ctx.me
        val state = ctx.state
        val tgt = targets.firstOrNull()
        val h = if (tgt != null) hostile(ctx, tgt) else 0.0
        val others = state.players.filter { it.alive && it.id != me.id }

        return when (name) {
            "杀" -> {
                if (tgt == null) return 0.0
                if (h < -0.2) return -5.0
                var s = 3 + h * 4
                if (tgt.hp <= 1) s += 3
                if (tgt.equips[Slot.ARMOR]?.name == "八卦阵") s -= 0.8
                if (h > 0.6) s += 1
                if (difficulty == Difficulty.HARD) {
                    // 一步预判：手牌越少越可能没有【闪】
                    val pNoDodge = 0.82.pow(tgt.hand.size)
                    s += (pNoDodge - 0.45) * 3.0
                    if (tgt.hp <= 2) s += 0.8
                }
                s
            }
            "决斗" -> {
                if (tgt == null) return 0.0
                val mySha = me.hand.count { it.name == "杀" }
                (if (h > 0.1) 3 + h * 4 else -5.0) + (if (mySha >= 2) 1.5 else -1.0) +
                    if (difficulty == Difficulty.HARD && tgt.hand.size <= 1) 1.2 else 0.0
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
                val enemyGain = others.filter { hostile(ctx, it) > 0.2 }
                    .sumOf { (it.maxHp - it.hp) } * 1.6
                myGain - enemyGain
            }
            "万箭齐发", "南蛮入侵" -> {
                var s = 0.0
                for (o in others) {
                    val hh = hostile(ctx, o)
                    s += hh * 2.2
                    if (o.hp <= 1 && hh > 0.2) s += 1.5
                }
                s
            }
            "借刀杀人" -> {
                val holder = targets.getOrNull(0) ?: return 0.0
                val victim = targets.getOrNull(1) ?: return 0.0
                val hv = hostile(ctx, victim)
                if (hv < -0.1) return -5.0
                1.8 + hv * 2.4 - hostile(ctx, holder) * 0.4
            }
            "五谷丰登" -> {
                val allies = others.count { hostile(ctx, it) < -0.2 }
                val enemies = others.count { hostile(ctx, it) > 0.2 }
                3.0 + 1.2 * (allies - enemies)
            }
            "铁索连环" -> {
                if (tgt == null) 0.0
                else if (tgt.chained) -3.0
                else if (h > 0.15) 2.4 + h * 1.2 else -1.0
            }
            "火攻" -> {
                if (tgt == null || tgt.hand.isEmpty()) 0.0
                else if (h > 0.1) 2.4 + h * 3 else -4.0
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

    private fun respond(ctx: Ctx, req: RespondRequest): Action {
        val me = ctx.me
        val state = ctx.state
        val playable = req.actions.filter { it.kind != RespondKind.PASS }
        if (playable.isEmpty()) return Action.Pass

        if (req.need == "闪") {
            val a = playable[0]
            return if (a.kind == RespondKind.BAGUA) Action.Bagua else Action.RespondCard(a.cardId, a.asName)
        }
        if (req.need == "杀") {
            val a = playable[0]
            // 借刀杀人：被要求对某人出【杀】，先看值不值得打、值不值得保武器
            if (req.trickCard == "借刀杀人") {
                val victim = state.players.getOrNull(req.trickTarget) ?: return Action.Pass
                val hv = hostile(ctx, victim)
                if (hv > 0.25) return Action.RespondCard(a.cardId, a.asName)
                val weapon = me.equips[Slot.WEAPON]
                if (weapon != null && hv > -0.1) return Action.Pass // 宁可交出武器也不误伤友军
                return Action.RespondCard(a.cardId, a.asName)
            }
            return Action.RespondCard(a.cardId, a.asName)
        }
        if (req.need == "桃") {
            val a = playable[0]
            val dying = state.players.getOrNull(req.dyingId) ?: return Action.Pass
            val h = hostile(ctx, dying)
            if (dying.id == me.id) return Action.RespondCard(a.cardId, a.asName)
            if (difficulty == Difficulty.EASY) return Action.Pass // 简单难度只救自己
            val threshold = if (difficulty == Difficulty.HARD) -0.05 else -0.15
            if (h < threshold) return Action.RespondCard(a.cardId, a.asName)
            return Action.Pass
        }
        if (req.need == "弃牌") {
            // 火攻：是否弃同花色牌造成伤害
            val target = state.players.getOrNull(req.trickTarget) ?: return Action.Pass
            if (difficulty == Difficulty.EASY) return Action.Pass
            return if (hostile(ctx, target) > 0.15) Action.RespondCard(playable[0].cardId) else Action.Pass
        }
        if (req.need == "改判") {
            if (difficulty == Difficulty.EASY) return Action.Pass // 简单难度不用鬼才
            val pick = judgeCardChoice(ctx, req)
            return if (pick != null) Action.RespondCard(pick.uid) else Action.Pass
        }
        if (req.need == "无懈可击") {
            if (difficulty == Difficulty.EASY) return Action.Pass // 简单难度不会用无懈可击
            return if (wantNegate(ctx, req)) Action.RespondCard(playable[0].cardId) else Action.Pass
        }
        return Action.Pass
    }

    /** 是否值得打出无懈可击：抵消敌人的增益 / 保护盟友不被减益 */
    private fun wantNegate(ctx: Ctx, req: RespondRequest): Boolean {
        val me = ctx.me
        val state = ctx.state
        val user = state.players.getOrNull(req.trickUser) ?: return false
        val target = state.players.getOrNull(req.trickTarget)
        val hard = difficulty == Difficulty.HARD
        val goodThreshold = if (hard) 0.15 else 0.3
        val allyThreshold = if (hard) -0.05 else -0.15
        return when (req.trickCard) {
            "无中生有" -> hostile(ctx, user) > goodThreshold
            "决斗", "过河拆桥", "顺手牵羊", "乐不思蜀", "借刀杀人", "火攻" -> {
                if (target == null || target.id == me.id) false
                else hostile(ctx, target) < allyThreshold
            }
            "南蛮入侵", "万箭齐发" -> {
                val h = hostile(ctx, user)
                val lack = me.hand.none { it.name == if (req.trickCard == "万箭齐发") "闪" else "杀" }
                h > (if (hard) 0.1 else 0.25) && me.hp <= (if (hard) 3 else 2) && lack
            }
            else -> false
        }
    }

    private fun discard(me: PlayerView, req: DiscardRequest): Action {
        val hand = me.hand.sortedBy { VALUE[it.name] ?: 2.0 }
        return Action.Discard(hand.take(req.count).map { it.uid })
    }

    private fun pick(ctx: Ctx, req: PickRequest): Action {
        // 五谷丰登：亮出的牌按价值挑最好的
        if (req.options.any { it.cardName.isNotEmpty() }) {
            val best = req.options.maxByOrNull { VALUE[it.cardName] ?: 2.0 } ?: req.options[0]
            return Action.Pick(best.id)
        }
        val tgt = ctx.state.players[req.targetId]
        val equip = req.options.firstOrNull { it.id != "hand" }
        val h = hostile(ctx, tgt)
        if (equip != null && (h > 0 || req.options.size == 1)) return Action.Pick(equip.id)
        return Action.Pick(req.options[0].id)
    }

    /** 【鬼才】改判：判断当前判定结果对友方是否有利，不利则从手牌里挑一张合适的替换 */
    private fun judgeCardChoice(ctx: Ctx, req: RespondRequest): com.sanguo.card.core.Card? {
        val me = ctx.me
        val owner = ctx.state.players.getOrNull(req.trickTarget) ?: return null
        val ally = hostile(ctx, owner) < 0
        val suit = req.judgeSuit
        val rank = req.judgeRank
        val isHeart = suit == "HEART"
        val isRed = suit == "HEART" || suit == "DIAMOND"
        val isSpadeBad = suit == "SPADE" && rank in 2..9

        // want(card) 返回这张牌是否满足期望；good 表示当前判定已经满足期望
        val want: (com.sanguo.card.core.Card) -> Boolean
        val good: Boolean
        when (req.trickCard) {
            "八卦阵" -> {
                // 友方想要红色生效，敌方想要黑色失效
                good = isRed == ally
                want = { c -> c.suit.red == ally }
            }
            "乐不思蜀" -> {
                // 友方想要红桃以免跳过出牌，敌方想要非红桃
                good = isHeart == ally
                want = { c -> (c.suit == com.sanguo.card.core.Suit.HEART) == ally }
            }
            "闪电" -> {
                // 友方想避开黑桃 2~9，敌方想命中
                good = isSpadeBad != ally
                want = { c -> (c.suit == com.sanguo.card.core.Suit.SPADE && c.rank in 2..9) == !ally }
            }
            else -> return null
        }
        if (good) return null
        return me.hand.filter(want).minByOrNull { VALUE[it.name] ?: 2.0 }
    }
}