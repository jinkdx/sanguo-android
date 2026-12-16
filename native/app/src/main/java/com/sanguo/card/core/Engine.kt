package com.sanguo.card.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.min

// 规则内核：纯 Kotlin，不依赖 Android / Compose，可被界面、AI、单元测试三种方式驱动

enum class Role(val label: String) { LORD("主公"), LOYAL("忠臣"), REBEL("反贼"), SPY("内奸") }

data class PlayerView(
    val id: Int,
    val seat: Int,
    val name: String,
    val role: Role,
    val alive: Boolean,
    val hp: Int,
    val maxHp: Int,
    val hand: List<Card>,
    val equips: Map<Slot, Card?>,
    val judgeZone: List<Card>,
    val revealed: Boolean,
)

data class FxEvent(val a: Int, val b: Int, val kind: String)

/** 面向表现层的一次性事件：出牌横幅 / 伤害飘字 / 音效都由它驱动 */
data class Fx(val seq: Int = 0, val kind: String = "", val text: String = "", val targetId: Int = -1)

data class GameState(
    val seed: Int = 0,
    val players: List<PlayerView> = emptyList(),
    val log: List<String> = emptyList(),
    val events: List<FxEvent> = emptyList(),
    val winner: String? = null,
    val winnerText: String = "",
    val currentSeat: Int = 0,
    val turn: Int = 0,
    val deckCount: Int = 0,
    val discardCount: Int = 0,
    val finished: Boolean = false,
    val fx: Fx = Fx(),
)

class Player(
    val id: Int,
    val seat: Int,
    val name: String,
    val role: Role,
    val maxHp: Int,
    val agent: Agent,
) {
    var alive: Boolean = true
    var hp: Int = maxHp
    var hand: MutableList<Card> = mutableListOf()
    var equips: MutableMap<Slot, Card?> = mutableMapOf(
        Slot.WEAPON to null, Slot.ARMOR to null, Slot.PLUS_HORSE to null, Slot.MINUS_HORSE to null
    )
    var judgeZone: MutableList<Card> = mutableListOf()
    var shaCount: Int = 0
    var skipPlay: Boolean = false
    var revealed: Boolean = role == Role.LORD

    fun view() = PlayerView(
        id, seat, name, role, alive, hp, maxHp,
        hand.toList(), equips.toMap(), judgeZone.toList(), revealed
    )
}

private const val DECK_SIZE = 90
private val NAMES = listOf("你", "曹操", "孙权", "张飞", "貂蝉")

class Game(val seed: Int, private val agents: List<Agent>) {

    private val rng = Mulberry32(seed)
    private val _state = MutableStateFlow(GameState(seed = seed))
    val state: StateFlow<GameState> = _state

    private val players = mutableListOf<Player>()
    private var deck: MutableList<Card> = mutableListOf()
    private var discard: MutableList<Card> = mutableListOf()
    private val log = mutableListOf<String>()
    private val events = mutableListOf<FxEvent>()
    private var winner: String? = null
    private var winnerText: String = ""
    private var currentSeat: Int = 0
    private var turnCount: Int = 0
    private var finished: Boolean = false
    private var fxSeq = 0
    private var fx = Fx()

    /** 存档记录器：每个玩家（真人或 AI）做出的动作都按顺序记下 */
    var recorder: MutableList<RecordedStep>? = null

    private fun emit(kind: String, text: String, targetId: Int = -1) {
        fx = Fx(++fxSeq, kind, text, targetId)
    }

    // ---------- 初始化 ----------
    fun setup() {
        val rolePool = shuffled(listOf(Role.LOYAL, Role.REBEL, Role.REBEL, Role.SPY), rng)
        val roles = listOf(Role.LORD) + rolePool
        deck = shuffled(buildDeck(), rng)
        players.clear()
        roles.forEachIndexed { i, role ->
            val hp = if (role == Role.LORD) 5 else 4
            players += Player(i, i, NAMES[i], role, hp, agents[i])
        }
        for (p in players) draw(p, 4)
        sync()
    }

