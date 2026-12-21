package com.sanguo.card.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanguo.card.core.Difficulty

/** 首页：标题 + 游戏介绍 + 难度选择 + 开始 / 继续 / 玩法说明 */
@Composable
fun StartScreen(
    hasSave: Boolean,
    difficulty: Difficulty,
    stats: GameStats = GameStats(),
    onDifficulty: (Difficulty) -> Unit,
    onStart: () -> Unit,
    onContinue: () -> Unit,
    onRules: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .width(80.dp)
                .height(108.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFFF5EFE2), Color(0xFFDED3BB))))
                .border(1.dp, Color(0xFFB8A98A), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("杀", color = Color(0xFF1C2126), fontSize = 46.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        Text("三国卡牌", color = TextMain, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
        Spacer(Modifier.height(6.dp))
        Text("单机离线 · 5 人身份局 · 对手全部由 AI 扮演", color = Dim, fontSize = 13.sp)

        Spacer(Modifier.height(16.dp))
        IntroCard(
            "游戏介绍",
            "这是一款以三国为背景的身份类卡牌游戏。你坐在主公位上，与另外四名玩家同桌，" +
                "其中一人是忠臣、两人是反贼、一人是内奸。除主公外，所有人的身份都是隐藏的，" +
                "每局每位玩家还会随机获得一名武将，拥有各自的体力与技能；你需要通过出牌、观察和推理，找出敌人并先一步击败他们。",
        )
        Spacer(Modifier.height(10.dp))
        IntroCard(
            "胜利条件",
            "你是主公：消灭全部反贼与内奸即获胜。主公阵亡则反贼获胜；若场上只剩内奸一人，则内奸获胜。",
        )

        Spacer(Modifier.height(14.dp))
        DifficultyPicker(difficulty, onDifficulty)
        Spacer(Modifier.height(14.dp))
        BigButton(if (hasSave) "继续上局" else "开始对局", Gold, Color(0xFF10151A), if (hasSave) onContinue else onStart)
        if (hasSave) {
            Spacer(Modifier.height(10.dp))
            BigButton("开始新对局", Green, Color(0xFF0D1A14), onStart)
        }
        Spacer(Modifier.height(10.dp))
        BigButton("玩法说明", Color.Transparent, TextMain, onRules, outlined = true)
        Spacer(Modifier.height(8.dp))
        if (stats.total > 0) {
            Text(
                "已对战 ${stats.total} 局 · 胜 ${stats.wins} 局（${stats.winRate}%）",
                color = Gold.copy(alpha = 0.85f), fontSize = 12.sp,
            )
            Spacer(Modifier.height(3.dp))
        }
        Text("每局自动存档，中途退出下次可继续 · v0.8.1", color = Dim.copy(alpha = 0.7f), fontSize = 11.sp)
    }
}

@Composable
private fun DifficultyPicker(current: Difficulty, onPick: (Difficulty) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("AI 难度", color = Dim, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(current.desc, color = Dim.copy(alpha = 0.85f), fontSize = 10.sp)
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Difficulty.entries.forEach { d ->
                val on = d == current
                val shape = RoundedCornerShape(10.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(shape)
                        .background(if (on) Gold else Panel)
                        .border(1.dp, if (on) Gold else Line, shape)
                        .clickable { onPick(d) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        d.label,
                        color = if (on) Color(0xFF10151A) else TextMain,
                        fontSize = 14.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun IntroCard(title: String, body: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Panel)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(title, color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(body, color = Color(0xFFCBD6DF), fontSize = 13.sp, lineHeight = 21.sp)
    }
}

@Composable
private fun BigButton(text: String, bg: Color, fg: Color, onClick: () -> Unit, outlined: Boolean = false) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .background(bg)
            .then(if (outlined) Modifier.border(1.dp, Line, shape) else Modifier)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
