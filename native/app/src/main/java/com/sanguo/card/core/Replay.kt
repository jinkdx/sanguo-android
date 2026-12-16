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
    fun encode(seed: Int, steps: List<RecordedStep>): String = "$seed@${encodeSteps(steps)}"

    fun decode(s: String): Pair<Int, List<RecordedStep>>? {
        val at = s.indexOf('@')
        if (at <= 0) return null
        val seed = s.substring(0, at).toIntOrNull() ?: return null
        return seed to decodeSteps(s.substring(at + 1))
    }
}