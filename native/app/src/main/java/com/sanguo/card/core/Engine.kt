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

    fun view() = PlayerView(
        id, seat, name, role, alive, hp, maxHp,
        hand.toList(), equips.toMap(), judgeZone.toList(), revealed, general, chained
    )
}

private const val DECK_SIZE = 104

/** 时机触发时携带的上下文（伤害量 / 来源 / 造成伤害或使用的牌） */
private data class TriggerCtx(
    val amount: Int = 0,
    val source: Player? = null,
    val card: Card? = null,
)

class Game(val seed: Int, private val agents: List<Agent>) {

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
        val generalPool = shuffled(General.entries.toList(), rng)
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
        if (picked.slot == null) s.hand.removeAll { it.uid == picked.card.uid } else s.equips[picked.slot] = null
        p.hand += picked.card
        log("${p.name}【反馈】获得 ${s.name} 的${if (picked.slot == null) "一张手牌（${picked.card.name}）" else "【${picked.card.name}】"}")
        sync()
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
        p.kurouUsed = false
        p.luoyi = false
        log("── ${p.name} 的回合 ──")
        sync()

        judgePhase(p)
        if (!p.alive || winner != null) return

        if (p.general == General.XUCHU) {
            p.luoyi = true
            draw(p, 1)
            log("${p.name}【裸衣】少摸一张牌，本回合【杀】和【决斗】伤害 +1")
        } else {
            draw(p, 2)
            log("${p.name} 摸两张牌")
        }
        sync()
        fire(Timing.DRAW_PHASE, p, TriggerCtx(amount = 2))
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
        (p.general == General.GUANYU && c.suit.red && c.name != "杀") ||
            (p.general == General.ZHAOYUN && c.name == "闪")

