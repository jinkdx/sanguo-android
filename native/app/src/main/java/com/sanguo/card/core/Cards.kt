package com.sanguo.card.core

// 牌堆定义：v0.6.0 起 104 张（93 张基础牌 + 借刀杀人/五谷丰登/铁索连环/火攻 扩展锦囊）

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
    "闪" to CardMeta(CardKind.BASIC),
    "桃" to CardMeta(CardKind.BASIC),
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
    "乐不思蜀" to CardMeta(CardKind.DELAYED),
    "闪电" to CardMeta(CardKind.DELAYED),
    "诸葛连弩" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 1),
    "青釭剑" to CardMeta(CardKind.EQUIP, Slot.WEAPON, range = 2),
    "八卦阵" to CardMeta(CardKind.EQUIP, Slot.ARMOR),
    "的卢" to CardMeta(CardKind.EQUIP, Slot.PLUS_HORSE),
    "赤兔" to CardMeta(CardKind.EQUIP, Slot.MINUS_HORSE),
)

data class Card(val uid: Int, val name: String, val suit: Suit, val rank: Int)

fun rankText(rank: Int): String = when (rank) {
    1 -> "A"; 11 -> "J"; 12 -> "Q"; 13 -> "K"; else -> rank.toString()
}

fun suitRank(c: Card): String = "${c.suit.symbol}${rankText(c.rank)}"
fun cardLabel(c: Card?): String = if (c == null) "—" else "${c.name}${c.suit.symbol}${rankText(c.rank)}"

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
    "杀" to 30, "闪" to 15, "桃" to 8,
    "决斗" to 3, "过河拆桥" to 6, "顺手牵羊" to 5, "无中生有" to 4,
    "南蛮入侵" to 3, "万箭齐发" to 1, "桃园结义" to 1, "无懈可击" to 3,
    "借刀杀人" to 2, "五谷丰登" to 2, "铁索连环" to 4, "火攻" to 3,
    "乐不思蜀" to 3, "闪电" to 2,
    "诸葛连弩" to 2, "青釭剑" to 1, "八卦阵" to 2,
    "的卢" to 2, "赤兔" to 2,
)

private val SUIT_BIAS: Map<String, List<Suit>> = mapOf(
    "杀" to listOf(Suit.SPADE, Suit.CLUB, Suit.HEART, Suit.DIAMOND),
    "闪" to listOf(Suit.DIAMOND, Suit.HEART, Suit.SPADE, Suit.DIAMOND),
    "桃" to listOf(Suit.HEART, Suit.DIAMOND, Suit.HEART, Suit.DIAMOND),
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
    "乐不思蜀" to listOf(Suit.SPADE, Suit.CLUB, Suit.HEART),
    "闪电" to listOf(Suit.SPADE, Suit.HEART),
    "诸葛连弩" to listOf(Suit.CLUB, Suit.SPADE),
    "青釭剑" to listOf(Suit.SPADE),
    "八卦阵" to listOf(Suit.SPADE, Suit.CLUB),
    "的卢" to listOf(Suit.CLUB, Suit.SPADE),
    "赤兔" to listOf(Suit.HEART, Suit.SPADE),
)

fun buildDeck(): List<Card> {
    val deck = ArrayList<Card>(104)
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