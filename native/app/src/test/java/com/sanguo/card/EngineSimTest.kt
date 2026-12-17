package com.sanguo.card

import com.sanguo.card.ai.Ai
import com.sanguo.card.ai.beliefOf
import com.sanguo.card.core.Difficulty
import com.sanguo.card.core.FxEvent
import com.sanguo.card.core.Game
import com.sanguo.card.core.GameState
import com.sanguo.card.core.General
import com.sanguo.card.core.PlayerView
import com.sanguo.card.core.Role
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 与 JS 版 tools/sim.mjs 等价的无界面回归：全 AI 对战，校验牌数守恒、体力边界、技能覆盖与难度稳定性 */
class EngineSimTest {

    private fun checkInvariants(seed: Int, game: Game, winner: String?) {
        val s = game.state.value
        val total = s.deckCount + s.discardCount + s.players.sumOf { p ->
            p.hand.size + p.equips.values.count { it != null } + p.judgeZone.size
        }
        assertEquals("牌数不守恒 seed=$seed", Game.TOTAL_CARDS, total)
        assertNotEquals("出现平局 seed=$seed", "draw", winner)
        s.players.forEach { p ->
            if (p.alive) assertTrue("体力超上限 seed=$seed ${p.name}", p.hp <= p.maxHp)
            if (p.hp <= 0) assertTrue("血量非正却存活 seed=$seed ${p.name}", !p.alive)
        }
    }

    @Test
    fun aiGamesAreConsistent() = runBlocking {
        var lord = 0
        var rebel = 0
        var spy = 0
        var totalTurns = 0
        val seen = mutableSetOf<String>()

        for (i in 0 until 100) {
            val seed = 1000 + i
            val game = Game(seed, List(5) { Ai(0, Difficulty.NORMAL) })
            game.setup()
            val winner = game.start()
            seen.addAll(game.history())
            checkInvariants(seed, game, winner)

            when (winner) {
                "lord" -> lord++
                "rebel" -> rebel++
                "spy" -> spy++
            }
            totalTurns += game.state.value.turn
        }

        println("NORMAL lord=$lord rebel=$rebel spy=$spy avgTurns=${totalTurns / 100.0}")

        // 时机总线、无懈可击与转化技能覆盖：100 局 AI 对战里这些机制都应至少被触发过一次
        fun hits(keyword: String) = seen.count { it.contains(keyword) }
        println(
            "hits: 无懈可击=${hits("无懈可击")} 抵消=${hits("被【无懈可击】抵消")} 奸雄=${hits("【奸雄】")} 反馈=${hits("【反馈】")} " +
                "英姿=${hits("【英姿】")} 闭月=${hits("【闭月】")} 集智=${hits("【集智】")} 苦肉=${hits("【苦肉】")} " +
                "武圣=${hits("【武圣】")} 龙胆=${hits("【龙胆】")} 无双=${hits("【无双】")} 裸衣=${hits("【裸衣】")} 急救=${hits("【急救】")} " +
                "鬼才=${hits("【鬼才】")} 借刀=${hits("【借刀杀人】")} 五谷=${hits("【五谷丰登】")} 铁索=${hits("【铁索连环】")} " +
                "重铸=${hits("重铸【铁索连环】")} 火攻=${hits("【火攻】")} 传导=${hits("【铁索连环】传导")}"
        )
        assertTrue("无懈可击从未打出", hits("无懈可击") > 0)
        assertTrue("锦囊从未被无懈抵消", hits("被【无懈可击】抵消") > 0)
        assertTrue("武圣从未发动", hits("【武圣】") > 0)
        assertTrue("龙胆从未发动", hits("【龙胆】") > 0)
        assertTrue("借刀杀人从未使用", hits("【借刀杀人】") > 0)
        assertTrue("五谷丰登从未使用", hits("【五谷丰登】") > 0)
        assertTrue("铁索连环从未使用", hits("【铁索连环】") > 0)
        assertTrue("火攻从未使用", hits("【火攻】") > 0)
        assertTrue("无双从未触发", hits("【无双】") > 0)
        assertTrue("裸衣从未触发", hits("【裸衣】") > 0)
        assertTrue("鬼才从未触发", hits("【鬼才】") > 0)
        assertTrue("急救从未触发", hits("【急救】") > 0)

        assertEquals(100, lord + rebel + spy)
        assertTrue("反贼胜率异常", rebel in 15..75)
    }

