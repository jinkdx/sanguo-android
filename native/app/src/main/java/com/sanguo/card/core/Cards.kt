package com.sanguo.card.core

// 牌堆定义：v0.9.0 起 155 张标准+军争常用牌池（含丈八蛇矛）

enum class Suit(val symbol: String, val red: Boolean) {
    SPADE("♠", false), HEART("♥", true), CLUB("♣", false), DIAMOND("♦", true)
}

enum class CardKind { BASIC, TRICK, DELAYED, EQUIP }

enum class Slot(val label: String) {
    WEAPON("武器"), ARMOR("防具"), PLUS_HORSE("+1马"), MINUS_HORSE("-1马")
}

data class CardMeta(val kind: CardKind, val slot: Slot? = null, val range: Int = 1)

val META: Map<String, CardMeta> = mapOf(
    "杀" to CardMeta(CardKind.BASIC),
    "火杀" to CardMeta(CardKind.BASIC),
    "雷杀" to CardMeta(CardKind.BASIC),
    "闪" to CardMeta(CardKind.BASIC),
    "桃" to CardMeta(CardKind.BASIC),
    "酒" to CardMeta(CardKind.BASIC),
    "决斗" to CardMeta(CardKind.TRICK),
    "过河拆桥" to CardMeta(CardKind.TRICK),
    "顺手牵羊" to CardMeta(CardKind.TRICK),
    "无中生有" to CardMeta(CardKind.TRICK),
    "南蛮入侵" to CardMeta(CardKind.TRICK),
    "万箭齐发" to CardMeta(CardKind.TRICK),
    "桃园结义" to CardMeta(CardKind.TRICK),
    "无懈可击" to CardMeta(CardKind.TRICK),
    "借刀杀人" to CardMeta(CardKind.TRICK),
    "五谷丰登" to CardMeta(CardKind.TRICK),
    "铁索连环" to CardMeta(CardKind.TRICK),
    "火攻" to CardMeta(CardKind.TRICK),
    "兵粮寸断" to CardMeta(CardKind.DELAYED),
    "乐不思蜀" to CardMeta(CardKind.DELAYED),
    "闪电" to CardMeta(CardKind.DELAYED),
    "诸葛连弩" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 1),
    "青釭剑" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 2),
    "雌雄双股剑" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 2),
    "寒冰剑" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 2),
    "古锭刀" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 2),
    "贯石斧" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 3),
    "青龙偃月刀" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 3),
    "方天画戟" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 4),
    "麒麟弓" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 5),
    "丈八蛇矛" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 3),
    "朱雀羽扇" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 4),
    "八卦阵" to CardMeta(CardKind.EQUIP, Slot.ARMOR),
    "仁王盾" to CardMeta(CardKind.EQUIP, Slot.ARMOR),
    "藤甲" to CardMeta(CardKind.EQUIP, Slot.ARMOR),
    "白银狮子" to CardMeta(CardKind.EQUIP, Slot.ARMOR),
    "的卢" to CardMeta(CardKind.EQUIP, Slot.PLUS_HORSE),
    "赤兔" to CardMeta(CardKind.EQUIP, Slot.MINUS_HORSE),
)

data class Card(val uid: Int, val name: String, val suit: Suit, val rank: Int)

fun rankText(rank: Int): String = when (rank) {
    1 -> "A"; 11 -> "J"; 12 -> "Q"; 13 -> "K"; else -> rank.toString()
}

fun suitRank(c: Card): String = "${c.suit.symbol}${rankText(c.rank)}"
fun cardLabel(c: Card?): String = if (c == null) "—" else "${c.name}${c.suit.symbol}${rankText(c.rank)}"

/** 【杀】的三种形态：普通杀 / 火杀 / 雷杀，在出杀次数、南蛮响应、转化等规则上同等对待 */
fun isShaName(name: String): Boolean = name == "杀" || name == "火杀" || name == "雷杀"

/** 与 JS 原型相同的 mulberry32，保证同一 seed 在两版里发同一副牌 */
class Mulberry32(seed: Int) {
    private var a = seed
    fun next(): Double {
        a += 0x6D2B79F5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + ((t xor (t ushr 7)) * (t or 61)))
        return ((t xor (t ushr 14)).toUInt().toDouble()) / 4294967296.0
    }
    fun nextInt(bound: Int): Int = (next() * bound).toInt().coerceIn(0, bound - 1)
}

private val PLAN: List<Pair<String, Int>> = listOf(
    "杀" to 30, "火杀" to 5, "雷杀" to 9, "闪" to 22, "桃" to 12, "酒" to 5,
    "决斗" to 3, "过河拆桥" to 6, "顺手牵羊" to 5, "无中生有" to 4,
    "南蛮入侵" to 3, "万箭齐发" to 1, "桃园结义" to 1, "无懈可击" to 7,
    "借刀杀人" to 2, "五谷丰登" to 2, "铁索连环" to 6, "火攻" to 3, "兵粮寸断" to 2,
    "乐不思蜀" to 3, "闪电" to 2,
    "诸葛连弩" to 2, "青釭剑" to 1, "雌雄双股剑" to 1, "寒冰剑" to 1, "古锭刀" to 1,
    "贯石斧" to 1, "青龙偃月刀" to 1, "方天画戟" to 1, "麒麟弓" to 1, "朱雀羽扇" to 1, "丈八蛇矛" to 1,
    "八卦阵" to 2, "仁王盾" to 1, "藤甲" to 2, "白银狮子" to 1,
    "的卢" to 2, "赤兔" to 2,
)

