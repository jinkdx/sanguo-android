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
    val general: General = General.ZHANGFEI,
    val chained: Boolean = false,
    val drunk: Boolean = false,
    val jiuUsed: Boolean = false,
    val shaCount: Int = 0,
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
    val general: General = General.ZHANGFEI,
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
    var kurouUsed: Boolean = false
    var chained: Boolean = false
    var luoyi: Boolean = false
    var revealed: Boolean = role == Role.LORD
    var drunk: Boolean = false
    var jiuUsed: Boolean = false
    var skipDraw: Boolean = false
    var rendeUsed: Boolean = false
    var rendeGiven: Int = 0

    fun view() = PlayerView(
        id, seat, name, role, alive, hp, maxHp,
        hand.toList(), equips.toMap(), judgeZone.toList(), revealed, general, chained, drunk, jiuUsed, shaCount
    )
}

private const val DECK_SIZE = 155

/** 时机触发时携带的上下文（伤害量 / 来源 / 造成伤害或使用的牌） */
private data class TriggerCtx(
    val amount: Int = 0,
    val source: Player? = null,
    val card: Card? = null,
)

class Game(val seed: Int, private val agents: List<Agent>, private val forcedGenerals: List<General>? = null) {

    private val rng = Mulberry32(seed)
    private val _state = MutableStateFlow(GameState(seed = seed))
    val state: StateFlow<GameState> = _state