    suspend fun start(): String? {
        log("牌局开始（随机种子 $seed）")
        log("你是【主公】，清剿反贼与内奸即可获胜")
        sync()
        while (winner == null) {
            turnCount++
            if (turnCount > 400) {
                winner = "draw"
                winnerText = "对局超时（平局）"
                break
            }
            val p = players[currentSeat]
            if (!p.alive) {
                advanceSeat()
                continue
            }
            sync()
            takeTurn(p)
        }
        finished = true
        log("对局结束：$winnerText")
        emit(if (winner == "lord") "win" else "lose", winnerText)
        sync()
        return winner
    }

    // ---------- 座位与距离 ----------
    private fun aliveList(): List<Player> = players.filter { it.alive }

    private fun advanceSeat() {
        var seat = currentSeat
        for (i in 0 until 5) {
            seat = (seat + 1) % players.size
            if (players[seat].alive) break
        }
        currentSeat = seat
    }

    private fun nextAlive(p: Player): Player? {
        var seat = p.seat
        for (i in 0 until 5) {
            seat = (seat + 1) % players.size
            val q = players[seat]
            if (q.alive && q !== p) return q
        }
        return null
    }

    /** 从 p 的下家开始，按座位顺序列出所有存活的其他玩家 */
    private fun othersFrom(p: Player): List<Player> {
        val out = mutableListOf<Player>()
        var seat = p.seat
        for (i in 0 until players.size - 1) {
            seat = (seat + 1) % players.size
            val q = players[seat]
            if (q.alive) out += q
        }
        return out
    }

    private fun circleDistance(a: Player, b: Player): Int {
        val alive = aliveList().sortedBy { it.seat }
        if (alive.size < 2) return 99
        val ia = alive.indexOfFirst { it.id == a.id }
        val ib = alive.indexOfFirst { it.id == b.id }
        if (ia < 0 || ib < 0) return 99
        val d = kotlin.math.abs(ia - ib)
        return min(d, alive.size - d)
    }

    private fun distance(src: Player, tgt: Player): Int {
        var d = circleDistance(src, tgt)
        if (src.equips[Slot.MINUS_HORSE] != null) d -= 1
        if (tgt.equips[Slot.PLUS_HORSE] != null) d += 1
        return max(1, d)
    }

    private fun attackRange(p: Player): Int {
        val w = p.equips[Slot.WEAPON]
        return if (w != null) META[w.name]?.range ?: 1 else 1
    }

    private fun inRange(src: Player, tgt: Player): Boolean = distance(src, tgt) <= attackRange(src)

    private fun shaLimit(p: Player): Int = if (p.equips[Slot.WEAPON]?.name == "诸葛连弩") Int.MAX_VALUE else 1

    // ---------- 牌堆 ----------
    private fun drawOne(): Card? {
        if (deck.isEmpty()) {
            if (discard.isEmpty()) return null
            deck = shuffled(discard, rng)
            discard = mutableListOf()
            log("弃牌堆洗回牌堆")
        }
        return deck.removeAt(deck.size - 1)
    }

    private fun draw(p: Player, count: Int): List<Card> {
        val got = mutableListOf<Card>()
        for (i in 0 until count) {
            val c = drawOne() ?: break
            p.hand += c
            got += c
        }
        return got
    }

    private fun toDiscard(card: Card?) { if (card != null) discard += card }
    private fun removeFromHand(p: Player, card: Card) { p.hand.removeAll { it.uid == card.uid } }

    // ---------- 输出 ----------
    private fun log(text: String) {
        log += text
        while (log.size > 400) log.removeAt(0)
    }

    private fun sync() {
        _state.value = GameState(
            seed = seed,
            players = players.map { it.view() },
            log = log.toList(),
            events = events.toList(),
            winner = winner,
            winnerText = winnerText,
            currentSeat = currentSeat,
            turn = turnCount,
            deckCount = deck.size,
            discardCount = discard.size,
            finished = finished,
            fx = fx,
        )
    }

    private fun recordEvent(a: Player?, b: Player?, kind: String) {
        if (a == null || b == null || a === b) return
        events += FxEvent(a.id, b.id, kind)
    }

