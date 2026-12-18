package com.sanguo.card

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 无模拟器的 Compose 渲染验证：首页 → 玩法说明 → 牌桌，断言关键节点并截图落盘 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeUiTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @After
    fun clearSave() {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("sanguo", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun shot(path: String) {
        rule.runOnUiThread {
            val decor = rule.activity.window.decorView
            println("SHOT decor ${decor.width}x${decor.height}")
            if (decor.width > 0 && decor.height > 0) {
                val bmp = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                decor.draw(Canvas(bmp))
                File(path).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                println("SHOT saved $path")
            }
        }
    }

    @Test
    fun startPageThenTable() {
        rule.waitForIdle()
        rule.onNodeWithText("三国卡牌").assertExists()
        rule.onNodeWithText("游戏介绍").assertExists()
        rule.onNodeWithText("AI 难度").assertExists()
        rule.onNodeWithText("简单").assertExists()
        rule.onNodeWithText("困难").assertExists()
        rule.onNodeWithText("玩法说明").assertExists()
        shot("/tmp/native-shot-home.png")

        rule.onNodeWithText("玩法说明").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("一、身份与目标").assertExists()
        rule.onNodeWithText("三、三种牌").assertExists()
        rule.onNodeWithText("六、武将技能").assertExists()
        rule.onNodeWithText("【借刀杀人】").assertExists()
        rule.onNodeWithText("【铁索连环】").assertExists()
        rule.onNodeWithText("司马懿（3 血）· 反馈 / 鬼才").assertExists()
        rule.onNodeWithText("吕布（4 血）· 无双").assertExists()
        shot("/tmp/native-shot-rules.png")
        rule.onNodeWithText("返回").performClick()
        rule.waitForIdle()

        val hasStart = rule.onAllNodesWithText("开始对局").fetchSemanticsNodes().isNotEmpty()
        rule.onNodeWithText(if (hasStart) "开始对局" else "继续上局").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("结束出牌").assertExists()
        rule.onNodeWithText("你").assertExists()
        rule.onNodeWithText("出牌阶段：点手牌→再点目标").assertExists()
        rule.onNodeWithText("规则").assertExists()
        rule.onNodeWithText("战报").assertExists()
        rule.onNodeWithText("设置").assertExists()
        shot("/tmp/native-shot.png")

        // 战报弹层可以打开并关闭
        rule.onNodeWithText("战报").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("本局战报").assertExists()
        rule.onNodeWithText("关闭").performClick()
        rule.waitForIdle()

        // 设置弹层可以打开并关闭
        rule.onNodeWithText("设置").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("音效").assertExists()
        rule.onNodeWithText("背景音乐").assertExists()
        rule.onNodeWithText("出牌节奏（AI 每步停顿）").assertExists()
        rule.onNodeWithText("标准").assertExists()
        rule.onNodeWithText("关闭").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("结束出牌").assertExists()

        // 暂停与继续：暂停后出现悬浮提示，点击即恢复
        rule.onNodeWithText("暂停").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("已暂停 · 点此继续").assertExists()
        rule.onNodeWithText("已暂停 · 点此继续").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("暂停").assertExists()
    }
}