    @Test
    fun allDifficultiesAreStable() = runBlocking {
        for (diff in Difficulty.entries) {
            var lord = 0
            var rebel = 0
            var spy = 0
            var turns = 0
            val seen = mutableSetOf<String>()
            for (i in 0 until 60) {
                val seed = 5000 + i
                val game = Game(seed, List(5) { Ai(0, diff) })
                game.setup()
                val winner = game.start()
                seen.addAll(game.history())
                checkInvariants(seed, game, winner)
                when (winner) {
                    "lord" -> lord++
                    "rebel" -> rebel++
                    "spy" -> spy++
                }
                turns += game.state.value.turn
            }
            println("${diff.name} lord=$lord rebel=$rebel spy=$spy avgTurns=${turns / 60.0} 无懈=${seen.count { it.contains("无懈可击") }} 苦肉=${seen.count { it.contains("【苦肉】") }}")
            assertEquals(60, lord + rebel + spy)
            // 简单难度不用无懈可击，普通/困难会使用
            if (diff == Difficulty.EASY) {
                assertEquals("简单难度不应使用无懈可击", 0, seen.count { it.contains("打出【无懈可击】") })
            } else {
                assertTrue("${diff.name} 难度从未使用无懈可击", seen.any { it.contains("打出【无懈可击】") })
            }
        }
    }

    @Test
    fun allCardsHaveDescriptions() {
        val missing = com.sanguo.card.core.META.keys.filter { com.sanguo.card.core.cardDesc(it).isBlank() }
        assertTrue("以下牌缺少效果说明: $missing", missing.isEmpty())
        assertTrue(com.sanguo.card.core.cardDesc("杀").contains("【闪】"))
        assertTrue(com.sanguo.card.core.cardDesc("铁索连环").contains("重铸"))
    }

    @Test
    fun beliefFollowsPublicEvidence() {
        fun pv(id: Int, role: Role, revealed: Boolean = false) = PlayerView(
            id = id, seat = id, name = "P$id", role = role, alive = true,
            hp = 4, maxHp = 4, hand = emptyList(), equips = emptyMap(), judgeZone = emptyList(),
            revealed = revealed, general = General.ZHANGFEI,
        )
        // 2 号位是主公（公开），0 号位是我（反贼），1/3 号位未知
        val players = listOf(
            pv(0, Role.REBEL),
            pv(1, Role.LOYAL),
            pv(2, Role.LORD, revealed = true),
            pv(3, Role.REBEL),
            pv(4, Role.SPY),
        )
        // 1 号位对主公出杀，3 号位救过主公
        val state = GameState(
            players = players,
            events = listOf(FxEvent(1, 2, "harm"), FxEvent(3, 2, "help")),
        )
        val beliefs = beliefOf(players[0], state)
        val b1 = beliefs[1]!!
        val b3 = beliefs[3]!!
        val b4 = beliefs[4]!!
        println("beliefs: P1(loyal=${"%.2f".format(b1.loyal)} rebel=${"%.2f".format(b1.rebel)} spy=${"%.2f".format(b1.spy)}) " +
            "P3(loyal=${"%.2f".format(b3.loyal)} rebel=${"%.2f".format(b3.rebel)}) P4(rebel=${"%.2f".format(b4.rebel)})")
        // 打主公的人更像反贼/内奸，不像忠臣
        assertTrue("打主公者应更偏向反贼", b1.rebel > b1.loyal)
        assertTrue("打主公者应更偏向反贼", b1.rebel > b1.spy)
        // 救主公的人更像忠臣
        assertTrue("救主公者应更偏向忠臣", b3.loyal > b3.rebel)
        // 其他每个座位的三项概率之和为 1
        beliefs.filterKeys { it != 0 }.values.forEach { b ->
            assertEquals(1.0, b.loyal + b.rebel + b.spy, 1e-6)
        }
        // 主公身份公开，概率必为忠臣 1.0
        assertEquals(1.0, beliefs[2]!!.loyal, 1e-6)
    }
}