    private suspend fun ask(p: Player, req: Request): Action {
        sync()
        val action = p.agent.choose(p.id, req, _state.value)
        recorder?.add(RecordedStep(p.id, action))
        return action
    }

    // ---------- 回合流程 ----------
    private suspend fun takeTurn(p: Player) {
        currentSeat = p.seat
        p.shaCount = 0
        p.skipPlay = false
        log("── ${p.name} 的回合 ──")
        sync()

        judgePhase(p)
        if (!p.alive || winner != null) return

        draw(p, 2)
        log("${p.name} 摸两张牌")
        sync()

        if (!p.skipPlay) playPhase(p)
        if (!p.alive || winner != null) return

        discardPhase(p)
        advanceSeat()
    }

    private suspend fun judgePhase(p: Player) {
        val zone = p.judgeZone.toList()
        for (card in zone) {
            if (!p.alive || winner != null) return
            p.judgeZone.removeAll { it.uid == card.uid }
            val judge = drawOne() ?: return
            log("${p.name} 判定（${card.name}）：${cardLabel(judge)}")
            toDiscard(judge)

            when (card.name) {
                "乐不思蜀" -> {
                    toDiscard(card)
                    if (judge.suit == Suit.HEART) {
                        log("红桃，【乐不思蜀】失效")
                    } else {
                        p.skipPlay = true
                        log("非红桃，跳过出牌阶段")
                    }
                }
                "闪电" -> {
                    if (judge.suit == Suit.SPADE && judge.rank in 2..9) {
                        toDiscard(card)
                        log("黑桃 2~9，【闪电】命中！")
                        emit("judge", "${p.name} 【闪电】命中！", p.id)
                        damage(null, p, 3, "thunder")
                    } else {
                        val nxt = nextAlive(p)
                        if (nxt != null) {
                            nxt.judgeZone += card
                            log("【闪电】移动到 ${nxt.name} 的判定区")
                        } else {
                            toDiscard(card)
                        }
                    }
                }
                else -> toDiscard(card)
            }
            sync()
        }
    }

    // ---------- 出牌阶段 ----------
    private fun legalPlayActions(p: Player): List<PlayOption> {
        val acts = mutableListOf<PlayOption>()
        for (c in p.hand) {
            val meta = META[c.name] ?: continue
            if (c.name == "闪" || c.name == "桃") continue

            when {
                c.name == "杀" -> {
                    if (p.shaCount >= shaLimit(p)) continue
                    for (t in players) {
                        if (t.alive && t !== p && inRange(p, t)) acts += PlayOption(c.uid, listOf(t.id))
                    }
                }
                meta.kind == CardKind.EQUIP -> acts += PlayOption(c.uid, emptyList())
                c.name == "无中生有" || c.name == "桃园结义" || c.name == "万箭齐发" || c.name == "南蛮入侵" ->
                    acts += PlayOption(c.uid, emptyList())
                c.name == "过河拆桥" -> {
                    for (t in players) if (t.alive && t !== p && cardCount(t) > 0) acts += PlayOption(c.uid, listOf(t.id))
                }
                c.name == "顺手牵羊" -> {
                    for (t in players) if (t.alive && t !== p && cardCount(t) > 0 && distance(p, t) <= 1) acts += PlayOption(c.uid, listOf(t.id))
                }
                c.name == "决斗" -> {
                    for (t in players) if (t.alive && t !== p) acts += PlayOption(c.uid, listOf(t.id))
                }
                c.name == "闪电" -> {
                    if (p.judgeZone.none { it.name == "闪电" }) acts += PlayOption(c.uid, listOf(p.id))
                }
                c.name == "乐不思蜀" -> {
                    for (t in players) if (t.alive && t !== p && t.judgeZone.none { it.name == "乐不思蜀" }) acts += PlayOption(c.uid, listOf(t.id))
                }
            }
        }
        return acts
    }

    private fun cardCount(p: Player): Int = p.hand.size + p.equips.values.count { it != null }

    private suspend fun playPhase(p: Player) {
        while (p.alive && winner == null) {
            val actions = legalPlayActions(p)
            val ans = ask(p, PlayRequest(actions))
            if (ans !is Action.PlayCard) break
            val card = p.hand.firstOrNull { it.uid == ans.cardId } ?: continue
            val target = ans.targets.firstOrNull()?.let { id -> players.getOrNull(id) }
            playCard(p, card, target)
            if (p.hand.isEmpty()) break
        }
    }

