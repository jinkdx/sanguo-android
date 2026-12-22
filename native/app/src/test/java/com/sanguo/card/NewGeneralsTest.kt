package com.sanguo.card

import com.sanguo.card.ai.Ai
import com.sanguo.card.core.Action
import com.sanguo.card.core.Agent
import com.sanguo.card.core.Card
import com.sanguo.card.core.Difficulty
import com.sanguo.card.core.Game
import com.sanguo.card.core.GameState
import com.sanguo.card.core.General
import com.sanguo.card.core.PlayOption
import com.sanguo.card.core.Player
import com.sanguo.card.core.Request
import com.sanguo.card.core.Slot
import com.sanguo.card.core.Suit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.9.0 新武将（刘备/诸葛亮/甄姬/郭嘉/夏侯惇/张辽）与【丈八蛇矛】的覆盖测试 */
class NewGeneralsTest {

    private fun checkInvariants(seed: Int, game: Game) {
        val s = game.state.value
        val total = s.deckCount + s.discardCount + s.players.sumOf { p ->
            p.hand.size + p.equips.values.count { it != null } + p.judgeZone.size
        }
        assertEquals("牌数不守恒 seed=$seed", Game.TOTAL_CARDS, total)
        s.players.forEach { p ->
            if (p.alive) assertTrue("体力超上限 seed=$seed ${p.name}", p.hp <= p.maxHp)
            if (p.hp <= 0) assertTrue("血量非正却存活 seed=$seed ${p.name}", !p.alive)
        }
    }

    @Test
    fun newGeneralsBatchOneTrigger() = runBlocking {
        val poolA = listOf(General.LIUBEI, General.ZHUGE_LIANG, General.ZHENJI, General.GUOJIA, General.XIAHOUDUN)
        val seenA = mutableSetOf<String>()
        var bad = 0
        for (s in 1..80) {
            val game = Game(s, List(5) { Ai(0, Difficulty.NORMAL) }, poolA)
            game.setup()
            val w = game.start()
            if (w == "draw") bad++
            checkInvariants(s, game)
            seenA.addAll(game.history())
        }
        assertEquals("出现平局", 0, bad)
        fun hitsA(k: String) = seenA.count { it.contains(k) }
        println(
            "v0.9-A hits: 洛神=${hitsA("【洛神】")} 观星=${hitsA("【观星】")} 倾国=${hitsA("发动【倾国】")} 天妒=${hitsA("【天妒】")} " +
                "遗计=${hitsA("【遗计】")} 仁德=${hitsA("【仁德】")} 激将=${hitsA("【激将】")} 刚烈=${hitsA("【刚烈】")}"
        )
        assertTrue("洛神未触发", hitsA("【洛神】") > 0)
        assertTrue("观星未触发", hitsA("【观星】") > 0)
        assertTrue("倾国未触发", hitsA("发动【倾国】") > 0)
        assertTrue("天妒未触发", hitsA("【天妒】") > 0)
        assertTrue("遗计未触发", hitsA("【遗计】") > 0)
        assertTrue("仁德未触发", hitsA("【仁德】") > 0)
        assertTrue("激将未触发", hitsA("【激将】") > 0)
        assertTrue("刚烈未触发", hitsA("【刚烈】") > 0)

        // 张辽【突袭】与【丈八蛇矛】
        val poolB = listOf(General.ZHANGLIAO, General.ZHANGFEI, General.ZHAOYUN, General.HUANGGAI, General.ZHENJI)
        val seenB = mutableSetOf<String>()
        for (s in 2000..2150) {
            val game = Game(s, List(5) { Ai(0, Difficulty.NORMAL) }, poolB)
            game.setup()
            val w = game.start()
            if (w == "draw") bad++
            checkInvariants(s, game)
            seenB.addAll(game.history())
        }
        assertEquals("出现平局", 0, bad)
        fun hitsB(k: String) = seenB.count { it.contains(k) }
        println("v0.9-B hits: 突袭=${hitsB("【突袭】获得")} 丈八=${hitsB("【丈八蛇矛】")}")
        assertTrue("突袭未触发", hitsB("【突袭】获得") > 0)
        assertTrue("丈八蛇矛未触发", hitsB("【丈八蛇矛】") > 0)
    }

    @Test
    fun kongchengBlocksShaAndDuel() {
        var found = false
        val dummy = object : Agent {
            override suspend fun choose(playerId: Int, req: Request, state: GameState) = Action.Pass
        }
        for (s in 1..300) {
            val g = Game(s, List(5) { dummy })
            g.setup()
            val pf = Game::class.java.getDeclaredField("players").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val players = pf.get(g) as MutableList<Player>
            val zg = players.firstOrNull { it.general == General.ZHUGE_LIANG } ?: continue
            val attacker = players.firstOrNull { it !== zg } ?: continue
            found = true
            zg.hand.clear()
            attacker.equips[Slot.WEAPON] = Card(99990, "麒麟弓", Suit.HEART, 5) // 攻击范围 5，保证距离够
            attacker.hand.clear()
            attacker.hand.add(Card(99991, "杀", Suit.SPADE, 7))
            attacker.hand.add(Card(99992, "决斗", Suit.SPADE, 1))
            val m = Game::class.java.getDeclaredMethod("legalPlayActions", Player::class.java).apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val acts = m.invoke(g, attacker) as List<PlayOption>
            assertFalse("空城：诸葛亮无手牌时不应能被【杀】指定", acts.any { it.cardId == 99991 && zg.id in it.targets })
            assertFalse("空城：诸葛亮无手牌时不应能被【决斗】指定", acts.any { it.cardId == 99992 && zg.id in it.targets })
            // 若场上还有别的可选目标，其他角色不受影响（只验证空城本人）
            zg.hand.add(Card(99993, "闪", Suit.DIAMOND, 8))
            @Suppress("UNCHECKED_CAST")
            val acts2 = m.invoke(g, attacker) as List<PlayOption>
            assertTrue("有手牌后应能对诸葛亮出【杀】", acts2.any { it.cardId == 99991 && zg.id in it.targets })
            assertTrue("有手牌后应能对诸葛亮【决斗】", acts2.any { it.cardId == 99992 && zg.id in it.targets })
            break
        }
        assertTrue("1..300 未找到含诸葛亮的种子", found)
    }
}
