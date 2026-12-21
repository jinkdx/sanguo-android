package com.sanguo.card.core

// 引擎与外部（UI / AI）之间的协议：请求 + 动作

enum class RespondKind { CARD, BAGUA, PASS, SKILL }

/** asName 非空表示转化牌：例如关羽把红色【桃】当【杀】用、赵云把【杀】当【闪】打 */
data class PlayOption(val cardId: Int, val targets: List<Int>, val asName: String = "", val recast: Boolean = false)
data class RespondOption(val kind: RespondKind, val cardId: Int = -1, val asName: String = "")
data class PickOption(val id: String, val label: String, val cardName: String = "")
data class SkillOption(val id: String, val label: String, val desc: String = "")

sealed interface Request
data class PlayRequest(
    val actions: List<PlayOption>,
    val canEnd: Boolean = true,
    val skills: List<SkillOption> = emptyList(),
) : Request
data class RespondRequest(
    val need: String,
    val reason: String,
    val dyingId: Int = -1,
    val actions: List<RespondOption>,
    /** 无懈可击询问上下文：被响应锦囊的使用者 / 目标 / 牌名 */
    val trickUser: Int = -1,
    val trickTarget: Int = -1,
    val trickCard: String = "",
    /** 判定改判上下文：当前判定牌的花色与点数（judgeSuit 为 Suit.name，judgeRank 1~13） */
    val judgeSuit: String = "",
    val judgeRank: Int = 0,
    /** 无懈可击询问：当前锦囊是否已被抵消（true 表示这次打出无懈是「反制」，让锦囊重新生效） */
    val negated: Boolean = false,
) : Request
data class DiscardRequest(val count: Int, val cards: List<Int>, val prompt: String = "") : Request
data class PickRequest(val prompt: String, val targetId: Int, val options: List<PickOption>) : Request

sealed interface Action {
    data class PlayCard(val cardId: Int, val targets: List<Int> = emptyList(), val asName: String = "") : Action
    data class RespondCard(val cardId: Int, val asName: String = "") : Action
    data class Discard(val cardIds: List<Int>) : Action
    data class Pick(val optionId: String) : Action
    data class UseSkill(val skillId: String) : Action
    data class Recast(val cardId: Int) : Action
    data object EndPlay : Action
    data object Bagua : Action
    data object Pass : Action
}

fun interface Agent {
    suspend fun choose(playerId: Int, req: Request, state: GameState): Action
}

// ---------- 操作记录：存档 = 种子 + 按顺序排列的操作，恢复时确定性回放 ----------

data class RecordedStep(val playerId: Int, val action: Action)

/** 动作编码成一行紧凑文本，整局用 "|" 连接后存进 SharedPreferences */
fun encodeAction(a: Action): String = when (a) {
    is Action.PlayCard -> "P:${a.cardId}:${a.targets.joinToString(",")}" + if (a.asName.isNotEmpty()) ":${a.asName}" else ""
    is Action.RespondCard -> "R:${a.cardId}" + if (a.asName.isNotEmpty()) ":${a.asName}" else ""
    is Action.Discard -> "D:${a.cardIds.joinToString(",")}"
    is Action.Pick -> "K:${a.optionId}"
    is Action.UseSkill -> "U:${a.skillId}"
    is Action.Recast -> "C:${a.cardId}"
    Action.EndPlay -> "E"
    Action.Bagua -> "B"
    Action.Pass -> "S"
}

fun decodeAction(s: String): Action? {
    val i = s.indexOf(':')
    val head = if (i < 0) s else s.substring(0, i)
    val body = if (i < 0) "" else s.substring(i + 1)
    return when (head) {
        "P" -> {
            val parts = body.split(':')
            val targets = if (parts.size > 1 && parts[1].isNotEmpty()) parts[1].split(',').map { it.toInt() } else emptyList()
            Action.PlayCard(parts[0].toInt(), targets, parts.getOrNull(2) ?: "")
        }
        "R" -> {
            val parts = body.split(':')
            Action.RespondCard(parts[0].toInt(), parts.getOrNull(1) ?: "")
        }
        "D" -> Action.Discard(if (body.isEmpty()) emptyList() else body.split(',').map { it.toInt() })
        "K" -> Action.Pick(body)
        "U" -> Action.UseSkill(body)
        "C" -> Action.Recast(body.toInt())
        "E" -> Action.EndPlay
        "B" -> Action.Bagua
        "S" -> Action.Pass
        else -> null
    }
}

fun encodeSteps(steps: List<RecordedStep>): String =
    steps.joinToString("|") { "${it.playerId}#${encodeAction(it.action)}" }

fun decodeSteps(s: String): List<RecordedStep> =
    s.split('|').filter { it.isNotEmpty() }.mapNotNull { seg ->
        val i = seg.indexOf('#')
        if (i < 0) return@mapNotNull null
        decodeAction(seg.substring(i + 1))?.let { RecordedStep(seg.substring(0, i).toInt(), it) }
    }