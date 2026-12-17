package com.sanguo.card.core

import java.util.concurrent.atomic.AtomicInteger

/**
 * 回放代理：按记录顺序返回当时的动作；记录用完后交给真正的 agent 继续下。
 * 用于「退出自动存档」：引擎是确定性的，同一 seed + 同一操作序列 = 同一局面。
 */
class ReplayingAgent(
    private val playerId: Int,
    private val steps: List<RecordedStep>,
    private val cursor: AtomicInteger,
    private val fallback: Agent,
) : Agent {
    override suspend fun choose(playerId: Int, req: Request, state: GameState): Action {
        while (true) {
            val i = cursor.get()
            if (i >= steps.size) return fallback.choose(playerId, req, state)
            val step = steps[i]
            if (!cursor.compareAndSet(i, i + 1)) continue
            if (step.playerId != playerId) {
                // 记录与实际座位不一致（存档损坏），放弃回放直接接管
                cursor.set(steps.size)
                return fallback.choose(playerId, req, state)
            }
            return step.action
        }
    }
}

object SaveCodec {
    /** 存档格式：seed@难度@动作序列；兼容旧的 seed@动作序列（按 NORMAL 处理） */
    fun encode(seed: Int, steps: List<RecordedStep>, difficulty: String = "NORMAL"): String =
        "$seed@$difficulty@${encodeSteps(steps)}"

    fun decode(s: String): Triple<Int, String, List<RecordedStep>>? {
        val parts = s.split('@', limit = 3)
        if (parts.size < 2) return null
        val seed = parts[0].toIntOrNull() ?: return null
        return if (parts.size == 2) {
            Triple(seed, "NORMAL", decodeSteps(parts[1]))
        } else {
            Triple(seed, parts[1], decodeSteps(parts[2]))
        }
    }
}