    private suspend fun playCard(p: Player, card: Card, target: Player?) {
        val meta = META[card.name] ?: return

        if (meta.kind == CardKind.EQUIP) {
            removeFromHand(p, card)
            val slot = meta.slot!!
            val old = p.equips[slot]
            p.equips[slot] = card
            if (old != null) toDiscard(old)
            log("${p.name} 装备【${card.name}】${if (old != null) "（替换【${old.name}】）" else ""}")
            emit("card", "${p.name} 装备【${card.name}】", p.id)
            sync()
            return
        }

        if (card.name == "杀") {
            val tgt = target ?: return
            removeFromHand(p, card)
            toDiscard(card)
            p.shaCount++
            log("${p.name} 对 ${tgt.name} 使用【杀】")
            recordEvent(p, tgt, "harm")
            emit("attack", "${p.name} → ${tgt.name}【杀】", tgt.id)
            sync()
            val ignoreArmor = p.equips[Slot.WEAPON]?.name == "青釭剑"
            val dodged = requireCard(tgt, "闪", "【杀】来自 ${p.name}", ignoreArmor)
            if (dodged) log("${tgt.name} 闪避成功") else damage(p, tgt, 1)
            return
        }

        if (card.name == "决斗") {
            val tgt = target ?: return
            removeFromHand(p, card)
            toDiscard(card)
            log("${p.name} 对 ${tgt.name} 使用【决斗】")
            recordEvent(p, tgt, "harm")
            emit("attack", "${p.name} → ${tgt.name}【决斗】", tgt.id)
            sync()
            var atk = tgt
            var def = p
            while (true) {
                val ok = requireCard(atk, "杀", "【决斗】中需打出【杀】")
                if (!ok) {
                    damage(def, atk, 1, reason = "${atk.name} 未能打出【杀】")
                    break
                }
                val tmp = atk; atk = def; def = tmp
            }
            return
        }

        removeFromHand(p, card)
        if (meta.kind != CardKind.DELAYED) toDiscard(card)
        val tgtName = target?.name
        emit("card", if (tgtName != null) "${p.name} → $tgtName【${card.name}】" else "${p.name} 使用【${card.name}】", target?.id ?: -1)
        resolveTrick(p, card, target)
    }

    private suspend fun resolveTrick(p: Player, card: Card, target: Player?) {
        when (card.name) {
            "无中生有" -> {
                log("${p.name} 使用【无中生有】")
                draw(p, 2)
                sync()
            }

            "桃园结义" -> {
                log("${p.name} 使用【桃园结义】")
                for (q in players) {
                    if (q.alive && q.hp < q.maxHp) {
                        q.hp++
                        log("${q.name} 回复 1 点体力")
                        recordEvent(p, q, "help")
                    }
                }
                sync()
            }

            "万箭齐发" -> {
                log("${p.name} 使用【万箭齐发】")
                for (q in othersFrom(p)) {
                    if (!q.alive) continue
                    recordEvent(p, q, "harm")
                    val ok = requireCard(q, "闪", "【万箭齐发】")
                    if (!ok) damage(p, q, 1)
                    if (winner != null) break
                }
            }

            "南蛮入侵" -> {
                log("${p.name} 使用【南蛮入侵】")
                for (q in othersFrom(p)) {
                    if (!q.alive) continue
                    recordEvent(p, q, "harm")
                    val ok = requireCard(q, "杀", "【南蛮入侵】")
                    if (!ok) damage(p, q, 1)
                    if (winner != null) break
                }
            }

            "过河拆桥", "顺手牵羊" -> {
                val tgt = target ?: return
                val steal = card.name == "顺手牵羊"
                log("${p.name} 对 ${tgt.name} 使用【${card.name}】")
                recordEvent(p, tgt, "harm")
                sync()
                val picked = pickCardFrom(p, tgt, if (steal) "拿" else "弃") ?: return
                if (picked.slot == null) tgt.hand.removeAll { it.uid == picked.card.uid }
                else tgt.equips[picked.slot] = null
                if (steal) {
                    p.hand += picked.card
                    log("${p.name} 获得${if (picked.slot == null) "一张手牌" else "【${picked.card.name}】"}")
                } else {
                    toDiscard(picked.card)
                    log("弃置${tgt.name}的${if (picked.slot == null) "一张手牌" else "【${picked.card.name}】"}")
                }
                sync()
            }

            "乐不思蜀" -> {
                val tgt = target ?: return
                tgt.judgeZone += card
                log("${p.name} 对 ${tgt.name} 使用【乐不思蜀】")
                sync()
            }

            "闪电" -> {
                p.judgeZone += card
                log("${p.name} 使用【闪电】")
                sync()
            }
        }
    }

