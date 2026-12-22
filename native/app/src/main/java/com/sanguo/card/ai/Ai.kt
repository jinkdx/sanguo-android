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
import com.sanguo.card.core.isShaName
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
    "酒" to 3.6, "火杀" to 3.1, "雷杀" to 3.1, "兵粮寸断" to 2.2,
    "藤甲" to 4.2, "白银狮子" to 3.8, "仁王盾" to 4.0,
    "贯石斧" to 3.6, "青龙偃月刀" to 3.6, "方天画戟" to 3.4, "麒麟弓" to 3.4,
    "雌雄双股剑" to 3.4, "朱雀羽扇" to 3.2, "寒冰剑" to 3.2, "古锭刀" to 3.4,
    "丈八蛇矛" to 3.4,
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
            // 转化牌按转化后的牌名估值（武圣 / 龙胆 当【杀】、朱雀羽扇当【火杀】）
            val effName = a.asName.ifEmpty { card.name }
            val score = when {
                // 方天画戟多目标【杀】：逐个目标评估，有友军则不出
                effName == "杀" && targets.size > 1 -> {
                    val each = targets.map { scoreCard(ctx, "杀", listOf(it)) }
                    if (each.any { it < 0 }) -5.0 else each.sum() * 0.7
                }
                // 铁索连环双目标：只连未连环的敌人
                effName == "铁索连环" && targets.size > 1 -> {
                    if (targets.any { it.chained } || targets.any { hostile(ctx, it) <= 0.1 }) -1.0
                    else 2.0 + targets.sumOf { hostile(ctx, it) } * 1.2
                }
                else -> scoreCard(ctx, effName, targets)
            }
            if (score > bestScore) {
                bestScore = score
                best = a
            }
        }
        if (best != null) return if (best.recast) Action.Recast(best.cardId) else Action.PlayCard(best.cardId, best.targets, best.asName)
        // 刘备【仁德】：受伤且有友军时，把两张最不值钱的牌送过去回血
        val rende = req.skills.firstOrNull { it.id == "仁德" }
        if (rende != null && me.hp < me.maxHp && me.hand.size >= 2 &&
            ctx.state.players.any { it.alive && it.id != me.id && hostile(ctx, it) < -0.15 }
        ) return Action.UseSkill(rende.id)
        // 丈八蛇矛：手里没【杀】但够两张牌、攻击范围内有敌人时，两张手牌当【杀】
        val zb = req.skills.firstOrNull { it.id == "丈八蛇矛" }
        if (zb != null) {
            val enemy = ctx.state.players.filter {
                it.alive && it.id != me.id && hostile(ctx, it) > 0.2 && dist(ctx.state, me, it) <= 3 &&
                    !(it.general == com.sanguo.card.core.General.ZHUGE_LIANG && it.hand.isEmpty())
            }.maxByOrNull { hostile(ctx, it) + if (it.hp <= 1) 0.5 else 0.0 }
            if (enemy != null && me.hand.size >= 2) {
                val low2 = me.hand.sortedBy { VALUE[it.name] ?: 2.0 }.take(2).sumOf { VALUE[it.name] ?: 2.0 }
                if (low2 <= 6.5 || enemy.hp <= 1) return Action.UseSkill(zb.id)
            }
        }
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
            "杀", "火杀", "雷杀" -> {
                if (tgt == null) return 0.0
                if (h < -0.2) return -5.0
                val armor = tgt.equips[Slot.ARMOR]?.name
                // 藤甲：普通杀无效，火杀伤害 +1
                if (name == "杀" && armor == "藤甲") return -4.0
                if (name != "火杀" && armor == "仁王盾") return -1.0
                var s = 3 + h * 4
                if (tgt.hp <= 1) s += 3
                if (armor == "八卦阵") s -= 0.8
                if (name == "火杀" && armor == "藤甲") s += 3.0
                if (armor == "白银狮子" && tgt.hp > 2) s -= 0.6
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
                else if (h > 0.15) 2.2 + h * 1.2 else -1.0
            }
            "酒" -> {
                if (me.drunk || me.jiuUsed) -1.0
                else {
                    val canSha = me.shaCount == 0 || me.general == com.sanguo.card.core.General.ZHANGFEI || me.equips[Slot.WEAPON]?.name == "诸葛连弩"
                    val hasSha = canSha && me.hand.any { isShaName(it.name) }
                    val range = me.equips[Slot.WEAPON]?.let { w ->
                        when (w.name) {
                            "诸葛连弩" -> 1; "青釭剑", "雌雄双股剑", "寒冰剑", "古锭刀" -> 2
                            "贯石斧", "青龙偃月刀" -> 3; "方天画戟", "朱雀羽扇" -> 4; "麒麟弓" -> 5; else -> 1
                        }
                    } ?: 1
                    val hasTarget = others.any { hostile(ctx, it) > 0.2 && dist(state, me, it) <= range }
                    // 手里有杀且敌人在攻击范围内：先喝酒再出杀，让伤害 +1
                    if (hasSha && hasTarget) 9.0 else 0.2
                }
            }
            "兵粮寸断" -> if (tgt == null) 0.0 else if (h > 0.2) 2.5 + h * 2.5 else -4.0
            "火攻" -> {
                if (tgt == null || tgt.hand.isEmpty()) 0.0
                else if (h > 0.1) 2.4 + h * 3 else -4.0
            }
            "乐不思蜀" -> if (tgt == null) 0.0 else if (h > 0.2) 2.5 + h * 3 else -4.0
            "闪电" -> 0.6
            "诸葛连弩" -> if (me.equips[Slot.WEAPON] != null) 3.5 else 4.5
            "青釭剑", "贯石斧", "青龙偃月刀", "方天画戟", "麒麟弓", "雌雄双股剑", "朱雀羽扇", "寒冰剑", "古锭刀", "丈八蛇矛" ->
                if (me.equips[Slot.WEAPON] != null) 2.6 else 3.8
            "八卦阵" -> if (me.equips[Slot.ARMOR] != null) 1.0 else 5.0
            "藤甲" -> if (me.equips[Slot.ARMOR] != null) 1.0 else 4.4
            "仁王盾" -> if (me.equips[Slot.ARMOR] != null) 1.0 else 4.2
            "白银狮子" -> if (me.equips[Slot.ARMOR] != null) 1.0 else 3.6
            "的卢", "赤兔" -> 2.6
            else -> 0.0
        }
    }

    private fun respond(ctx: Ctx, req: RespondRequest): Action {
        val me = ctx.me
        val state = ctx.state
        val playable = req.actions.filter { it.kind != RespondKind.PASS }
        if (playable.isEmpty()) return Action.Pass

        // 雌雄双股剑：被指定为目标的异性选择弃一张手牌，否则对方摸一张
        if (req.need == "雌雄双股剑") {
            val user = state.players.getOrNull(req.trickUser)
            if (user != null && hostile(ctx, user) > 0.1) {
                val cards = playable.filter { it.kind == RespondKind.CARD }
                val low = cards.minByOrNull { o -> VALUE[me.hand.firstOrNull { it.uid == o.cardId }?.name] ?: 2.0 }
                if (low != null) return Action.RespondCard(low.cardId)
            }
            return Action.Pass
        }
        // 武器确认类：贯石斧 / 麒麟弓 / 寒冰剑（actions 里是 SKILL 确认项）
        if (req.need == "贯石斧" || req.need == "麒麟弓" || req.need == "寒冰剑") {
            val tgt = state.players.getOrNull(req.trickTarget) ?: return Action.Pass
            val skill = playable.firstOrNull { it.kind == RespondKind.SKILL } ?: return Action.Pass
            val ok = when (req.need) {
                "贯石斧" -> hostile(ctx, tgt) > 0.2 && me.hand.size >= 2
                "麒麟弓" -> hostile(ctx, tgt) > 0.1
                else -> hostile(ctx, tgt) > 0.25 &&
                    (tgt.hand.size + tgt.equips.values.count { it != null }) >= 2
            }
            return if (ok) Action.RespondCard(skill.cardId) else Action.Pass
        }
        // 张辽【突袭】：有其他角色有手牌时，用「偷牌」代替摸牌
        if (req.need == "突袭") {
            val skill = playable.firstOrNull { it.kind == RespondKind.SKILL } ?: return Action.Pass
            val targets = state.players.filter { it.alive && it.id != me.id && it.hand.isNotEmpty() }
            val enemies = targets.count { hostile(ctx, it) > 0.1 }
            val ok = targets.size >= 2 || enemies >= 1
            return if (ok) Action.RespondCard(skill.cardId) else Action.Pass
        }
        // 甄姬【洛神】：黑色牌已到手，继续判定稳赚
        if (req.need == "洛神") {
            val skill = playable.firstOrNull { it.kind == RespondKind.SKILL } ?: return Action.Pass
            return Action.RespondCard(skill.cardId)
        }
        // 夏侯惇【刚烈】：弃两张牌还是吃 1 点伤害
        if (req.need == "刚烈") {
            val skill = playable.firstOrNull { it.kind == RespondKind.SKILL } ?: return Action.Pass
            val low2 = me.hand.sortedBy { VALUE[it.name] ?: 2.0 }.take(2).sumOf { VALUE[it.name] ?: 2.0 }
            return if (me.hp <= 1 || low2 <= 4.5) Action.RespondCard(skill.cardId) else Action.Pass
        }
        if (req.need == "闪") {
            val cards = playable.filter { it.kind == RespondKind.CARD }
            if (cards.isNotEmpty()) {
                // 真【闪】优先；转化牌（倾国 / 龙胆）挑最不值钱的一张
                val best = cards.minByOrNull {
                    (if (it.asName.isNotEmpty()) 10.0 else 0.0) + (VALUE[me.hand.firstOrNull { c -> c.uid == it.cardId }?.name] ?: 2.0)
                }!!
                return Action.RespondCard(best.cardId, best.asName)
            }
            val a = playable[0]
            return if (a.kind == RespondKind.BAGUA) Action.Bagua else Action.RespondCard(a.cardId, a.asName)
        }
        if (req.need == "杀") {
            val a = playable[0]
            // 技能出杀：激将（蜀势力代出）/ 丈八蛇矛（两张手牌当杀）
            if (a.kind == RespondKind.SKILL) {
                if (req.trickCard == "激将") {
                    val lord = state.players.getOrNull(req.trickUser) ?: return Action.Pass
                    return if (hostile(ctx, lord) < 0.05) Action.RespondCard(a.cardId) else Action.Pass
                }
                if (req.trickCard == "青龙偃月刀" || req.trickCard == "借刀杀人") return Action.Pass
                val low2 = me.hand.sortedBy { VALUE[it.name] ?: 2.0 }.take(2).sumOf { VALUE[it.name] ?: 2.0 }
                return if (low2 <= 7.0 || me.hp <= 1) Action.RespondCard(a.cardId) else Action.Pass
            }
            // 青龙偃月刀：被闪抵消后是否追击同一目标
            if (req.trickCard == "青龙偃月刀") {
                val tgt = state.players.getOrNull(req.trickTarget) ?: return Action.Pass
                return if (hostile(ctx, tgt) > 0.0) Action.RespondCard(a.cardId, a.asName) else Action.Pass
            }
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
        // 锦囊已被抵消：此时打出无懈可击是「反制」，让锦囊重新生效——只有原本不想抵消它时才值得反制
        val restore = req.negated
        if (restore && user.id == me.id) return true
        val base = when (req.trickCard) {
            "无中生有" -> hostile(ctx, user) > goodThreshold
            "五谷丰登" -> target != null && target.id != me.id && hostile(ctx, target) > goodThreshold
            "铁索连环" -> target != null && !target.chained && hostile(ctx, user) > goodThreshold &&
                (target.id == me.id || hostile(ctx, target) < allyThreshold)
            "决斗", "过河拆桥", "顺手牵羊", "乐不思蜀", "兵粮寸断", "借刀杀人", "火攻" -> {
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
        // 已被抵消时：原本不想抵消的锦囊（友方受益 / 敌方受损）就反制让它重新生效
        return if (restore) !base else base
    }

    private fun discard(me: PlayerView, req: DiscardRequest): Action {
        val hand = me.hand.sortedBy { VALUE[it.name] ?: 2.0 }
        return Action.Discard(hand.take(req.count).map { it.uid })
    }

    private fun pick(ctx: Ctx, req: PickRequest): Action {
        val me = ctx.me
        // 诸葛亮【观星】：好牌留顶，废牌放底
        if (req.prompt.startsWith("【观星】")) {
            val name = req.options.firstOrNull()?.cardName ?: ""
            val want = if ((VALUE[name] ?: 2.0) >= 2.4) "top" else "bottom"
            return Action.Pick(req.options.firstOrNull { it.id == want }?.id ?: req.options.firstOrNull()?.id ?: "top")
        }
        // 张辽【突袭】：优先拿敌人、手牌多的人，没有值得拿的就跳过第二张
        if (req.prompt.startsWith("【突袭】")) {
            val pids = req.options.filter { it.id.startsWith("pid:") }
            val scored = pids.mapNotNull { o ->
                val q = ctx.state.players.getOrNull(o.id.removePrefix("pid:").toIntOrNull() ?: -1) ?: return@mapNotNull null
                q to (hostile(ctx, q) * 3.0 + q.hand.size * 0.15)
            }
            val best = scored.maxByOrNull { it.second }
            if (best != null && (best.second > 0.35 || req.options.none { it.id == "skip" })) return Action.Pick("pid:${best.first.id}")
            return Action.Pick(req.options.firstOrNull { it.id == "skip" }?.id ?: pids.firstOrNull()?.id ?: req.options[0].id)
        }
        // 郭嘉【遗计】：优先把牌交给队里最需要的人（血少 / 手牌少），否则自己留着
        if (req.prompt.startsWith("【遗计】")) {
            val ally = req.options.filter { it.id.startsWith("pid:") }.mapNotNull { o ->
                ctx.state.players.getOrNull(o.id.removePrefix("pid:").toIntOrNull() ?: -1)
            }.filter { hostile(ctx, it) < -0.15 }.minByOrNull { it.hp * 2 + it.hand.size }
            return Action.Pick(if (ally != null) "pid:${ally.id}" else "self")
        }
        // 刘备【仁德】：选友军为目标，送最不值钱的两张牌，然后点完成
        if (req.prompt.startsWith("【仁德】")) {
            if (req.options.any { it.id == "done" }) {
                val given = Regex("已选 (\\d+) 张").find(req.prompt)?.groupValues?.get(1)?.toInt() ?: 0
                if (given < 2) {
                    val cards = req.options.filter { it.id.startsWith("card:") }
                    val low = cards.minByOrNull { o -> VALUE[me.hand.firstOrNull { "card:${it.uid}" == o.id }?.name] ?: 2.0 }
                    if (low != null) return Action.Pick(low.id)
                }
                return Action.Pick("done")
            }
            val ally = req.options.filter { it.id.startsWith("pid:") }.mapNotNull { o ->
                ctx.state.players.getOrNull(o.id.removePrefix("pid:").toIntOrNull() ?: -1)
            }.minByOrNull { hostile(ctx, it) * 3.0 + it.hp * 0.2 }
            return Action.Pick(ally?.let { "pid:${it.id}" } ?: req.options[0].id)
        }
        // 丈八蛇矛：选最有敌意的目标
        if (req.prompt.startsWith("【丈八蛇矛】")) {
            val tgt = req.options.filter { it.id.startsWith("pid:") }.mapNotNull { o ->
                ctx.state.players.getOrNull(o.id.removePrefix("pid:").toIntOrNull() ?: -1)
            }.maxByOrNull { hostile(ctx, it) + if (it.hp <= 1) 0.5 else 0.0 }
            return Action.Pick(tgt?.let { "pid:${it.id}" } ?: req.options[0].id)
        }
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
            "兵粮寸断" -> {
                // 友方想要梅花以免跳过摸牌，敌方想要非梅花
                val isClub = suit == "CLUB"
                good = isClub == ally
                want = { c -> (c.suit == com.sanguo.card.core.Suit.CLUB) == ally }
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