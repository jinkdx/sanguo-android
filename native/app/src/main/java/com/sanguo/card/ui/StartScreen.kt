package com.sanguo.card.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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

/** 首页：标题 + 游戏介绍 + 开始 / 继续 / 玩法说明 */
@Composable
fun StartScreen(hasSave: Boolean, onStart: () -> Unit, onContinue: () -> Unit, onRules: () -> Unit) {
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
            "怎么操作",
            "点一张手牌，再点目标玩家，最后按绿色按钮打出；没有想出的牌时点「结束出牌」。" +
                "别人对你出【杀】或【决斗】时，屏幕下方会出现提示，点手牌中的【闪】或【杀】再按「打出」即可响应；有锦囊生效时，手里有【无懈可击】也可以选择抵消。",
        )
        Spacer(Modifier.height(10.dp))
        IntroCard(
            "胜利条件",
            "你是主公：消灭全部反贼与内奸即获胜。主公阵亡则反贼获胜；若场上只剩内奸一人，则内奸获胜。",
        )

        Spacer(Modifier.height(18.dp))
        BigButton(if (hasSave) "继续上局" else "开始对局", Gold, Color(0xFF10151A), if (hasSave) onContinue else onStart)
        if (hasSave) {
            Spacer(Modifier.height(10.dp))
            BigButton("开始新对局", Green, Color(0xFF0D1A14), onStart)
        }
        Spacer(Modifier.height(10.dp))
        BigButton("玩法说明", Color.Transparent, TextMain, onRules, outlined = true)
        Spacer(Modifier.height(8.dp))
        Text("每局自动存档，中途退出下次可继续", color = Dim.copy(alpha = 0.7f), fontSize = 11.sp)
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