    private data class Picked(val slot: Slot?, val card: Card)

    /** 从目标处选一张牌（手牌随机，装备可见） */
    private suspend fun pickCardFrom(actor: Player, target: Player, verb: String): Picked? {
        val options = mutableListOf<PickOption>()
        if (target.hand.isNotEmpty()) options += PickOption("hand", "手牌（随机一张）")
        for ((slot, c) in target.equips) if (c != null) options += PickOption(slot.name, c.name)
        if (options.isEmpty()) return null

        val opt = if (options.size == 1) options[0] else {
            val ans = ask(actor, PickRequest("$verb ${target.name} 的哪张牌？", target.id, options))
            options.firstOrNull { it.id == (ans as? Action.Pick)?.optionId } ?: options[0]
        }
        val slot = if (opt.id == "hand") null else Slot.valueOf(opt.id)
        val card = if (slot == null) target.hand[rng.nextInt(target.hand.size)] else target.equips[slot]!!
        return Picked(slot, card)
    }

    /** 请求打出某类牌（闪/杀/桃）或发动八卦阵，返回是否成功 */
    private suspend fun requireCard(p: Player, need: String, reason: String, ignoreArmor: Boolean = false): Boolean {
        while (true) {
            val actions = mutableListOf<RespondOption>()
            p.hand.filter { it.name == need }.forEach { actions += RespondOption(RespondKind.CARD, it.uid) }
            if (need == "闪" && !ignoreArmor && p.equips[Slot.ARMOR]?.name == "八卦阵") {
                actions += RespondOption(RespondKind.BAGUA)
            }
            if (actions.isEmpty()) return false
            actions += RespondOption(RespondKind.PASS)

            val ans = ask(p, RespondRequest(need, reason, actions = actions))
            when (ans) {
                Action.Pass -> return false
                Action.Bagua -> {
                    val j = drawOne() ?: return false
                    log("${p.name} 发动【八卦阵】判定：${cardLabel(j)}")
                    toDiscard(j)
                    if (j.suit.red) {
                        log("判定为红色，视为打出【闪】")
                        emit("judge", "${p.name} 【八卦阵】生效", p.id)
                        return true
                    }
                    log("判定为黑色，八卦阵失效")
                }
                is Action.RespondCard -> {
                    val card = p.hand.firstOrNull { it.uid == ans.cardId } ?: continue
                    removeFromHand(p, card)
                    toDiscard(card)
                    log("${p.name} 打出【${card.name}】")
                    sync()
                    return true
                }
                else -> return false
            }
        }
    }

    // ---------- 伤害 / 回复 / 死亡 ----------
    private suspend fun damage(src: Player?, tgt: Player, amount: Int, nature: String = "normal", reason: String = "") {
        if (!tgt.alive) return
        tgt.hp -= amount
        log("${tgt.name} 受到 $amount 点${if (nature == "thunder") "雷电" else ""}伤害（${tgt.hp}/${tgt.maxHp}）${if (reason.isNotEmpty()) "，$reason" else ""}")
        recordEvent(src, tgt, "harm")
        emit("damage", "-$amount", tgt.id)
        sync()
        if (tgt.hp <= 0) dying(tgt, src)
    }