    private fun legalPlayActions(p: Player): List<PlayOption> {
        val acts = mutableListOf<PlayOption>()
        for (c in p.hand) {
            val meta = META[c.name] ?: continue

            // 普通用法（闪/桃/无懈可击 在出牌阶段不能直接使用）
            when {
                c.name == "闪" || c.name == "桃" || c.name == "无懈可击" -> {}
                c.name == "杀" -> {
                    if (p.shaCount < shaLimit(p)) {
                        for (t in players) {
                            if (t.alive && t !== p && inRange(p, t)) acts += PlayOption(c.uid, listOf(t.id))
                        }
                    }
                }
                meta.kind == CardKind.EQUIP -> acts += PlayOption(c.uid, emptyList())
                c.name == "无中生有" || c.name == "桃园结义" || c.name == "万箭齐发" || c.name == "南蛮入侵" || c.name == "五谷丰登" ->
                    acts += PlayOption(c.uid, emptyList())
                c.name == "借刀杀人" -> {
                    for (t in players) {
                        if (!t.alive || t === p || t.equips[Slot.WEAPON] == null) continue
                        for (v in players) {
                            if (v.alive && v !== p && v !== t && inRange(t, v)) acts += PlayOption(c.uid, listOf(t.id, v.id))
                        }
                    }
                }
                c.name == "火攻" -> {
                    for (t in players) if (t.alive && t !== p && t.hand.isNotEmpty()) acts += PlayOption(c.uid, listOf(t.id))
                }
                c.name == "铁索连环" -> {
                    for (t in players) if (t.alive) acts += PlayOption(c.uid, listOf(t.id))
                    acts += PlayOption(c.uid, emptyList(), recast = true)
                }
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

            // 转化类技能：武圣（红牌当杀）/ 龙胆（闪当杀）
            if (canConvertToSha(p, c) && p.shaCount < shaLimit(p)) {
                for (t in players) {
                    if (t.alive && t !== p && inRange(p, t)) acts += PlayOption(c.uid, listOf(t.id), "杀")
                }
            }
        }
        return acts
    }

    private fun legalSkills(p: Player): List<SkillOption> {
        if (p.general == General.HUANGGAI && !p.kurouUsed) {
            return listOf(SkillOption("苦肉", "苦肉", "失去 1 点体力，摸两张牌"))
        }
        return emptyList()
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
                    val asName = if (ans.asName == "杀" && canConvertToSha(p, card) && p.shaCount < shaLimit(p)) "杀" else ""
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

    /** 主动技能（目前只有苦肉） */
    private suspend fun useSkill(p: Player, skillId: String) {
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

    /** 对目标使用一张【杀】：含吕布【无双】需两张【闪】、许褚【裸衣】伤害 +1；借刀杀人时 countLimit = false */
    private suspend fun useSha(p: Player, tgt: Player, card: Card, asName: String = "", countLimit: Boolean = true) {
        if (!tgt.alive) return
        removeFromHand(p, card)
        toDiscard(card)
        if (countLimit) p.shaCount++
        log(
            if (asName == "杀") "${p.name} 发动【${p.general.skill}】，将【${card.name}】当【杀】对 ${tgt.name} 使用"
            else "${p.name} 对 ${tgt.name} 使用【杀】"
        )
        recordEvent(p, tgt, "harm")
        emit("attack", "${p.name} → ${tgt.name}【杀】", tgt.id)
        sync()
        val ignoreArmor = p.equips[Slot.WEAPON]?.name == "青釭剑"
        var dodged = requireCard(tgt, "闪", "【杀】来自 ${p.name}", ignoreArmor)
        if (p.general == General.LUBU && tgt.alive) {
            log("${p.name} 的【无双】生效：${tgt.name} 需连续打出两张【闪】")
            if (dodged) {
                dodged = requireCard(tgt, "闪", "【无双】还需再打出一张【闪】", ignoreArmor)
                if (!dodged) log("${tgt.name} 未能打出第二张【闪】")
            }
        }
        if (dodged) log("${tgt.name} 闪避成功")
        else {
            val bonus = p.general == General.XUCHU && p.luoyi
            damage(p, tgt, if (bonus) 2 else 1, reason = if (bonus) "【裸衣】伤害 +1" else "", card = card)
        }
    }

    private suspend fun playCard(p: Player, card: Card, targets: List<Player>, asName: String = "") {
        val target = targets.firstOrNull()
        val name = if (asName == "杀") "杀" else card.name
        val meta = META[name] ?: return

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

        if (name == "杀") {
            val tgt = target ?: return
            useSha(p, tgt, card, asName, countLimit = true)
            return
        }

        if (name == "决斗") {
            val tgt = target ?: return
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
        if (askNegate(p, card, negTarget)) {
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
            val order = listOf(user) + othersFrom(user)
            for (q in order) {
                if (!q.alive) continue
                val cards = q.hand.filter { it.name == "无懈可击" }
                if (cards.isEmpty()) continue
                val reason = if (!negated) {
                    "${user.name} 使用【${trick.name}】" + (target?.let { " → ${it.name}" } ?: "") + "，是否用【无懈可击】抵消？"
                } else {
                    "是否再用【无懈可击】反制，让【${trick.name}】重新生效？"
                }
                val actions = cards.map { RespondOption(RespondKind.CARD, it.uid) } + RespondOption(RespondKind.PASS)
                val ans = ask(
                    q,
                    RespondRequest(
                        "无懈可击", reason, actions = actions,
                        trickUser = user.id, trickTarget = target?.id ?: -1, trickCard = trick.name,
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

            "借刀杀人" -> {
                val holder = targets.getOrNull(0) ?: return
                val victim = targets.getOrNull(1) ?: return
                if (!holder.alive || !victim.alive) return
                val weapon = holder.equips[Slot.WEAPON] ?: return
                log("${p.name} 对 ${holder.name} 使用【借刀杀人】，令其对 ${victim.name} 使用【杀】")
                sync()
                val actions = mutableListOf<RespondOption>()
                holder.hand.filter { it.name == "杀" }.forEach { actions += RespondOption(RespondKind.CARD, it.uid) }
                for (c in holder.hand) {
                    val asName = when {
                        holder.general == General.ZHAOYUN && c.name == "闪" -> "杀"
                        holder.general == General.GUANYU && c.suit.red && c.name != "杀" -> "杀"
                        else -> ""
                    }
                    if (asName.isNotEmpty()) actions += RespondOption(RespondKind.CARD, c.uid, asName)
                }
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
                            useSha(holder, victim, c, opt.asName, countLimit = false)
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
                    val opts = pool.map { PickOption("uid:${it.uid}", cardLabel(it), cardName = it.name) }
                    val ans = ask(q, PickRequest("【五谷丰登】：${q.name} 选择一张牌", q.id, opts))
                    val chosen = ((ans as? Action.Pick)?.optionId?.let { oid -> pool.firstOrNull { "uid:${it.uid}" == oid } }) ?: pool[0]
                    pool.remove(chosen)
                    q.hand += chosen
                    log("${q.name} 获得【${chosen.name}】")
                    sync()
                }
            }

            "铁索连环" -> {
                val tgt = target ?: return
                if (!tgt.alive) return
                tgt.chained = !tgt.chained
                log("${p.name} 对 ${tgt.name} 使用【铁索连环】，${if (tgt.chained) "横置（连环）" else "重置（解除连环）"}")
                sync()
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
            // 本名牌在前，转化牌在后（AI 优先用真牌）
            p.hand.filter { it.name == need }.forEach { actions += RespondOption(RespondKind.CARD, it.uid) }
            for (c in p.hand) {
                val asName = when {
                    need == "闪" && p.general == General.ZHAOYUN && c.name == "杀" -> "闪"
                    need == "杀" && p.general == General.ZHAOYUN && c.name == "闪" -> "杀"
                    need == "杀" && p.general == General.GUANYU && c.suit.red && c.name != "杀" -> "杀"
                    else -> ""
                }
                if (asName.isNotEmpty()) actions += RespondOption(RespondKind.CARD, c.uid, asName)
            }
            if (need == "闪" && !ignoreArmor && p.equips[Slot.ARMOR]?.name == "八卦阵") {
                actions += RespondOption(RespondKind.BAGUA)
            }
            if (actions.isEmpty()) return false
            actions += RespondOption(RespondKind.PASS)

            val ans = ask(p, RespondRequest(need, reason, actions = actions))
            when (ans) {
                Action.Pass -> return false
                Action.Bagua -> {
                    val j = drawJudge(p, "八卦阵") ?: return false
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
        propagate: Boolean = true,
    ) {
        if (!tgt.alive) return
        val wasChained = tgt.chained
        tgt.hp -= amount
        val natureText = when (nature) {
            "thunder" -> "雷电"; "fire" -> "火焰"; else -> ""
        }
        log("${tgt.name} 受到 $amount 点${natureText}伤害（${tgt.hp}/${tgt.maxHp}）${if (reason.isNotEmpty()) "，$reason" else ""}")
        recordEvent(src, tgt, "harm")
        emit("damage", "-$amount", tgt.id)
        sync()
        var died = false
        if (tgt.hp <= 0) {
            dying(tgt, src)
            if (!tgt.alive) died = true
        }
        if (!died) fire(Timing.AFTER_DAMAGED, tgt, TriggerCtx(amount, src, card))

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
                    damage(src, q, amount, nature, reason = "【铁索连环】传导", card = card, propagate = false)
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