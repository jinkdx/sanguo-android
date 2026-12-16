package com.sanguo.card.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class HumanPrompt(val seq: Int, val req: Request)

/** 真人玩家：引擎在这里挂起，等界面把动作交回来 */
class HumanAgent : Agent {
    private var seq = 0
    private var pending: CompletableDeferred<Action>? = null
    private val _prompt = MutableStateFlow<HumanPrompt?>(null)
    val prompt: StateFlow<HumanPrompt?> = _prompt

    override suspend fun choose(playerId: Int, req: Request, state: GameState): Action {
        val d = CompletableDeferred<Action>()
        pending = d
        _prompt.value = HumanPrompt(++seq, req)
        try {
            return d.await()
        } finally {
            if (pending === d) {
                pending = null
                _prompt.value = null
            }
        }
    }

    fun submit(action: Action) {
        pending?.complete(action)
    }

    fun cancelPending() {
        val p = pending
        pending = null
        _prompt.value = null
        p?.cancel()
    }
}