    private suspend fun heal(p: Player, amount: Int, src: Player? = null) {
        if (p.hp >= p.maxHp) return
        p.hp = min(p.maxHp, p.hp + amount)
        log("${p.name} 回复 $amount 点体力（${p.hp}/${p.maxHp}）")
        recordEvent(src, p, "help")
        emit("heal", "+$amount", p.id)
        sync()
    }

    private suspend fun dying(p: Player, killer: Player?) {
        log("${p.name} 濒死！")
        sync()
        val order = listOf(p) + othersFrom(p)
        for (q in order) {
            if (!q.alive) continue
            while (p.hp <= 0) {
                if (q.hand.none { it.name == "桃" }) break
                val actions = q.hand.filter { it.name == "桃" }.map { RespondOption(RespondKind.CARD, it.uid) } +
                    RespondOption(RespondKind.PASS)
                val ans = ask(q, RespondRequest("桃", "${p.name} 濒死，是否使用【桃】", dyingId = p.id, actions = actions))
                if (ans !is Action.RespondCard) break
                val card = q.hand.firstOrNull { it.uid == ans.cardId } ?: break
                removeFromHand(q, card)
                toDiscard(card)
                log("${q.name} 使用【桃】救 ${p.name}")
                if (q !== p) recordEvent(q, p, "help")
                heal(p, 1)
                if (p.hp > 0) {
                    log("${p.name} 脱离濒死")
                    return
                }
            }
            if (p.hp > 0) return
        }
        killPlayer(p, killer)
    }

    private fun killPlayer(p: Player, killer: Player?) {
        p.alive = false
        p.hp = 0
        p.revealed = true
        p.hand.forEach { toDiscard(it) }
        p.equips.values.forEach { if (it != null) toDiscard(it) }
        p.judgeZone.forEach { toDiscard(it) }
        p.hand = mutableListOf()
        p.equips = mutableMapOf(Slot.WEAPON to null, Slot.ARMOR to null, Slot.PLUS_HORSE to null, Slot.MINUS_HORSE to null)
        p.judgeZone = mutableListOf()
        log("${p.name} 阵亡，身份是【${p.role.label}】")
        sync()

        if (killer != null && killer.alive) {
            if (p.role == Role.REBEL) {
                draw(killer, 3)
                log("${killer.name} 击杀反贼，摸三张牌")
            } else if (p.role == Role.LOYAL && killer.role == Role.LORD) {
                killer.hand.forEach { toDiscard(it) }
                killer.equips.values.forEach { if (it != null) toDiscard(it) }
                killer.hand = mutableListOf()
                killer.equips = mutableMapOf(Slot.WEAPON to null, Slot.ARMOR to null, Slot.PLUS_HORSE to null, Slot.MINUS_HORSE to null)
                log("主公误杀忠臣，弃置所有手牌与装备")
            }
        }
        sync()
        checkWin()
    }

    private fun checkWin() {
        val lord = players.first { it.role == Role.LORD }
        val alive = aliveList()
        if (!lord.alive) {
            if (alive.size == 1 && alive[0].role == Role.SPY) {
                winner = "spy"
                winnerText = "内奸获胜！"
            } else {
                winner = "rebel"
                winnerText = "反贼获胜！"
            }
            return
        }
        val evil = alive.filter { it.role == Role.REBEL || it.role == Role.SPY }
        if (evil.isEmpty()) {
            winner = "lord"
            winnerText = "主公与忠臣获胜！"
        }
    }

    // ---------- 弃牌阶段 ----------
    private suspend fun discardPhase(p: Player) {
        val limit = max(0, p.hp)
        if (p.hand.size <= limit) return
        var need = p.hand.size - limit
        while (need > 0) {
            val ans = ask(p, DiscardRequest(need, p.hand.map { it.uid }))
            val ids = ((ans as? Action.Discard)?.cardIds ?: emptyList()).take(need)
            if (ids.isEmpty()) break
            for (id in ids) {
                val c = p.hand.firstOrNull { it.uid == id } ?: continue
                removeFromHand(p, c)
                toDiscard(c)
            }
            log("${p.name} 弃置 ${ids.size} 张牌")
            need = p.hand.size - limit
            sync()
        }
    }

    companion object {
        const val TOTAL_CARDS = DECK_SIZE
    }
}