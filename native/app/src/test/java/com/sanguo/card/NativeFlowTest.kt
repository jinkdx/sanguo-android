package com.sanguo.card

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** 无模拟器端到端：只通过界面点按钮，从开局一路打到结算 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeFlowTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun tagCount(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @After
    fun clearSave() {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("sanguo", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun advance(ms: Long) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        rule.waitForIdle()
    }

    @Test
    fun playAWholeGameThroughUi() {
        rule.waitForIdle()
        rule.onNodeWithText("开始对局").performScrollTo().performClick()
        rule.waitForIdle()
        var steps = 0
        var ends = 0
        var discards = 0
        var passes = 0
        var picks = 0

        while (steps++ < 800) {
            advance(300)
            if (tagCount("btn-restart") > 0) break

            if (tagCount("btn-end") > 0) {
                rule.onAllNodesWithTag("btn-end")[0].performClick(); rule.waitForIdle(); ends++; continue
            }
            if (tagCount("btn-pass") > 0) {
                rule.onAllNodesWithTag("btn-pass")[0].performClick(); rule.waitForIdle(); passes++; continue
            }
            if (tagCount("btn-pick") > 0) {
                rule.onAllNodesWithTag("btn-pick")[0].performClick(); rule.waitForIdle(); picks++; continue
            }
            val disc = rule.onAllNodesWithText("请弃", substring = true).fetchSemanticsNodes()
            if (disc.isNotEmpty()) {
                val txt = disc.first().config[SemanticsProperties.Text].joinToString("") { it.text }
                val count = Regex("请弃 (\\d+) 张").find(txt)?.groupValues?.get(1)?.toInt() ?: 1
                // 弃牌：读提示里的「已选 M」并利用手牌的 selected 语义，点一张未选中的牌（必要时滑动），选够后自动提交
                var guard = 0
                while (guard++ < 60) {
                    val now = rule.onAllNodesWithText("请弃", substring = true).fetchSemanticsNodes()
                    if (now.isEmpty()) break
                    val t = now.first().config[SemanticsProperties.Text].joinToString("") { it.text }
                    val sel = Regex("已选 (\\d+)").find(t)?.groupValues?.get(1)?.toInt() ?: 0
                    if (sel >= count) {
                        advance(300)
                        rule.waitForIdle()
                        continue
                    }
                    val nodes = rule.onAllNodesWithTag("hand").fetchSemanticsNodes()
                    val idx = nodes.indexOfFirst { n ->
                        val isSel = runCatching { n.config[SemanticsProperties.Selected] }.getOrNull() == true
                        val label = runCatching { n.config[SemanticsProperties.Text] }.getOrNull()
                        !isSel && label != null
                    }
                    if (idx >= 0) {
                        rule.onAllNodesWithTag("hand")[idx].performClick()
                    } else {
                        rule.onAllNodesWithTag("hand")[0].performTouchInput { swipeLeft() }
                    }
                    rule.waitForIdle()
                }
                discards++
                continue
            }
        }

        println("FLOW steps=$steps ends=$ends discards=$discards passes=$passes picks=$picks finished=${tagCount("btn-restart") > 0}")
        assertTrue("流程未走到结算，可能存在卡死", tagCount("btn-restart") > 0)

        rule.runOnUiThread {
            val decor = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(bmp))
            File("/tmp/native-shot2.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