    private val players = mutableListOf<Player>()
    private var deck: MutableList<Card> = mutableListOf()
    private var discard: MutableList<Card> = mutableListOf()
    private val log = mutableListOf<String>()
    private val fullLog = mutableListOf<String>()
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
        val generalPool = forcedGenerals ?: shuffled(General.entries.toList(), rng)
        deck = shuffled(buildDeck(), rng)
        players.clear()
        roles.forEachIndexed { i, role ->
            val g = generalPool[i]
            // 主公体力上限 +1
            val hp = g.hp + if (role == Role.LORD) 1 else 0
            players += Player(i, i, if (i == 0) "你" else g.label, role, hp, agents[i], g)
        }
        for (p in players) draw(p, 4)
        sync()
    }

    suspend fun start(): String? {
        log("牌局开始（随机种子 $seed）")
        val me = players[0]
        log("你是【主公】，武将是【${me.general.label}】· ${me.general.skill}：${me.general.desc}")
        log("消灭反贼与内奸即可获胜")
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
        // 终局亮身份：结算时所有人（含存活者）的身份与武将全部公开
        for (pl in players) pl.revealed = true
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
        if (src.general == General.MACHAO) d -= 1 // 马术
        return max(1, d)
    }

    private fun attackRange(p: Player): Int {
        val w = p.equips[Slot.WEAPON]
        return if (w != null) META[w.name]?.range ?: 1 else 1
    }

    private fun inRange(src: Player, tgt: Player): Boolean = distance(src, tgt) <= attackRange(src)

    private fun shaLimit(p: Player): Int =
        if (p.equips[Slot.WEAPON]?.name == "诸葛连弩" || p.general == General.ZHANGFEI) Int.MAX_VALUE else 1

    // ---------- 时机总线 ----------
    /** 引擎在流程节点触发时机；武将按自己的 Timing 订阅，不需要改动回合主干 */
    private suspend fun fire(timing: Timing, subject: Player, ctx: TriggerCtx = TriggerCtx()) {
        if (!subject.alive || subject.general.timing != timing) return
        when (subject.general) {
            General.ZHOUYU -> {
                draw(subject, 1)
                log("${subject.name}【英姿】多摸一张牌")
                sync()
            }
            General.DIAOCHAN -> {
                draw(subject, 1)
                log("${subject.name}【闭月】摸一张牌")
                sync()
            }
            General.CAOCAO -> jianxiong(subject, ctx)
            General.SIMAYI -> fankui(subject, ctx)
            General.XIAHOUDUN -> ganglie(subject, ctx)
            General.GUOJIA -> yiji(subject, ctx)
            General.HUANGYUEYING -> {
                draw(subject, 1)
                log("${subject.name}【集智】摸一张牌")
                sync()
            }
            else -> {}
        }
    }

    /** 奸雄：获得造成伤害的牌，已不在弃牌堆则摸一张 */
    private fun jianxiong(p: Player, ctx: TriggerCtx) {
        val c = ctx.card
        if (c != null && discard.removeAll { it.uid == c.uid }) {
            p.hand += c
            log("${p.name}【奸雄】获得【${c.name}】")
        } else {
            val got = draw(p, 1)
            if (got.isNotEmpty()) log("${p.name}【奸雄】摸一张牌")
        }
        sync()
    }

    /** 反馈：获得伤害来源的一张牌 */
    private suspend fun fankui(p: Player, ctx: TriggerCtx) {
        val s = ctx.source ?: return
        if (!s.alive || s === p || cardCount(s) == 0) return
        val picked = pickCardFrom(p, s, "获得") ?: return
        if (picked.slot == null) s.hand.removeAll { it.uid == picked.card.uid } else unequip(s, picked.slot)
        p.hand += picked.card
        log("${p.name}【反馈】获得 ${s.name} 的${if (picked.slot == null) "一张手牌（${picked.card.name}）" else "【${picked.card.name}】"}")
        sync()
    }

    /** 刚烈（夏侯惇）：受伤后判定，非红桃则伤害来源弃两张手牌，否则受 1 点伤害 */
    private suspend fun ganglie(p: Player, ctx: TriggerCtx) {
        val s = ctx.source ?: return
        if (!s.alive || s === p) return
        val j = drawJudge(p, "刚烈") ?: return
        log("${p.name}【刚烈】判定：${cardLabel(j)}")
        afterJudge(p, j)
        sync()
        if (j.suit == Suit.HEART) {
            log("红桃，【刚烈】无效")
            return
        }
        emit("judge", "${p.name} 【刚烈】", p.id)
        if (s.hand.size >= 2) {
            val ans = ask(
                s,
                RespondRequest(
                    "刚烈", "【刚烈】：弃置两张手牌，否则受到 ${p.name} 造成的 1 点伤害",
                    actions = listOf(RespondOption(RespondKind.SKILL, -1), RespondOption(RespondKind.PASS)),
                    trickUser = p.id, trickTarget = s.id, trickCard = "刚烈",
                )
            )
            if (ans is Action.RespondCard) {
                val d = ask(s, DiscardRequest(2, s.hand.map { it.uid }, prompt = "【刚烈】：请弃 2 张手牌"))
                val ids = ((d as? Action.Discard)?.cardIds ?: emptyList()).take(2).distinct()
                var discarded = 0
                for (id in ids) {
                    val c = s.hand.firstOrNull { it.uid == id } ?: continue
                    removeFromHand(s, c)
                    toDiscard(c)
                    discarded++
                }
                if (discarded == 2) {
                    log("${s.name} 弃置两张手牌，避免【刚烈】伤害")
                    sync()
                    return
                }
            }
        }
        log("${s.name} 受到 ${p.name}【刚烈】的 1 点伤害")
        damage(p, s, 1, reason = "【刚烈】")
    }

    /** 遗计（郭嘉）：每受 1 点伤害摸两张牌，可把这两张牌交给任意一名角色或自己保留 */
    private suspend fun yiji(p: Player, ctx: TriggerCtx) {
        val n = ctx.amount
        if (n <= 0) return
        repeat(n) {
            if (!p.alive || winner != null) return
            val got = draw(p, 2)
            if (got.isEmpty()) return@repeat
            log("${p.name}【遗计】摸两张牌")
            sync()
            val opts = listOf(PickOption("self", "自己保留这两张牌")) +
                players.filter { it.alive && it !== p }.map { PickOption("pid:${it.id}", "将这两张牌交给 ${it.name}") }
            val ans = ask(p, PickRequest("【遗计】：将刚摸的两张牌（${got.joinToString("、") { it.name }}）交给谁？", p.id, opts))
            val oid = (ans as? Action.Pick)?.optionId ?: "self"
            if (oid.startsWith("pid:")) {
                val tgt = players.firstOrNull { "pid:${it.id}" == oid && it.alive && it !== p }
                if (tgt != null) {
                    for (c in got) { removeFromHand(p, c); tgt.hand += c }
                    log("${p.name}【遗计】将两张牌交给 ${tgt.name}")
                    recordEvent(p, tgt, "help")
                    sync()
                }
            }
        }
    }

    /** 突袭（张辽）：依次选至多两名其他角色，各拿走其一张手牌（随机） */
    private suspend fun tuxi(p: Player) {
        var count = 0
        while (count < 2) {
            val cands = othersFrom(p).filter { it.alive && it.hand.isNotEmpty() }
            if (cands.isEmpty()) break
            val opts = cands.map { PickOption("pid:${it.id}", "拿 ${it.name} 的一张手牌（其手牌 ${it.hand.size} 张）") }.toMutableList()
            if (count >= 1) opts += PickOption("skip", "不再选择")
            val ans = ask(p, PickRequest("【突袭】：选择第 ${count + 1} 名角色，获得其一张手牌", p.id, opts))
            val oid = (ans as? Action.Pick)?.optionId ?: "skip"
            if (oid == "skip") break
            val q = cands.firstOrNull { "pid:${it.id}" == oid } ?: break
            if (q.hand.isEmpty()) continue
            val c = q.hand[rng.nextInt(q.hand.size)]
            removeFromHand(q, c)
            p.hand += c
            log("${p.name}【突袭】获得 ${q.name} 的一张手牌（${c.name}）")
            emit("card", "${p.name} 【突袭】", p.id)
            count++
            sync()
        }
    }

    /** 洛神（甄姬）：准备阶段反复判定，黑色则获得并可继续，红色则结束 */
    private suspend fun luoshen(p: Player) {
        var n = 0
        while (p.alive && winner == null && n < 20) {
            val j = drawJudge(p, "洛神") ?: return
            log("${p.name}【洛神】判定：${cardLabel(j)}")
            if (!j.suit.red) {
                p.hand += j
                log("黑色，${p.name}【洛神】获得【${j.name}】")
                emit("judge", "${p.name} 【洛神】", p.id)
                sync()
                n++
                val ans = ask(
                    p,
                    RespondRequest(
                        "洛神", "【洛神】判定为黑色，已获得【${j.name}】，是否继续判定？",
                        actions = listOf(RespondOption(RespondKind.SKILL, -1), RespondOption(RespondKind.PASS)),
                        trickUser = p.id, trickCard = "洛神",
                    )
                )
                if (ans !is Action.RespondCard) break
            } else {
                toDiscard(j)
                log("红色，${p.name}【洛神】结束")
                sync()
                break
            }
        }
    }

    /** 观星（诸葛亮）：看牌堆顶 X 张（存活人数，至多 5），逐张决定放顶或放底 */
    private suspend fun guanxing(p: Player) {
        val x = min(aliveList().size, 5)
        val avail = min(x, deck.size)
        if (avail <= 0) return
        val cards = deck.takeLast(avail).reversed() // 从牌堆顶开始
        log("${p.name}【观星】观看牌堆顶 $avail 张：${cards.joinToString("、") { cardLabel(it) }}")
        sync()
        val top = mutableListOf<Card>()
        val bottom = mutableListOf<Card>()
        for (c in cards) {
            val opts = listOf(
                PickOption("top", "放到牌堆顶：【${cardLabel(c)}】", cardName = c.name),
                PickOption("bottom", "放到牌堆底：【${cardLabel(c)}】", cardName = c.name),
            )
            val ans = ask(p, PickRequest("【观星】：第 ${top.size + bottom.size + 1} 张【${cardLabel(c)}】，放到牌堆顶还是牌堆底？", p.id, opts))
            if ((ans as? Action.Pick)?.optionId == "bottom") bottom += c else top += c
        }
        deck = (bottom.reversed() + deck.dropLast(avail) + top.reversed()).toMutableList()
        log("${p.name}【观星】完成：${top.size} 张放回牌堆顶，${bottom.size} 张放到牌堆底")
        sync()
    }

    /** 判定牌结算去处：郭嘉【天妒】获得判定牌，否则进弃牌堆 */
    private fun afterJudge(owner: Player, judge: Card) {
        if (owner.alive && owner.general == General.GUOJIA) {
            owner.hand += judge
            log("${owner.name}【天妒】获得判定牌【${judge.name}】")
        } else {
            toDiscard(judge)
        }
    }

    /** 空城：诸葛亮没有手牌时不能成为【杀】或【决斗】的目标 */
    private fun kongcheng(t: Player): Boolean = t.general == General.ZHUGE_LIANG && t.hand.isEmpty()

    /** 需要【杀】时可用的出杀技能：激将（刘备主公，蜀势力代出）/ 丈八蛇矛（两张手牌当杀） */
    private fun shaSkillOption(p: Player): String? = when {
        p.role == Role.LORD && p.general == General.LIUBEI &&
            othersFrom(p).any { it.alive && it.general.faction == "蜀" } -> "激将"
        weaponOf(p) == "丈八蛇矛" && p.hand.size >= 2 -> "丈八蛇矛"
        else -> null
    }

    /** 仁德（刘备）：依次把手牌交给一名其他角色，首次累计给出两张回复 1 点体力 */
    private suspend fun rende(p: Player) {
        val others = players.filter { it.alive && it !== p }
        if (others.isEmpty()) return
        val tAns = ask(p, PickRequest("【仁德】：选择要交给手牌的角色", p.id, others.map { PickOption("pid:${it.id}", it.name) }))
        val oid = (tAns as? Action.Pick)?.optionId ?: return
        val tgt = others.firstOrNull { "pid:${it.id}" == oid } ?: return
        var given = 0
        while (p.hand.isNotEmpty() && p.alive && winner == null) {
            val opts = p.hand.map { PickOption("card:${it.uid}", "【${it.name}${it.suit.symbol}${rankText(it.rank)}】") } +
                PickOption("done", "完成（已选 $given 张）")
            val ans = ask(p, PickRequest("【仁德】：选择要交给 ${tgt.name} 的手牌（已选 $given 张）", p.id, opts))
            val id = (ans as? Action.Pick)?.optionId ?: "done"
            if (id == "done") break
            val uid = id.removePrefix("card:").toIntOrNull() ?: break
            val c = p.hand.firstOrNull { it.uid == uid } ?: continue
            removeFromHand(p, c)
            tgt.hand += c
            given++
            log("${p.name}【仁德】将【${c.name}】交给 ${tgt.name}")
            sync()
        }
        if (given == 0) return
        recordEvent(p, tgt, "help")
        p.rendeGiven += given
        if (!p.rendeUsed && p.rendeGiven >= 2) {
            p.rendeUsed = true
            if (p.hp < p.maxHp) {
                log("${p.name}【仁德】首次累计给出两张牌，回复 1 点体力")
                heal(p, 1)
            }
        }
        sync()
    }

    /** 丈八蛇矛：选两张手牌当【杀】对攻击范围内一名角色使用 */
    private suspend fun zhangba(p: Player) {
        val d = ask(p, DiscardRequest(2, p.hand.map { it.uid }, prompt = "【丈八蛇矛】：请选择 2 张手牌当【杀】"))
        val ids = ((d as? Action.Discard)?.cardIds ?: emptyList()).take(2).distinct()
        if (ids.size < 2) return
        val c1 = p.hand.firstOrNull { it.uid == ids[0] } ?: return
        val c2 = p.hand.firstOrNull { it.uid == ids[1] } ?: return
        val targets = players.filter { it.alive && it !== p && inRange(p, it) && !kongcheng(it) }
        if (targets.isEmpty()) return
        val ans = ask(p, PickRequest("【丈八蛇矛】：选择【杀】的目标", p.id, targets.map { PickOption("pid:${it.id}", it.name) }))
        val tgt = targets.firstOrNull { "pid:${it.id}" == (ans as? Action.Pick)?.optionId } ?: return
        removeFromHand(p, c1)
        removeFromHand(p, c2)
        toDiscard(c1)
        toDiscard(c2)
        p.shaCount++
        val wine = p.drunk
        if (wine) p.drunk = false
        log("${p.name} 发动【丈八蛇矛】，将【${c1.name}】和【${c2.name}】当【杀】对 ${tgt.name} 使用")
        if (wine) log("${p.name} 的【酒】生效，此【杀】伤害 +1")
        emit("attack", "${p.name} → ${tgt.name}【杀】", tgt.id)
        sync()
        resolveShaOn(p, tgt, c1, "杀", wine)
    }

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
        fullLog += text
        while (log.size > 400) log.removeAt(0)
    }

    /** 完整对局记录（不截断），供测试与复盘使用 */
    fun history(): List<String> = fullLog.toList()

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
        p.skipDraw = false
        p.kurouUsed = false
        p.luoyi = false
        p.drunk = false
        p.jiuUsed = false
        p.rendeUsed = false
        p.rendeGiven = 0
        log("── ${p.name} 的回合 ──")
        sync()

        // 准备阶段：观星（诸葛亮）/ 洛神（甄姬）
        if (p.general == General.ZHUGE_LIANG) guanxing(p)
        if (!p.alive || winner != null) return
        if (p.general == General.ZHENJI) luoshen(p)
        if (!p.alive || winner != null) return

        judgePhase(p)
        if (!p.alive || winner != null) return

        if (p.skipDraw) {
            log("${p.name} 跳过摸牌阶段")
        } else {
            var replaced = false
            // 张辽【突袭】：放弃摸牌，改为获得至多两名其他角色各一张手牌
            if (p.general == General.ZHANGLIAO && othersFrom(p).any { it.hand.isNotEmpty() }) {
                val ans = ask(
                    p,
                    RespondRequest(
                        "突袭", "【突袭】：是否放弃摸牌，改为获得至多两名其他角色各一张手牌？",
                        actions = listOf(RespondOption(RespondKind.SKILL, -1), RespondOption(RespondKind.PASS)),
                        trickUser = p.id, trickCard = "突袭",
                    )
                )
                if (ans is Action.RespondCard) {
                    tuxi(p)
                    replaced = true
                }
            }
            if (!replaced) {
                if (p.general == General.XUCHU) {
                    p.luoyi = true
                    draw(p, 1)
                    log("${p.name}【裸衣】少摸一张牌，本回合【杀】和【决斗】伤害 +1")
                } else {
                    draw(p, 2)
                    log("${p.name} 摸两张牌")
                }
            }
            sync()
            fire(Timing.DRAW_PHASE, p, TriggerCtx(amount = 2))
        }
        sync()
        if (winner != null) return

        if (!p.skipPlay) playPhase(p)
        if (!p.alive || winner != null) return

        discardPhase(p)
        if (!p.alive) return
        fire(Timing.TURN_END, p)
        advanceSeat()
    }

    /** 判定：摸一张判定牌，并从判定者开始按座位顺序询问有【鬼才】的角色是否改判，返回最终判定牌（尚未弃置） */
    private suspend fun drawJudge(owner: Player, reason: String): Card? {
        var judge = drawOne() ?: return null
        val order = listOf(owner) + othersFrom(owner)
        for (q in order) {
            if (!q.alive || q.general != General.SIMAYI || q.hand.isEmpty()) continue
            val actions = q.hand.map { RespondOption(RespondKind.CARD, it.uid) } + RespondOption(RespondKind.PASS)
            val ans = ask(
                q,
                RespondRequest(
                    "改判", "${owner.name} 判定（$reason）：${cardLabel(judge)}，是否用一张手牌替换？",
                    actions = actions, trickTarget = owner.id, trickCard = reason,
                    judgeSuit = judge.suit.name, judgeRank = judge.rank,
                )
            )
            if (ans is Action.RespondCard) {
                val c = q.hand.firstOrNull { it.uid == ans.cardId } ?: continue
                removeFromHand(q, c)
                toDiscard(judge)
                judge = c
                log("${q.name}【鬼才】打出【${c.name}】改判，判定牌变为 ${cardLabel(c)}")
                emit("judge", "${q.name}【鬼才】改判", q.id)
                sync()
            }
        }
        return judge
    }

    private suspend fun judgePhase(p: Player) {
        val zone = p.judgeZone.toList()
        for (card in zone) {
            if (!p.alive || winner != null) return
            p.judgeZone.removeAll { it.uid == card.uid }
            val judge = drawJudge(p, card.name) ?: return
            log("${p.name} 判定（${card.name}）：${cardLabel(judge)}")
            afterJudge(p, judge)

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
                "兵粮寸断" -> {
                    toDiscard(card)
                    if (judge.suit == Suit.CLUB) {
                        log("梅花，【兵粮寸断】失效")
                    } else {
                        p.skipDraw = true
                        log("非梅花，跳过摸牌阶段")
                    }
                }
                "闪电" -> {
                    if (judge.suit == Suit.SPADE && judge.rank in 2..9) {
                        toDiscard(card)
                        log("黑桃 2~9，【闪电】命中！")
                        emit("judge", "${p.name} 【闪电】命中！", p.id)
                        damage(null, p, 3, "thunder", card = card)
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
    /** 转化类技能：这张牌能否当【杀】使用 */
    private fun canConvertToSha(p: Player, c: Card): Boolean =
        (p.general == General.GUANYU && c.suit.red && !isShaName(c.name)) ||
            (p.general == General.ZHAOYUN && c.name == "闪")

    /** 武器名 */
    private fun weaponOf(p: Player): String? = p.equips[Slot.WEAPON]?.name

    private fun legalPlayActions(p: Player): List<PlayOption> {
        val acts = mutableListOf<PlayOption>()
        val others = players.filter { it.alive && it !== p }
        for (c in p.hand) {
            val meta = META[c.name] ?: continue

            when {
                c.name == "闪" || c.name == "桃" || c.name == "无懈可击" -> {}
                c.name == "酒" -> if (!p.jiuUsed) acts += PlayOption(c.uid, emptyList())
                isShaName(c.name) -> {
                    if (p.shaCount < shaLimit(p)) {
                        val inR = others.filter { inRange(p, it) && !kongcheng(it) }
                        for (t in inR) acts += PlayOption(c.uid, listOf(t.id))
                        // 方天画戟：此【杀】是最后一张手牌时，可额外选择至多两个目标
                        if (weaponOf(p) == "方天画戟" && p.hand.size == 1 && inR.size >= 2) {
                            for (a in inR.indices) for (b in a + 1 until inR.size) {
                                acts += PlayOption(c.uid, listOf(inR[a].id, inR[b].id))
                                for (e in b + 1 until inR.size) {
                                    acts += PlayOption(c.uid, listOf(inR[a].id, inR[b].id, inR[e].id))
                                }
                            }
                        }
                        // 朱雀羽扇：普通【杀】当【火杀】使用
                        if (c.name == "杀" && weaponOf(p) == "朱雀羽扇") {
                            for (t in inR) acts += PlayOption(c.uid, listOf(t.id), "火杀")
                        }
                    }
                }
                meta.kind == CardKind.EQUIP -> acts += PlayOption(c.uid, emptyList())
                c.name == "无中生有" || c.name == "桃园结义" || c.name == "万箭齐发" || c.name == "南蛮入侵" || c.name == "五谷丰登" ->
                    acts += PlayOption(c.uid, emptyList())
                c.name == "借刀杀人" -> {
                    for (t in others) {
                        if (t.equips[Slot.WEAPON] == null) continue
                        for (v in players) {
                            if (v.alive && v !== p && v !== t && inRange(t, v) && !kongcheng(v)) acts += PlayOption(c.uid, listOf(t.id, v.id))
                        }
                    }
                }
                c.name == "火攻" -> {
                    for (t in others) if (t.hand.isNotEmpty()) acts += PlayOption(c.uid, listOf(t.id))
                }
                c.name == "铁索连环" -> {
                    val alives = players.filter { it.alive }
                    for (t in alives) acts += PlayOption(c.uid, listOf(t.id))
                    for (a in alives.indices) for (b in a + 1 until alives.size) {
                        acts += PlayOption(c.uid, listOf(alives[a].id, alives[b].id))
                    }
                    acts += PlayOption(c.uid, emptyList(), recast = true)
                }
                c.name == "兵粮寸断" -> {
                    for (t in others) if (distance(p, t) <= 1 && t.judgeZone.none { it.name == "兵粮寸断" }) acts += PlayOption(c.uid, listOf(t.id))
                }
                c.name == "过河拆桥" -> {
                    for (t in others) if (cardCount(t) > 0) acts += PlayOption(c.uid, listOf(t.id))
                }
                c.name == "顺手牵羊" -> {
                    for (t in others) if (cardCount(t) > 0 && distance(p, t) <= 1) acts += PlayOption(c.uid, listOf(t.id))
                }
                c.name == "决斗" -> {
                    for (t in others) if (!kongcheng(t)) acts += PlayOption(c.uid, listOf(t.id))
                }
                c.name == "闪电" -> {
                    if (p.judgeZone.none { it.name == "闪电" }) acts += PlayOption(c.uid, listOf(p.id))
                }
                c.name == "乐不思蜀" -> {
                    for (t in others) if (t.judgeZone.none { it.name == "乐不思蜀" }) acts += PlayOption(c.uid, listOf(t.id))
                }
            }

            // 转化类技能：武圣（红牌当杀）/ 龙胆（闪当杀）
            if (canConvertToSha(p, c) && p.shaCount < shaLimit(p)) {
                for (t in others) {
                    if (inRange(p, t) && !kongcheng(t)) acts += PlayOption(c.uid, listOf(t.id), "杀")
                }
            }
        }
        return acts
    }

    private fun legalSkills(p: Player): List<SkillOption> {
        val out = mutableListOf<SkillOption>()
        if (p.general == General.HUANGGAI && !p.kurouUsed) {
            out += SkillOption("苦肉", "苦肉", "失去 1 点体力，摸两张牌")
        }
        if (p.general == General.LIUBEI && p.hand.isNotEmpty() && players.any { it.alive && it !== p }) {
            out += SkillOption("仁德", "仁德", "把任意张手牌交给一名其他角色，本阶段累计给出两张可回复 1 点体力")
        }
        if (weaponOf(p) == "丈八蛇矛" && p.hand.size >= 2 && p.shaCount < shaLimit(p) &&
            players.any { it.alive && it !== p && inRange(p, it) && !kongcheng(it) }
        ) {
            out += SkillOption("丈八蛇矛", "丈八蛇矛", "将两张手牌当【杀】使用")
        }
        return out
    }

    private fun cardCount(p: Player): Int = p.hand.size + p.equips.values.count { it != null }

    private suspend fun playPhase(p: Player) {
        while (p.alive && winner == null) {
            val actions = legalPlayActions(p)
            val ans = ask(p, PlayRequest(actions, skills = legalSkills(p)))
            when (ans) {
                is Action.PlayCard -> {
                    val card = p.hand.firstOrNull { it.uid == ans.cardId } ?: continue
                    val targets = ans.targets.mapNotNull { id -> players.getOrNull(id) }
                    val asName = when (ans.asName) {
                        "杀" -> if (canConvertToSha(p, card) && p.shaCount < shaLimit(p)) "杀" else ""
                        "火杀" -> if (card.name == "杀" && weaponOf(p) == "朱雀羽扇" && p.shaCount < shaLimit(p)) "火杀" else ""
                        else -> ""
                    }
                    if (ans.asName.isNotEmpty() && asName.isEmpty()) continue // 非法转化，忽略
                    if (card.name == "借刀杀人" && targets.size != 2) continue
                    playCard(p, card, targets, asName)
                    if (p.hand.isEmpty()) break
                }
                is Action.Recast -> {
                    val card = p.hand.firstOrNull { it.uid == ans.cardId } ?: continue
                    if (card.name != "铁索连环") continue
                    removeFromHand(p, card)
                    toDiscard(card)
                    log("${p.name} 重铸【铁索连环】")
                    draw(p, 1)
                    sync()
                }
                is Action.UseSkill -> {
                    useSkill(p, ans.skillId)
                    if (p.hand.isEmpty()) break
                }
                else -> break
            }
        }
    }

    /** 主动技能：苦肉 / 仁德 / 丈八蛇矛 */
    private suspend fun useSkill(p: Player, skillId: String) {
        if (skillId == "仁德" && p.general == General.LIUBEI && p.hand.isNotEmpty()) {
            rende(p)
            return
        }
        if (skillId == "丈八蛇矛" && weaponOf(p) == "丈八蛇矛" && p.hand.size >= 2 && p.shaCount < shaLimit(p)) {
            zhangba(p)
            return
        }
        if (skillId != "苦肉" || p.general != General.HUANGGAI || p.kurouUsed) return
        p.kurouUsed = true
        p.hp -= 1
        log("${p.name} 发动【苦肉】，失去 1 点体力（${p.hp}/${p.maxHp}）")
        emit("damage", "-1", p.id)
        sync()
        if (p.hp <= 0) dying(p, null)
        if (p.alive) {
            draw(p, 2)
            log("${p.name} 摸两张牌")
            sync()
        }
    }

    private fun shaNature(name: String): String = when (name) {
        "火杀" -> "fire"; "雷杀" -> "thunder"; else -> "normal"
    }

    /** 可当【杀】打出或使用的牌（真杀 + 龙胆 + 武圣），用于青龙偃月刀、借刀杀人等 */
    private fun shaRespondOptions(p: Player): List<RespondOption> {
        val out = mutableListOf<RespondOption>()
        p.hand.filter { isShaName(it.name) }.forEach { out += RespondOption(RespondKind.CARD, it.uid) }
        for (c in p.hand) {
            val asName = when {
                p.general == General.ZHAOYUN && c.name == "闪" -> "杀"
                p.general == General.GUANYU && c.suit.red && !isShaName(c.name) -> "杀"
                else -> ""
            }
            if (asName.isNotEmpty()) out += RespondOption(RespondKind.CARD, c.uid, asName)
        }
        return out
    }

    /** 对一名或多名目标使用一张【杀】（方天画戟可多目标；借刀杀人时 countLimit = false） */
    private suspend fun useSha(p: Player, targets: List<Player>, card: Card, asName: String = "", countLimit: Boolean = true) {
        val aliveTargets = targets.filter { it.alive && !kongcheng(it) }
        if (aliveTargets.isEmpty()) return
        removeFromHand(p, card)
        toDiscard(card)
        if (countLimit) p.shaCount++
        val effName = if (isShaName(asName)) asName else if (isShaName(card.name)) card.name else "杀"
        val wine = p.drunk
        if (wine) p.drunk = false
        val converted = asName.isNotEmpty() && asName != card.name
        val names = aliveTargets.joinToString("、") { it.name }
        log(
            when {
                effName == "火杀" && card.name == "杀" ->
                    "${p.name} 发动【朱雀羽扇】，将【杀】当【火杀】对 $names 使用"
                converted ->
                    "${p.name} 发动【${p.general.skill}】，将【${card.name}】当【$effName】对 $names 使用"
                aliveTargets.size > 1 ->
                    "${p.name} 发动【方天画戟】，对 $names 使用【$effName】"
                else -> "${p.name} 对 $names 使用【$effName】"
            }
        )
        if (wine) log("${p.name} 的【酒】生效，此【杀】伤害 +1")
        emit("attack", "${p.name} → $names【$effName】", aliveTargets[0].id)
        sync()
        for (t in aliveTargets) {
            if (!t.alive || winner != null) continue
            resolveShaOn(p, t, card, effName, wine)
        }
    }

    /** 一名目标结算一次【杀】：防具 → 雌雄双股剑 → 闪避（八卦/无双）→ 武器追加效果 → 伤害 */
    private suspend fun resolveShaOn(p: Player, tgt: Player, card: Card, effName: String, wine: Boolean) {
        if (!tgt.alive) return
        recordEvent(p, tgt, "harm")
        val ignoreArmor = weaponOf(p) == "青釭剑"
        val armorName = if (ignoreArmor) null else tgt.equips[Slot.ARMOR]?.name

        // 仁王盾：黑色【杀】无效
        if (armorName == "仁王盾" && !card.suit.red) {
            log("${tgt.name} 的【仁王盾】生效：黑色【杀】无效")
            emit("judge", "${tgt.name} 【仁王盾】生效", tgt.id)
            sync()
            return
        }
        // 藤甲：普通【杀】无效
        if (armorName == "藤甲" && effName == "杀") {
            log("${tgt.name} 的【藤甲】生效：普通【杀】无效")
            emit("judge", "${tgt.name} 【藤甲】生效", tgt.id)
            sync()
            return
        }
        // 雌雄双股剑：异性目标弃一张手牌，否则攻击者摸一张
        if (weaponOf(p) == "雌雄双股剑" && p.general.gender != tgt.general.gender && tgt.hand.isNotEmpty()) {
            log("${p.name} 的【雌雄双股剑】生效：${tgt.name} 需弃置一张手牌，否则 ${p.name} 摸一张牌")
            sync()
            val opts = tgt.hand.map { RespondOption(RespondKind.CARD, it.uid) } + RespondOption(RespondKind.PASS)
            val ans = ask(
                tgt,
                RespondRequest(
                    "雌雄双股剑", "【雌雄双股剑】：弃置一张手牌，否则 ${p.name} 摸一张牌",
                    actions = opts, trickUser = p.id, trickTarget = tgt.id, trickCard = "雌雄双股剑",
                )
            )
            val c = if (ans is Action.RespondCard) tgt.hand.firstOrNull { it.uid == ans.cardId } else null
            if (c != null) {
                removeFromHand(tgt, c)
                toDiscard(c)
                log("${tgt.name} 弃置【${c.name}】")
            } else {
                draw(p, 1)
                log("${tgt.name} 未弃牌，${p.name} 摸一张牌")
            }
            sync()
        }

        var dodged = requireCard(tgt, "闪", "【杀】来自 ${p.name}", ignoreArmor)
        if (p.general == General.LUBU && tgt.alive) {
            log("${p.name} 的【无双】生效：${tgt.name} 需连续打出两张【闪】")
            if (dodged) {
                dodged = requireCard(tgt, "闪", "【无双】还需再打出一张【闪】", ignoreArmor)
                if (!dodged) log("${tgt.name} 未能打出第二张【闪】")
            }
        }
        if (dodged) {
            log("${tgt.name} 闪避成功")
            // 青龙偃月刀：被闪抵消后，可立即再使用一张【杀】
            if (tgt.alive && p.alive && weaponOf(p) == "青龙偃月刀") {
                val opts = shaRespondOptions(p)
                if (opts.isNotEmpty()) {
                    val ans = ask(
                        p,
                        RespondRequest(
                            "杀", "【青龙偃月刀】：是否再对 ${tgt.name} 使用一张【杀】",
                            actions = opts + RespondOption(RespondKind.PASS),
                            trickUser = p.id, trickTarget = tgt.id, trickCard = "青龙偃月刀",
                        )
                    )
                    val c = if (ans is Action.RespondCard) p.hand.firstOrNull { it.uid == ans.cardId } else null
                    val o = if (ans is Action.RespondCard) opts.firstOrNull { it.cardId == ans.cardId } else null
                    if (c != null && o != null) {
                        log("${p.name} 发动【青龙偃月刀】")
                        useSha(p, listOf(tgt), c, o.asName, countLimit = false)
                        return
                    }
                }
            }
            // 贯石斧：弃两张手牌，令【杀】依然造成伤害
            if (tgt.alive && p.alive && weaponOf(p) == "贯石斧" && p.hand.size >= 2) {
                val ans = ask(
                    p,
                    RespondRequest(
                        "贯石斧", "【贯石斧】：弃置两张手牌，令【杀】依然造成伤害",
                        actions = listOf(RespondOption(RespondKind.SKILL, -1), RespondOption(RespondKind.PASS)),
                        trickUser = p.id, trickTarget = tgt.id, trickCard = "贯石斧",
                    )
                )
                if (ans is Action.RespondCard) {
                    val d = ask(p, DiscardRequest(2, p.hand.map { it.uid }, prompt = "【贯石斧】：请弃 2 张手牌"))
                    val ids = ((d as? Action.Discard)?.cardIds ?: emptyList()).take(2).distinct()
                    var discarded = 0
                    for (id in ids) {
                        val c = p.hand.firstOrNull { it.uid == id } ?: continue
                        removeFromHand(p, c)
                        toDiscard(c)
                        discarded++
                    }
                    if (discarded == 2) {
                        log("${p.name} 发动【贯石斧】，弃置两张手牌，此【杀】依然造成伤害")
                        emit("card", "${p.name} 【贯石斧】", tgt.id)
                        sync()
                        hitSha(p, tgt, card, effName, wine, ignoreArmor)
                        return
                    }
                    if (discarded > 0) { log("${p.name} 弃置 $discarded 张手牌"); sync() }
                }
            }
            sync()
            return
        }
        hitSha(p, tgt, card, effName, wine, ignoreArmor)
    }

    /** 【杀】命中后的结算：寒冰剑 / 麒麟弓 / 酒·裸衣·古锭刀加伤 */
    private suspend fun hitSha(p: Player, tgt: Player, card: Card, effName: String, wine: Boolean, ignoreArmor: Boolean) {
        if (!tgt.alive) return
        val weapon = weaponOf(p)
        // 寒冰剑：防止此伤害，改为弃置目标两张牌
        if (weapon == "寒冰剑" && cardCount(tgt) >= 1) {
            val ans = ask(
                p,
                RespondRequest(
                    "寒冰剑", "【寒冰剑】：防止此伤害，改为弃置 ${tgt.name} 的两张牌？",
                    actions = listOf(RespondOption(RespondKind.SKILL, -1), RespondOption(RespondKind.PASS)),
                    trickUser = p.id, trickTarget = tgt.id, trickCard = "寒冰剑",
                )
            )
            if (ans is Action.RespondCard) {
                log("${p.name} 发动【寒冰剑】，防止伤害并弃置 ${tgt.name} 两张牌")
                emit("card", "${p.name} 【寒冰剑】", tgt.id)
                sync()
                repeat(2) {
                    if (!tgt.alive || cardCount(tgt) == 0) return@repeat
                    val picked = pickCardFrom(p, tgt, "弃") ?: return@repeat
                    if (picked.slot == null) tgt.hand.removeAll { it.uid == picked.card.uid }
                    else unequip(tgt, picked.slot)
                    toDiscard(picked.card)
                    log("弃置${tgt.name}的${if (picked.slot == null) "一张手牌（${picked.card.name}）" else "【${picked.card.name}】"}")
                }
                sync()
                return
            }
        }
        // 麒麟弓：造成伤害时可弃置目标坐骑
        if (weapon == "麒麟弓") {
            val hs = listOf(Slot.PLUS_HORSE, Slot.MINUS_HORSE).filter { tgt.equips[it] != null }
            if (hs.isNotEmpty()) {
                val ans = ask(
                    p,
                    RespondRequest(
                        "麒麟弓", "【麒麟弓】：弃置 ${tgt.name} 的坐骑？",
                        actions = listOf(RespondOption(RespondKind.SKILL, -1), RespondOption(RespondKind.PASS)),
                        trickUser = p.id, trickTarget = tgt.id, trickCard = "麒麟弓",
                    )
                )
                if (ans is Action.RespondCard) {
                    val c = unequip(tgt, hs.first())
                    toDiscard(c)
                    log("${p.name} 发动【麒麟弓】，弃置 ${tgt.name} 的【${c?.name}】")
                    emit("card", "${p.name} 【麒麟弓】", tgt.id)
                    sync()
                }
            }
        }
        var amount = 1
        val reasons = mutableListOf<String>()
        if (wine) { amount += 1; reasons += "【酒】伤害 +1" }
        if (p.general == General.XUCHU && p.luoyi) { amount += 1; reasons += "【裸衣】伤害 +1" }
        if (weapon == "古锭刀" && tgt.hand.isEmpty()) { amount += 1; reasons += "【古锭刀】伤害 +1" }
        damage(p, tgt, amount, shaNature(effName), reasons.joinToString("，"), card, ignoreArmor = ignoreArmor)
    }

    private suspend fun playCard(p: Player, card: Card, targets: List<Player>, asName: String = "") {
        val target = targets.firstOrNull()
        val name = when {
            isShaName(asName) -> asName
            else -> card.name
        }
        val meta = META[name] ?: return

        if (name == "酒") {
            removeFromHand(p, card)
            toDiscard(card)
            p.drunk = true
            p.jiuUsed = true
            log("${p.name} 使用【酒】，本回合下一张【杀】伤害 +1")
            emit("card", "${p.name} 使用【酒】", p.id)
            sync()
            return
        }

        if (meta.kind == CardKind.EQUIP) {
            removeFromHand(p, card)
            val slot = meta.slot!!
            val old = p.equips[slot]
            p.equips[slot] = card
            if (old != null) {
                toDiscard(old)
                onLoseEquip(p, old)
            }
            log("${p.name} 装备【${card.name}】${if (old != null) "（替换【${old.name}】）" else ""}")
            emit("card", "${p.name} 装备【${card.name}】", p.id)
            sync()
            return
        }

        if (isShaName(name)) {
            useSha(p, targets.filter { it.alive }, card, asName, countLimit = true)
            return
        }

        if (name == "决斗") {
            val tgt = target ?: return
            if (kongcheng(tgt)) return
            removeFromHand(p, card)
            toDiscard(card)
            log("${p.name} 对 ${tgt.name} 使用【决斗】")
            recordEvent(p, tgt, "harm")
            emit("attack", "${p.name} → ${tgt.name}【决斗】", tgt.id)
            sync()
            fire(Timing.ON_TRICK_USED, p, TriggerCtx(card = card))
            if (askNegate(p, card, tgt)) {
                log("【决斗】被【无懈可击】抵消")
                sync()
                return
            }
            if (p.general == General.LUBU) log("${p.name} 的【无双】生效：对手每次需打出两张【杀】")
            var atk = tgt
            var def = p
            while (true) {
                val needTwice = p.general == General.LUBU && atk !== p
                var ok = requireCard(atk, "杀", "【决斗】中需打出【杀】" + if (needTwice) "（无双：需连续两张）" else "")
                if (ok && needTwice) ok = requireCard(atk, "杀", "【决斗】【无双】还需再打出一张【杀】")
                if (!ok) {
                    val bonus = def.general == General.XUCHU && def.luoyi
                    damage(def, atk, if (bonus) 2 else 1, reason = "${atk.name} 未能打出【杀】" + if (bonus) "（【裸衣】伤害 +1）" else "", card = card)
                    break
                }
                val tmp = atk; atk = def; def = tmp
            }
            return
        }

        // 其余锦囊与延时锦囊：先进入弃牌堆，再询问无懈可击，未被抵消才结算
        removeFromHand(p, card)
        toDiscard(card)
        val negTarget = if (targets.size == 2) targets[1] else target
        val tgtName = negTarget?.name
        emit("card", if (tgtName != null) "${p.name} → $tgtName【${card.name}】" else "${p.name} 使用【${card.name}】", negTarget?.id ?: -1)
        sync()
        if (meta.kind == CardKind.TRICK) fire(Timing.ON_TRICK_USED, p, TriggerCtx(card = card))
        // 【五谷丰登】【铁索连环】在结算到每名目标时分别询问无懈可击，这里不做整体抵消
        val perTargetNegate = card.name == "五谷丰登" || card.name == "铁索连环"
        if (!perTargetNegate && askNegate(p, card, negTarget)) {
            log("【${card.name}】被【无懈可击】抵消")
            sync()
            return
        }
        resolveTrick(p, card, targets)
    }

    /**
     * 无懈可击询问链：从锦囊使用者开始按座位顺序询问，有人打出就翻转「是否被抵消」并重新问一轮，
     * 直到一轮内无人再打出为止。返回最终是否被抵消（奇数次抵消、偶数次恢复生效）。
     */
    private suspend fun askNegate(user: Player, trick: Card, target: Player?): Boolean {
        var negated = false
        while (true) {
            var played = false
            // 锦囊尚未被抵消时：只询问其他角色（不会问使用者要不要抵消自己的牌）；
            // 已被抵消后才询问所有人（含使用者）是否反制，让锦囊重新生效
            val order = if (!negated) othersFrom(user) else listOf(user) + othersFrom(user)
            for (q in order) {
                if (!q.alive) continue
                val cards = q.hand.filter { it.name == "无懈可击" }
                if (cards.isEmpty()) continue
                val reason = if (!negated) {
                    "${user.name} 使用【${trick.name}】" + (target?.let { " → ${it.name}" } ?: "") + "，是否用【无懈可击】抵消？"
                } else {
                    "【${trick.name}】已被【无懈可击】抵消，是否再用【无懈可击】反制，让它重新生效？"
                }
                val actions = cards.map { RespondOption(RespondKind.CARD, it.uid) } + RespondOption(RespondKind.PASS)
                val ans = ask(
                    q,
                    RespondRequest(
                        "无懈可击", reason, actions = actions,
                        trickUser = user.id, trickTarget = target?.id ?: -1, trickCard = trick.name,
                        negated = negated,
                    )
                )
                if (ans is Action.RespondCard) {
                    val c = q.hand.firstOrNull { it.uid == ans.cardId } ?: continue
                    removeFromHand(q, c)
                    toDiscard(c)
                    log("${q.name} 打出【无懈可击】")
                    emit("card", "${q.name} 【无懈可击】", q.id)
                    negated = !negated
                    played = true
                    sync()
                    break
                }
            }
            if (!played) return negated
        }
    }

    private suspend fun resolveTrick(p: Player, card: Card, targets: List<Player>) {
        val target = targets.firstOrNull()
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
                        emit("heal", "+1", q.id)
                    }
                }
                sync()
            }

            "万箭齐发" -> {
                log("${p.name} 使用【万箭齐发】")
                for (q in othersFrom(p)) {
                    if (!q.alive) continue
                    if (q.equips[Slot.ARMOR]?.name == "藤甲") {
                        log("${q.name} 的【藤甲】生效，不受【万箭齐发】影响")
                        sync()
                        continue
                    }
                    recordEvent(p, q, "harm")
                    val ok = requireCard(q, "闪", "【万箭齐发】")
                    if (!ok) damage(p, q, 1, card = card)
                    if (winner != null) break
                }
            }

            "南蛮入侵" -> {
                log("${p.name} 使用【南蛮入侵】")
                for (q in othersFrom(p)) {
                    if (!q.alive) continue
                    if (q.equips[Slot.ARMOR]?.name == "藤甲") {
                        log("${q.name} 的【藤甲】生效，不受【南蛮入侵】影响")
                        sync()
                        continue
                    }
                    recordEvent(p, q, "harm")
                    val ok = requireCard(q, "杀", "【南蛮入侵】")
                    if (!ok) damage(p, q, 1, card = card)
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
                else unequip(tgt, picked.slot)
                if (steal) {
                    p.hand += picked.card
                    log("${p.name} 获得${if (picked.slot == null) "一张手牌" else "【${picked.card.name}】"}")
                } else {
                    toDiscard(picked.card)
                    log("弃置${tgt.name}的${if (picked.slot == null) "一张手牌" else "【${picked.card.name}】"}")
                }
                sync()
            }

            "借刀杀人" -> {
                val holder = targets.getOrNull(0) ?: return
                val victim = targets.getOrNull(1) ?: return
                if (!holder.alive || !victim.alive) return
                val weapon = holder.equips[Slot.WEAPON] ?: return
                log("${p.name} 对 ${holder.name} 使用【借刀杀人】，令其对 ${victim.name} 使用【杀】")
                sync()
                val actions = shaRespondOptions(holder).toMutableList()
                if (actions.isNotEmpty()) {
                    actions += RespondOption(RespondKind.PASS)
                    val ans = ask(
                        holder,
                        RespondRequest(
                            "杀", "【借刀杀人】：对 ${victim.name} 使用【杀】，否则把【${weapon.name}】交给 ${p.name}",
                            actions = actions, trickUser = p.id, trickTarget = victim.id, trickCard = "借刀杀人",
                        )
                    )
                    if (ans is Action.RespondCard) {
                        val opt = actions.firstOrNull { it.kind == RespondKind.CARD && it.cardId == ans.cardId }
                        val c = holder.hand.firstOrNull { it.uid == ans.cardId }
                        if (opt != null && c != null && holder.equips[Slot.WEAPON]?.uid == weapon.uid) {
                            useSha(holder, listOf(victim), c, opt.asName, countLimit = false)
                            return
                        }
                    }
                }
                val w = holder.equips[Slot.WEAPON]
                if (w != null) {
                    holder.equips[Slot.WEAPON] = null
                    p.hand += w
                    log("${holder.name} 未使用【杀】，将【${w.name}】交给 ${p.name}")
                    emit("card", "${holder.name} 交出【${w.name}】", p.id)
                    sync()
                }
            }

            "五谷丰登" -> {
                val pool = mutableListOf<Card>()
                repeat(aliveList().size) { drawOne()?.let { pool += it } }
                if (pool.isEmpty()) return
                log("${p.name} 使用【五谷丰登】，亮出：${pool.joinToString("、") { cardLabel(it) }}")
                sync()
                for (q in listOf(p) + othersFrom(p)) {
                    if (!q.alive || pool.isEmpty()) continue
                    if (askNegate(p, card, q)) {
                        log("【五谷丰登】对 ${q.name} 被【无懈可击】抵消")
                        sync()
                        continue
                    }
                    val opts = pool.map { PickOption("uid:${it.uid}", cardLabel(it), cardName = it.name) }
                    val ans = ask(q, PickRequest("【五谷丰登】：${q.name} 选择一张牌", q.id, opts))
                    val chosen = ((ans as? Action.Pick)?.optionId?.let { oid -> pool.firstOrNull { "uid:${it.uid}" == oid } }) ?: pool[0]
                    pool.remove(chosen)
                    q.hand += chosen
                    log("${q.name} 获得【${chosen.name}】")
                    sync()
                }
                pool.forEach { toDiscard(it) }
            }

            "铁索连环" -> {
                if (targets.isEmpty()) return
                for (tgt in targets.distinctBy { it.id }) {
                    if (!tgt.alive) continue
                    if (askNegate(p, card, tgt)) {
                        log("【铁索连环】对 ${tgt.name} 被【无懈可击】抵消")
                        sync()
                        continue
                    }
                    tgt.chained = !tgt.chained
                    log("${p.name} 对 ${tgt.name} 使用【铁索连环】，${if (tgt.chained) "横置（连环）" else "重置（解除连环）"}")
                    emit("card", "${p.name} → ${tgt.name}【铁索连环】", tgt.id)
                    sync()
                }
            }

            "火攻" -> {
                val tgt = target ?: return
                if (!tgt.alive || tgt.hand.isEmpty()) return
                val shown = tgt.hand[rng.nextInt(tgt.hand.size)]
                log("${p.name} 对 ${tgt.name} 使用【火攻】，${tgt.name} 展示一张手牌：${cardLabel(shown)}")
                sync()
                val opts = p.hand.filter { it.suit == shown.suit }.map { RespondOption(RespondKind.CARD, it.uid) }
                if (opts.isEmpty()) {
                    log("${p.name} 没有${shown.suit.symbol}花色的手牌，【火攻】无效")
                    sync()
                    return
                }
                val ans = ask(
                    p,
                    RespondRequest(
                        "弃牌", "【火攻】：弃一张${shown.suit.symbol}花色的牌，对 ${tgt.name} 造成 1 点火伤害",
                        actions = opts + RespondOption(RespondKind.PASS), trickUser = p.id, trickTarget = tgt.id, trickCard = "火攻",
                    )
                )
                val c2 = if (ans is Action.RespondCard) p.hand.firstOrNull { it.uid == ans.cardId && it.suit == shown.suit } else null
                if (c2 == null) {
                    log("${p.name} 放弃弃牌，【火攻】未造成伤害")
                    sync()
                    return
                }
                removeFromHand(p, c2)
                toDiscard(c2)
                log("${p.name} 弃置【${c2.name}】（${c2.suit.symbol}），【火攻】生效！")
                damage(p, tgt, 1, nature = "fire", card = card)
                sync()
            }

            "兵粮寸断" -> {
                val tgt = target ?: return
                discard.removeAll { it.uid == card.uid }
                tgt.judgeZone += card
                log("${p.name} 对 ${tgt.name} 使用【兵粮寸断】")
                sync()
            }

            "乐不思蜀" -> {
                val tgt = target ?: return
                discard.removeAll { it.uid == card.uid }
                tgt.judgeZone += card
                log("${p.name} 对 ${tgt.name} 使用【乐不思蜀】")
                sync()
            }

            "闪电" -> {
                discard.removeAll { it.uid == card.uid }
                p.judgeZone += card
                log("${p.name} 使用【闪电】")
                sync()
            }
        }
    }

    /** 失去装备区里的牌：若为【白银狮子】，回复 1 点体力 */
    private suspend fun onLoseEquip(p: Player, c: Card?) {
        if (c?.name == "白银狮子" && p.alive) {
            log("${p.name} 失去【白银狮子】，回复 1 点体力")
            heal(p, 1)
        }
    }

    private suspend fun unequip(p: Player, slot: Slot): Card? {
        val c = p.equips[slot] ?: return null
        p.equips[slot] = null
        onLoseEquip(p, c)
        return c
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
            // 本名牌在前，转化牌在后（AI 优先用真牌）【杀】含普通杀 / 火杀 / 雷杀
            if (need == "杀") p.hand.filter { isShaName(it.name) }.forEach { actions += RespondOption(RespondKind.CARD, it.uid) }
            else p.hand.filter { it.name == need }.forEach { actions += RespondOption(RespondKind.CARD, it.uid) }
            for (c in p.hand) {
                val asName = when {
                    need == "闪" && p.general == General.ZHAOYUN && isShaName(c.name) -> "闪"
                    need == "闪" && p.general == General.ZHENJI && !c.suit.red && c.name != "闪" -> "闪"
                    need == "杀" && p.general == General.ZHAOYUN && c.name == "闪" -> "杀"
                    need == "杀" && p.general == General.GUANYU && c.suit.red && !isShaName(c.name) -> "杀"
                    else -> ""
                }
                if (asName.isNotEmpty()) actions += RespondOption(RespondKind.CARD, c.uid, asName)
            }
            if (need == "闪" && !ignoreArmor && p.equips[Slot.ARMOR]?.name == "八卦阵") {
                actions += RespondOption(RespondKind.BAGUA)
            }
            if (need == "杀") {
                shaSkillOption(p)?.let { actions += RespondOption(RespondKind.SKILL, -1, it) }
            }
            if (actions.isEmpty()) return false
            actions += RespondOption(RespondKind.PASS)

            val ans = ask(p, RespondRequest(need, reason, actions = actions))
            when (ans) {
                Action.Pass -> return false
                Action.Bagua -> {
                    val j = drawJudge(p, "八卦阵") ?: return false
                    log("${p.name} 发动【八卦阵】判定：${cardLabel(j)}")
                    afterJudge(p, j)
                    if (j.suit.red) {
                        log("判定为红色，视为打出【闪】")
                        emit("judge", "${p.name} 【八卦阵】生效", p.id)
                        return true
                    }
                    log("判定为黑色，八卦阵失效")
                }
                is Action.RespondCard -> {
                    if (ans.cardId == -1) {
                        val sk = actions.firstOrNull { it.kind == RespondKind.SKILL }?.asName ?: ""
                        if (sk == "丈八蛇矛") {
                            val d = ask(p, DiscardRequest(2, p.hand.map { it.uid }, prompt = "【丈八蛇矛】：请选择 2 张手牌当【杀】打出"))
                            val ids = ((d as? Action.Discard)?.cardIds ?: emptyList()).take(2).distinct()
                            val cs = ids.mapNotNull { id -> p.hand.firstOrNull { it.uid == id } }
                            if (cs.size == 2) {
                                cs.forEach { removeFromHand(p, it); toDiscard(it) }
                                log("${p.name} 发动【丈八蛇矛】，将【${cs[0].name}】和【${cs[1].name}】当【杀】打出")
                                emit("card", "${p.name} 【丈八蛇矛】", p.id)
                                sync()
                                return true
                            }
                            continue
                        }
                        if (sk == "激将") {
                            log("${p.name} 发动【激将】")
                            emit("card", "${p.name} 【激将】", p.id)
                            sync()
                            var got = false
                            for (q in othersFrom(p)) {
                                if (!q.alive || q.general.faction != "蜀") continue
                                val qopts = shaRespondOptions(q)
                                if (qopts.isEmpty()) continue
                                val qans = ask(
                                    q,
                                    RespondRequest(
                                        "杀", "【激将】：${p.name} 需要一张【杀】，是否替 TA 打出？",
                                        actions = qopts + RespondOption(RespondKind.PASS),
                                        trickUser = p.id, trickTarget = p.id, trickCard = "激将",
                                    )
                                )
                                if (qans is Action.RespondCard) {
                                    val qo = qopts.firstOrNull { it.cardId == qans.cardId }
                                    val qc = q.hand.firstOrNull { it.uid == qans.cardId }
                                    if (qo != null && qc != null) {
                                        removeFromHand(q, qc)
                                        toDiscard(qc)
                                        if (qo.asName.isNotEmpty()) log("${q.name} 发动【${q.general.skill}】，将【${qc.name}】当【${qo.asName}】打出，响应【激将】")
                                        else log("${q.name} 响应【激将】，打出【${qc.name}】")
                                        emit("card", "${q.name} 响应【激将】", q.id)
                                        sync()
                                        got = true
                                        break
                                    }
                                }
                            }
                            return got
                        }
                        continue
                    }
                    val card = p.hand.firstOrNull { it.uid == ans.cardId } ?: continue
                    val opt = actions.firstOrNull { it.kind == RespondKind.CARD && it.cardId == card.uid } ?: continue
                    removeFromHand(p, card)
                    toDiscard(card)
                    log(
                        if (opt.asName.isNotEmpty()) "${p.name} 发动【${p.general.skill}】，将【${card.name}】当【${opt.asName}】打出"
                        else "${p.name} 打出【${card.name}】"
                    )
                    sync()
                    return true
                }
                else -> return false
            }
        }
    }

    // ---------- 伤害 / 回复 / 死亡 ----------
    private suspend fun damage(
        src: Player?, tgt: Player, amount: Int, nature: String = "normal", reason: String = "", card: Card? = null,
        propagate: Boolean = true, ignoreArmor: Boolean = false,
    ) {
        if (!tgt.alive) return
        val wasChained = tgt.chained
        var amt = amount
        if (!ignoreArmor) {
            val armor = tgt.equips[Slot.ARMOR]?.name
            if (armor == "藤甲" && nature == "fire") {
                amt += 1
                log("${tgt.name} 的【藤甲】生效：火焰伤害 +1")
            }
            if (armor == "白银狮子" && amt > 1) {
                log("${tgt.name} 的【白银狮子】生效：只受 1 点伤害")
                amt = 1
            }
        }
        tgt.hp -= amt
        val natureText = when (nature) {
            "thunder" -> "雷电"; "fire" -> "火焰"; else -> ""
        }
        log("${tgt.name} 受到 $amt 点${natureText}伤害（${tgt.hp}/${tgt.maxHp}）${if (reason.isNotEmpty()) "，$reason" else ""}")
        recordEvent(src, tgt, "harm")
        emit("damage", "-$amt", tgt.id)
        sync()
        var died = false
        if (tgt.hp <= 0) {
            dying(tgt, src)
            if (!tgt.alive) died = true
        }
        if (!died) fire(Timing.AFTER_DAMAGED, tgt, TriggerCtx(amt, src, card))

        // 铁索连环：处于连环状态的角色受到火焰 / 雷电伤害时，传导给其他连环角色，随后全部解除连环
        if (propagate && (nature == "fire" || nature == "thunder") && wasChained) {
            val chained = players.filter { it.alive && it.chained && it !== tgt }
            for (q in chained) q.chained = false
            tgt.chained = false
            if (chained.isNotEmpty()) {
                log("【铁索连环】传导${natureText}伤害！")
                sync()
                for (q in chained) {
                    if (!q.alive) continue
                    damage(src, q, amt, nature, reason = "【铁索连环】传导", card = card, propagate = false)
                    if (winner != null) break
                }
            }
        }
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
                val opts = mutableListOf<RespondOption>()
                q.hand.filter { it.name == "桃" }.forEach { opts += RespondOption(RespondKind.CARD, it.uid) }
                // 酒：濒死时只能当【桃】自救
                if (q === p) q.hand.filter { it.name == "酒" }.forEach { opts += RespondOption(RespondKind.CARD, it.uid, "酒") }
                // 华佗【急救】：回合外可将一张红色手牌当【桃】使用
                if (q.general == General.HUATUO && q.id != players[currentSeat].id) {
                    q.hand.filter { it.suit.red && it.name != "桃" }.forEach { opts += RespondOption(RespondKind.CARD, it.uid, "桃") }
                }
                if (opts.isEmpty()) break
                val ans = ask(q, RespondRequest("桃", "${p.name} 濒死，是否使用【桃】", dyingId = p.id, actions = opts + RespondOption(RespondKind.PASS)))
                if (ans !is Action.RespondCard) break
                val opt = opts.firstOrNull { it.cardId == ans.cardId } ?: break
                val card = q.hand.firstOrNull { it.uid == ans.cardId } ?: break
                removeFromHand(q, card)
                toDiscard(card)
                if (opt.asName == "桃") log("${q.name} 发动【急救】，将【${card.name}】当【桃】救 ${p.name}")
                else if (opt.asName == "酒") log("${q.name} 使用【酒】自救")
                else log("${q.name} 使用【桃】救 ${p.name}")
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
        p.chained = false
        p.luoyi = false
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