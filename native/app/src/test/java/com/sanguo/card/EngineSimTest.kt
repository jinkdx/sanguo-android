package com.sanguo.card

import com.sanguo.card.ai.Ai
import com.sanguo.card.core.Game
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 与 JS 版 tools/sim.mjs 等价的无界面回归：100 局全 AI 对战 */
class EngineSimTest {

    @Test
    fun aiGamesAreConsistent() = runBlocking {
        var lord = 0
        var rebel = 0
        var spy = 0
        var totalTurns = 0

        for (i in 0 until 100) {
            val seed = 1000 + i
            val game = Game(seed, List(5) { Ai(0) })
            game.setup()
            val winner = game.start()
            val s = game.state.value

            val total = s.deckCount + s.discardCount + s.players.sumOf { p ->
                p.hand.size + p.equips.values.count { it != null } + p.judgeZone.size
            }
            assertEquals("牌数不守恒 seed=$seed", 90, total)
            assertNotEquals("出现平局 seed=$seed", "draw", winner)
            s.players.forEach { p ->
                if (p.alive) assertTrue("体力超上限 seed=$seed ${p.name}", p.hp <= p.maxHp)
                if (p.hp <= 0) assertTrue("血量非正却存活 seed=$seed ${p.name}", !p.alive)
            }

            when (winner) {
                "lord" -> lord++
                "rebel" -> rebel++
                "spy" -> spy++
            }
            totalTurns += s.turn
        }

        println("lord=$lord rebel=$rebel spy=$spy avgTurns=${totalTurns / 100.0}")
        assertEquals(100, lord + rebel + spy)
        assertTrue("反贼胜率异常", rebel in 20..70)
    }
}