private val SUIT_BIAS: Map<String, List<Suit>> = mapOf(
    "杀" to listOf(Suit.SPADE, Suit.CLUB, Suit.HEART, Suit.DIAMOND),
    "火杀" to listOf(Suit.HEART, Suit.DIAMOND, Suit.HEART, Suit.DIAMOND, Suit.HEART),
    "雷杀" to listOf(Suit.SPADE, Suit.CLUB, Suit.SPADE, Suit.CLUB, Suit.SPADE, Suit.CLUB, Suit.SPADE, Suit.CLUB, Suit.SPADE),
    "闪" to listOf(Suit.DIAMOND, Suit.HEART, Suit.SPADE, Suit.DIAMOND),
    "桃" to listOf(Suit.HEART, Suit.DIAMOND, Suit.HEART, Suit.DIAMOND),
    "酒" to listOf(Suit.SPADE, Suit.CLUB, Suit.DIAMOND, Suit.SPADE, Suit.CLUB),
    "决斗" to listOf(Suit.SPADE, Suit.CLUB, Suit.DIAMOND),
    "过河拆桥" to listOf(Suit.SPADE, Suit.CLUB, Suit.HEART, Suit.DIAMOND),
    "顺手牵羊" to listOf(Suit.SPADE, Suit.DIAMOND),
    "无中生有" to listOf(Suit.HEART),
    "南蛮入侵" to listOf(Suit.SPADE, Suit.CLUB),
    "万箭齐发" to listOf(Suit.HEART),
    "桃园结义" to listOf(Suit.HEART),
    "无懈可击" to listOf(Suit.SPADE, Suit.CLUB, Suit.HEART),
    "借刀杀人" to listOf(Suit.CLUB, Suit.SPADE),
    "五谷丰登" to listOf(Suit.HEART, Suit.DIAMOND),
    "铁索连环" to listOf(Suit.SPADE, Suit.CLUB, Suit.HEART, Suit.DIAMOND),
    "火攻" to listOf(Suit.HEART, Suit.DIAMOND, Suit.HEART),
    "兵粮寸断" to listOf(Suit.SPADE, Suit.CLUB),
    "乐不思蜀" to listOf(Suit.SPADE, Suit.CLUB, Suit.HEART),
    "闪电" to listOf(Suit.SPADE, Suit.HEART),
    "诸葛连弩" to listOf(Suit.CLUB, Suit.SPADE),
    "青釭剑" to listOf(Suit.SPADE),
    "雌雄双股剑" to listOf(Suit.SPADE),
    "寒冰剑" to listOf(Suit.SPADE),
    "古锭刀" to listOf(Suit.SPADE),
    "贯石斧" to listOf(Suit.DIAMOND),
    "青龙偃月刀" to listOf(Suit.SPADE),
    "方天画戟" to listOf(Suit.DIAMOND),
    "麒麟弓" to listOf(Suit.HEART),
    "丈八蛇矛" to listOf(Suit.SPADE),
    "朱雀羽扇" to listOf(Suit.DIAMOND),
    "八卦阵" to listOf(Suit.SPADE, Suit.CLUB),
    "仁王盾" to listOf(Suit.CLUB),
    "藤甲" to listOf(Suit.SPADE, Suit.CLUB),
    "白银狮子" to listOf(Suit.CLUB),
    "的卢" to listOf(Suit.CLUB, Suit.SPADE),
    "赤兔" to listOf(Suit.HEART, Suit.SPADE),
)

fun buildDeck(): List<Card> {
    val total = PLAN.sumOf { it.second }
    val deck = ArrayList<Card>(total)
    var uid = 0
    for ((name, count) in PLAN) {
        val suits = SUIT_BIAS[name] ?: listOf(Suit.SPADE, Suit.HEART, Suit.CLUB, Suit.DIAMOND)
        for (i in 0 until count) {
            deck += Card(++uid, name, suits[i % suits.size], ((i * 5 + 1) % 13) + 1)
        }
    }
    return deck
}

fun <T> shuffled(list: List<T>, rng: Mulberry32): MutableList<T> {
    val a = list.toMutableList()
    for (i in a.size - 1 downTo 1) {
        val j = rng.nextInt(i + 1)
        val t = a[i]; a[i] = a[j]; a[j] = t
    }
    return a
}

