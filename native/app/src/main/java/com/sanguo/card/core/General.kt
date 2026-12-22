package com.sanguo.card.core

// 武将与时机构成「时机总线」：引擎在流程的关键节点调用 fire(timing, subject)，
// 武将在对应 Timing 上挂自己的技能处理；被动数值类技能（咆哮 / 马术 / 空城）用枚举直接判定。

enum class Timing { DRAW_PHASE, TURN_END, AFTER_DAMAGED, ON_TRICK_USED }

enum class General(
    val label: String,
    val hp: Int,
    val skill: String,
    val desc: String,
    val timing: Timing?,
    val skill2: String = "",
    val desc2: String = "",
    val gender: String = "男",
    val faction: String = "群",
) {
    CAOCAO("曹操", 4, "奸雄", "受到伤害后，获得造成伤害的牌；无牌可获时摸一张牌。", Timing.AFTER_DAMAGED, faction = "魏"),
    SIMAYI("司马懿", 3, "反馈", "受到伤害后，获得伤害来源的一张牌。", Timing.AFTER_DAMAGED,
        "鬼才", "在任意角色的判定牌生效前，你可以打出一张手牌代替之。", faction = "魏"),
    XIAHOUDUN("夏侯惇", 4, "刚烈", "受到伤害后，你可以判定：若结果不为红桃，伤害来源需弃置两张手牌，否则受到你造成的 1 点伤害。", Timing.AFTER_DAMAGED, faction = "魏"),
    ZHANGLIAO("张辽", 4, "突袭", "摸牌阶段，你可以放弃摸牌，改为获得至多两名其他角色各一张手牌。", null, faction = "魏"),
    XUCHU("许褚", 4, "裸衣", "摸牌阶段少摸一张牌，本回合你使用【杀】或【决斗】造成的伤害 +1。", null, faction = "魏"),
    GUOJIA("郭嘉", 3, "天妒", "你的判定牌生效后，你可以获得此牌。", Timing.AFTER_DAMAGED,
        "遗计", "每当你受到 1 点伤害后，你可以摸两张牌，然后将这两张牌交给任意一名角色（或自己保留）。", faction = "魏"),
    ZHENJI("甄姬", 3, "倾国", "你可以将一张黑色手牌当【闪】使用或打出。", null,
        "洛神", "准备阶段，你可以判定：若为黑色，获得此牌并可重复进行；若为红色，结束本阶段。", gender = "女", faction = "魏"),
    LIUBEI("刘备", 4, "仁德", "出牌阶段，你可以将任意张手牌交给一名其他角色；你于此阶段首次累计给出两张牌时，回复 1 点体力。", null,
        "激将", "主公技：当你需要打出【杀】时，你可以令其他蜀势力角色选择是否替你打出一张【杀】。", faction = "蜀"),
    GUANYU("关羽", 4, "武圣", "你可以将一张红色手牌当【杀】使用或打出。", null, faction = "蜀"),
    ZHANGFEI("张飞", 4, "咆哮", "出牌阶段使用【杀】不限次数。", null, faction = "蜀"),
    ZHUGE_LIANG("诸葛亮", 3, "观星", "准备阶段，你可以观看牌堆顶 X 张牌（X 为存活人数，至多 5 张），逐张决定将其置于牌堆顶或牌堆底。", null,
        "空城", "若你没有手牌，你不能成为【杀】或【决斗】的目标。", faction = "蜀"),
    ZHAOYUN("赵云", 4, "龙胆", "你可以将【杀】当【闪】、【闪】当【杀】使用或打出。", null, faction = "蜀"),
    MACHAO("马超", 4, "马术", "你计算与其他角色的距离 -1。", null, faction = "蜀"),
    HUANGYUEYING("黄月英", 3, "集智", "使用非延时锦囊牌时摸一张牌。", Timing.ON_TRICK_USED, gender = "女", faction = "蜀"),
    ZHOUYU("周瑜", 3, "英姿", "摸牌阶段多摸一张牌。", Timing.DRAW_PHASE, faction = "吴"),
    HUANGGAI("黄盖", 4, "苦肉", "出牌阶段限一次：失去 1 点体力，然后摸两张牌。", null, faction = "吴"),
    HUATUO("华佗", 3, "急救", "你的回合外，你可以将一张红色手牌当【桃】使用。", null, faction = "群"),
    LUBU("吕布", 4, "无双", "你使用【杀】时，目标需依次打出两张【闪】；你使用【决斗】时，对手每次需打出两张【杀】。", null, faction = "群"),
    DIAOCHAN("貂蝉", 3, "闭月", "回合结束时摸一张牌。", Timing.TURN_END, gender = "女", faction = "群"),
}

/** 对局难度：影响 AI 的推断方式与是否肯下重手 */
enum class Difficulty(val label: String, val desc: String) {
    EASY("简单", "凭直觉出牌，不会用锦囊反制，适合新手"),
    NORMAL("普通", "根据公开行为推断身份，会配合与反制"),
    HARD("困难", "推断更敏锐，出牌更狠，救援更积极"),
}
