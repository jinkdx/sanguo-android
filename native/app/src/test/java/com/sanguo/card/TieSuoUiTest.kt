package com.sanguo.card

import android.content.Context
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.sanguo.card.core.Action
import com.sanguo.card.core.Agent
import com.sanguo.card.core.Difficulty
import com.sanguo.card.core.Game
import com.sanguo.card.core.GameState
import com.sanguo.card.core.PlayRequest
import com.sanguo.card.core.Request
import com.sanguo.card.ui.GameViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** 回归：主公手握【铁索连环】+【无懈可击】时，选中→点座位多选→使用，应能连上两人且不被询问是否无懈自己的锦囊 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TieSuoUiTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @After
    fun clearSave() {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("sanguo", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun tagCount(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test
    fun tieSuoLianHuanTwoTargets() {
        rule.waitForIdle()
        val dummy = object : Agent {
            override suspend fun choose(playerId: Int, req: Request, state: GameState) = Action.Pass
        }
        var seed = -1
        for (s in 1..5000) {
            val g = Game(s, List(5) { dummy })
            g.setup()
            val hand = g.state.value.players[0].hand.map { it.name }
            if ("铁索连环" in hand && "无懈可击" in hand) { seed = s; break }
        }
        assertTrue("未找到合适种子", seed > 0)
        val vm = ViewModelProvider(rule.activity)[GameViewModel::class.java]
        val m = vm.javaClass.getDeclaredMethod("launchGame", Int::class.javaPrimitiveType, List::class.java, Difficulty::class.java)
        m.isAccessible = true
        rule.runOnUiThread { m.invoke(vm, seed, emptyList<Any>(), Difficulty.NORMAL) }
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        rule.waitForIdle()
        if (tagCount("btn-guide") > 0) { rule.onAllNodesWithTag("btn-guide")[0].performClick(); rule.waitForIdle() }

        val idx = rule.onAllNodesWithTag("hand").fetchSemanticsNodes()
            .indexOfFirst { it.config.toString().contains("铁索连环") }
        assertTrue("手牌里没找到铁索连环", idx >= 0)
        rule.onAllNodesWithTag("hand")[idx].performClick(); rule.waitForIdle()

        rule.onAllNodesWithTag("seat-1")[0].performClick(); rule.waitForIdle()
        assertEquals(1, tagCount("btn-target"))
        assertTrue(rule.onAllNodesWithTag("btn-target")[0].fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }.contains("使用【铁索连环】"))

        rule.onAllNodesWithTag("seat-2")[0].performClick(); rule.waitForIdle()
        val label = rule.onAllNodesWithTag("btn-target")[0].fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
        assertTrue("双目标按钮文案异常: $label", label.contains("、"))
        rule.onAllNodesWithTag("btn-target")[0].performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        rule.waitForIdle()

        // 使用后应直接结算并回到出牌阶段，而不是被询问是否用无懈可击抵消自己的铁索连环
        assertTrue(rule.onAllNodesWithText("横置", substring = true).fetchSemanticsNodes().size >= 2)
        val st = vm.state.value
        assertTrue(st.players[1].chained && st.players[2].chained)
        assertTrue(vm.prompt.value?.req is PlayRequest)
    }
}