/** 牌面效果速查（对局中选中手牌时直接展示，不必再翻玩法说明） */
val CARD_DESC: Map<String, String> = mapOf(
    "杀" to "出牌阶段对攻击范围内一名角色使用，其需打出【闪】，否则受到 1 点伤害。每回合默认限一次（【咆哮】/【诸葛连弩】不限）。",
    "火杀" to "【杀】的一种：造成 1 点火焰伤害（可沿【铁索连环】传导；对【藤甲】角色伤害 +1）。",
    "雷杀" to "【杀】的一种：造成 1 点雷电伤害（可沿【铁索连环】传导）。",
    "闪" to "当你成为【杀】的目标，或【万箭齐发】要求打出【闪】时使用，抵消这次攻击。出牌阶段不能直接使用。",
    "桃" to "仅在你自己或他人濒死时使用，回复 1 点体力。出牌阶段不能直接使用。",
    "酒" to "出牌阶段使用（每回合限一次）：本回合下一张【杀】伤害 +1。濒死时可当【桃】自救（仅限自己）。",
    "决斗" to "对一名角色使用：双方轮流打出【杀】，先出不来的一方受到 1 点伤害。无距离限制。",
    "过河拆桥" to "弃置一名其他角色的一张牌（手牌随机，装备可指定）。无距离限制。",
    "顺手牵羊" to "获得距离 1 以内一名其他角色的一张牌（手牌随机，装备可指定），拿到自己手里。",
    "无中生有" to "摸两张牌。",
    "南蛮入侵" to "所有其他角色需打出【杀】，否则受到 1 点伤害。对装备【藤甲】的角色无效。",
    "万箭齐发" to "所有其他角色需打出【闪】，否则受到 1 点伤害。对装备【藤甲】的角色无效。",
    "桃园结义" to "所有存活角色（包括自己）各回复 1 点体力。",
    "无懈可击" to "任意锦囊牌生效前打出，抵消其效果；对方也可再用【无懈可击】反制，让锦囊重新生效。【五谷丰登】【铁索连环】按目标逐个询问。出牌阶段不能直接使用。",
    "借刀杀人" to "对装备武器的角色使用并指定其攻击范围内另一名角色：其需对后者使用【杀】，否则把武器交给你。无距离限制。",
    "五谷丰登" to "亮出等同于存活人数的牌，从你开始按座位顺序每人依次选一张获得；对每名角色结算前都可被【无懈可击】抵消。",
    "铁索连环" to "选 1~2 名角色：横置（连环）或重置其状态；也可重铸：弃置此牌并摸一张。连环角色受火焰/雷电伤害时会传导给其他连环角色（可逐个被无懈）。",
    "火攻" to "对一名有手牌的角色使用：其展示一张手牌，你弃一张同花色手牌即可对其造成 1 点火焰伤害（与铁索连环联动）。",
    "兵粮寸断" to "延时锦囊：对距离 1 以内一名角色使用，置于其判定区；其下回合判定不为梅花则跳过摸牌阶段。",
    "乐不思蜀" to "延时锦囊：置于目标判定区，其下回合判定不为红桃则跳过出牌阶段。",
    "闪电" to "延时锦囊：置于自己判定区，下回合判定为黑桃 2~9 则受到 3 点雷电伤害，否则移到下家。",
    "诸葛连弩" to "武器，攻击范围 1：出牌阶段使用【杀】不限次数。",
    "青釭剑" to "武器，攻击范围 2：使用【杀】时无视目标的防具。",
    "雌雄双股剑" to "武器，攻击范围 2：使用【杀】指定异性角色为目标时，其需弃一张手牌，否则你摸一张牌。",
    "寒冰剑" to "武器，攻击范围 2：使用【杀】造成伤害时，可防止此伤害，改为弃置目标两张牌。",
    "古锭刀" to "武器，攻击范围 2：使用【杀】对没有手牌的目标造成伤害时，伤害 +1。",
    "贯石斧" to "武器，攻击范围 3：使用的【杀】被【闪】抵消时，可弃置两张手牌，令此【杀】依然造成伤害。",
    "青龙偃月刀" to "武器，攻击范围 3：使用的【杀】被【闪】抵消时，可立即对同一目标再使用一张【杀】。",
    "方天画戟" to "武器，攻击范围 4：使用的【杀】若是你的最后一张手牌，可额外选择至多两个目标。",
    "麒麟弓" to "武器，攻击范围 5：使用【杀】对目标造成伤害时，可弃置其坐骑（+1 马或 -1 马）。",
    "丈八蛇矛" to "武器，攻击范围 3：你可以将两张手牌当【杀】使用或打出（点「发动【丈八蛇矛】」或按提示选两张牌）。",
    "朱雀羽扇" to "武器，攻击范围 4：你可以将普通【杀】当【火杀】使用。",
    "八卦阵" to "防具：需要打出【闪】时可先判定，红色即视为打出一张【闪】。",
    "仁王盾" to "防具：黑色的【杀】对你无效。",
    "藤甲" to "防具：普通【杀】、【南蛮入侵】、【万箭齐发】对你无效；你每次受到火焰伤害时，伤害 +1。",
    "白银狮子" to "防具：你每次受到伤害时最多只受 1 点；当你失去装备区里的【白银狮子】时，回复 1 点体力。",
    "的卢" to "+1 马：其他角色计算与你的距离 +1。",
    "赤兔" to "-1 马：你计算与其他角色的距离 -1。",
)

fun cardDesc(name: String): String = CARD_DESC[name] ?: ""