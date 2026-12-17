package com.sanguo.card.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import com.sanguo.card.core.Fx
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanguo.card.core.Action
import com.sanguo.card.core.Card
import com.sanguo.card.core.DiscardRequest
import com.sanguo.card.core.GameState
import com.sanguo.card.core.PickRequest
import com.sanguo.card.core.PlayRequest
import com.sanguo.card.core.PlayerView
import com.sanguo.card.core.Request
import com.sanguo.card.core.RespondKind
import com.sanguo.card.core.RespondRequest
import com.sanguo.card.core.Role
import com.sanguo.card.core.suitRank
import kotlin.math.max

@Composable
fun GameScreen(vm: GameViewModel) {
    val atStart by vm.atStart.collectAsState()
    var showRules by remember { mutableStateOf(false) }

    if (atStart) {
        StartScreen(
            hasSave = vm.hasSave.collectAsState().value,
            difficulty = vm.difficulty.collectAsState().value,
            onDifficulty = { vm.setDifficulty(it) },
            onStart = { vm.newGame() },
            onContinue = { vm.continueGame() },
            onRules = { showRules = true },
        )
        if (showRules) RulesScreen { showRules = false }
        return
    }
    if (showRules) {
        RulesScreen { showRules = false }
        return
    }

    val state by vm.state.collectAsState()
    val prompt by vm.prompt.collectAsState()
    val req: Request? = prompt?.req
    val me = state.players.getOrNull(0)

    // 引擎事件 → 音效
    val fx = state.fx
    LaunchedEffect(fx.seq) {
        if (fx.seq > 0) vm.sound.play(fx.kind)
    }

    // 每个新请求重置选择状态
    var selected by remember(prompt?.seq) { mutableStateOf<Int?>(null) }
    var multi by remember(prompt?.seq) { mutableStateOf<Set<Int>>(emptySet()) }
    var skillDetail by remember { mutableStateOf<PlayerView?>(null) }

    val allowed: Set<Int> = when (req) {
        is PlayRequest -> req.actions.map { it.cardId }.toSet()
        is RespondRequest -> req.actions.filter { it.kind == RespondKind.CARD }.map { it.cardId }.toSet()
        is DiscardRequest -> req.cards.toSet()
        else -> emptySet()
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            TopBar(state, onRestart = { vm.showStart() }, onRules = { showRules = true })
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))

            if (state.players.size == 5) {
                SeatsGrid(state.players, state.currentSeat, state.finished, fx) { p -> skillDetail = p }
            }

            LogBox(state.log, Modifier.weight(1f).padding(horizontal = 10.dp))

            if (me != null) {
                Box {
                    MeBar(me, Modifier.padding(horizontal = 10.dp)) { skillDetail = me }
                    Box(modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp)) { FloatText(fx, 0) }
                }
                HandRow(
                    me = me,
                    allowed = allowed,
                    selectedId = selected,
                    multi = multi,
                    modifier = Modifier.padding(horizontal = 10.dp),
                    onCard = { uid ->
                        when (req) {
                            is DiscardRequest -> {
                                val next = if (uid in multi) multi - uid else multi + uid
                                multi = next
                                if (next.size == req.count) vm.submit(Action.Discard(next.toList()))
                            }
                            is PlayRequest -> selected = if (selected == uid) null else uid
                            is RespondRequest -> selected = if (selected == uid) null else uid
                            else -> {}
                        }
                    },
                )
            }

            ActionBar(
                state = state,
                req = req,
                selected = selected,
                multiCount = multi.size,
                submit = { action -> vm.submit(action) },
                onCancel = { selected = null },
            )
        }

        // 出牌横幅：谁对谁用了什么
        Banner(fx)

        skillDetail?.let { p -> SkillDialog(p) { skillDetail = null } }

        if (state.finished) {
            ResultOverlay(state, onRestart = { vm.newGame() }, onHome = { vm.showStart() })
        }
    }
}

@Composable
private fun Banner(fx: Fx) {
    var visible by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    LaunchedEffect(fx.seq) {
        if (fx.seq > 0 && fx.kind in setOf("attack", "card", "judge", "win", "lose")) {
            text = fx.text
            visible = true
            delay(1300)
            visible = false
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(160)) + slideInVertically(tween(200)) { -it },
            exit = fadeOut(tween(300)) + slideOutVertically(tween(300)) { -it },
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 48.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xE6262F36))
                    .border(1.dp, Gold.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(text, color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** 座位上的伤害 / 回复飘字 */
@Composable
private fun FloatText(fx: Fx, targetId: Int) {
    var visible by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var up by remember { mutableStateOf(false) }
    LaunchedEffect(fx.seq) {
        if (fx.targetId == targetId && (fx.kind == "damage" || fx.kind == "heal")) {
            text = fx.text
            up = fx.kind == "heal"
            visible = true
            delay(900)
            visible = false
        }
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(120)) + slideInVertically(tween(200)) { if (up) it / 2 else -it / 3 },
        exit = fadeOut(tween(350)) + slideOutVertically(tween(350)) { if (up) it else -it },
    ) {
        Text(
            text,
            color = if (up) Green else Red,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(end = 2.dp),
        )
    }
}

@Composable
private fun TopBar(state: GameState, onRestart: () -> Unit, onRules: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("牌堆 ${state.deckCount}", color = Dim, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(
            "弃牌 ${state.discardCount}", color = Dim, fontSize = 12.sp,
            textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
        )
        Row(Modifier.weight(1.5f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text("回合 ${max(1, state.turn)}", color = Dim, fontSize = 12.sp, softWrap = false)
            Spacer(Modifier.width(8.dp))
            Text(
                "规则", color = Gold.copy(alpha = 0.85f), fontSize = 12.sp, softWrap = false,
                modifier = Modifier.clickable { onRules() }.padding(horizontal = 2.dp, vertical = 4.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "首页", color = Gold.copy(alpha = 0.85f), fontSize = 12.sp, softWrap = false,
                modifier = Modifier.clickable { onRestart() }.padding(horizontal = 2.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun SeatsGrid(players: List<PlayerView>, currentSeat: Int, finished: Boolean, fx: Fx, onSkill: (PlayerView) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        players.drop(1).chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { p ->
                    SeatCard(p, active = p.seat == currentSeat && !finished, fx = fx, onSkill = { onSkill(p) }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SeatCard(p: PlayerView, active: Boolean, fx: Fx, onSkill: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .alpha(if (p.alive) 1f else 0.42f)
                .background(Panel, shape)
                .border(if (active) 1.5.dp else 1.dp, if (active) Gold else Line, shape)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                SkillChip(p.general.skill, onSkill)
                if (p.general.skill2.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    SkillChip(p.general.skill2, onSkill)
                }
            }
            Text(if (p.revealed) p.role.label else "未知", color = Gold, fontSize = 11.sp)
        }
        Text(hpText(p.hp, p.maxHp), color = Red, fontSize = 13.sp, letterSpacing = 1.sp)
        val equips = p.equips.values.filterNotNull().joinToString(" ") { it.name }
        Text(
            buildString {
                append("手牌 ${p.hand.size}")
                if (equips.isNotEmpty()) append(" · ").append(equips)
                if (p.chained) append(" · 连环中")
            },
            color = Dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (p.judgeZone.isNotEmpty()) {
            Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                p.judgeZone.forEach { JudgeChip(it.name) }
            }
        }
        }
        Box(modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 6.dp)) { FloatText(fx, p.id) }
    }
}

@Composable
private fun SkillChip(name: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(Color(0xFF3A3324), RoundedCornerShape(4.dp))
            .clickable { onClick() }
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(name, color = Gold, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SkillDialog(p: PlayerView, onClose: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB3080B0E))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 240.dp)
                .background(Panel, RoundedCornerShape(14.dp))
                .border(1.dp, Line, RoundedCornerShape(14.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { }
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Text("${p.name} · ${p.general.label}", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("体力上限 ${p.maxHp}" + if (p.role == Role.LORD) "（${p.general.hp} + 主公 1）" else "", color = Dim, fontSize = 11.sp)
            Spacer(Modifier.height(12.dp))
            Text("【${p.general.skill}】", color = Gold, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(p.general.desc, color = Color(0xFFCBD6DF), fontSize = 13.sp, lineHeight = 20.sp)
            if (p.general.skill2.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("【${p.general.skill2}】", color = Gold, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(p.general.desc2, color = Color(0xFFCBD6DF), fontSize = 13.sp, lineHeight = 20.sp)
            }
            Spacer(Modifier.height(16.dp))
            Btn("知道了", BtnStyle.PRIMARY, tag = "btn-skill-close", onClick = onClose)
        }
    }
}

@Composable
private fun JudgeChip(name: String) {
    Box(
        modifier = Modifier
            .border(1.dp, Gold, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(name, color = Gold, fontSize = 10.sp)
    }
}

@Composable
private fun ChainChip() {
    Box(
        modifier = Modifier
            .background(Color(0xFF4A2E1E), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text("连环", color = Color(0xFFFFB37A), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun EquipChip(name: String) {
    Box(
        modifier = Modifier
            .background(Color(0xFF2F3B45), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(name, color = Color(0xFFCBD6DF), fontSize = 10.sp)
    }
}

@Composable
private fun LogBox(log: List<String>, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val shown = remember(log) { log.takeLast(60) }
    LaunchedEffect(shown.size, shown.lastOrNull()) {
        if (shown.isNotEmpty()) listState.scrollToItem(shown.size - 1)
    }
    val shape = RoundedCornerShape(10.dp)
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF10151A), shape)
            .border(1.dp, Line, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        itemsIndexed(shown) { idx, line ->
            Text(
                line,
                color = if (idx == shown.lastIndex) TextMain else Color(0xFFB9C4CD),
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun MeBar(me: PlayerView, modifier: Modifier = Modifier, onSkill: () -> Unit = {}) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Panel2)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(me.name, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(6.dp))
        Text("主公 · ${me.general.label}", color = Gold, fontSize = 11.sp)
        Spacer(Modifier.width(6.dp))
        SkillChip(me.general.skill, onSkill)
        if (me.general.skill2.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            SkillChip(me.general.skill2, onSkill)
        }
        Spacer(Modifier.width(8.dp))
        Text(hpText(me.hp, me.maxHp), color = Red, fontSize = 13.sp, letterSpacing = 1.sp)
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            me.equips.values.filterNotNull().forEach { EquipChip(it.name) }
            me.judgeZone.forEach { JudgeChip(it.name) }
            if (me.chained) ChainChip()
        }
    }
}

@Composable
private fun HandRow(
    me: PlayerView,
    allowed: Set<Int>,
    selectedId: Int?,
    multi: Set<Int>,
    modifier: Modifier = Modifier,
    onCard: (Int) -> Unit,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth().heightIn(min = 108.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (me.hand.isEmpty()) {
            item { Text("手牌已空", color = Dim, fontSize = 12.sp) }
        }
        items(me.hand, key = { it.uid }) { card ->
            HandCard(
                card = card,
                enabled = card.uid in allowed,
                selected = card.uid == selectedId || card.uid in multi,
                onClick = { onCard(card.uid) },
            )
        }
    }
}

@Composable
private fun HandCard(card: Card, enabled: Boolean, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(7.dp)
    val lift by animateDpAsState(if (selected) (-9).dp else 0.dp, label = "lift")
    Box(
        modifier = Modifier
            .offset(y = lift)
            .width(62.dp)
            .height(88.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .shadow(if (selected) 8.dp else 2.dp, shape)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFFF5EFE2), Color(0xFFDED3BB))))
            .border(if (selected) 2.dp else 1.dp, if (selected) Gold else Color(0xFFB8A98A), shape)
            .testTag("hand")
            .then(if (enabled) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 4.dp, vertical = 5.dp),
    ) {
        Text(
            suitRank(card),
            color = if (card.suit.red) Color(0xFFC0392B) else Color(0xFF2A2F36),
            fontSize = 11.sp,
            modifier = Modifier.align(Alignment.TopStart),
        )
        Text(
            card.name,
            color = Color(0xFF1C2126),
            fontSize = if (card.name.length >= 4) 13.sp else 17.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

private enum class BtnStyle { PRIMARY, OK, TARGET, GHOST }

@Composable
private fun Btn(text: String, style: BtnStyle, tag: String? = null, onClick: () -> Unit) {
    val bg = when (style) {
        BtnStyle.PRIMARY -> Gold
        BtnStyle.OK -> Green
        BtnStyle.TARGET -> Color(0xFF3D4C57)
        BtnStyle.GHOST -> Color.Transparent
    }
    val fg = when (style) {
        BtnStyle.PRIMARY -> Color(0xFF10151A)
        BtnStyle.OK -> Color(0xFF0D1A14)
        BtnStyle.TARGET -> TextMain
        BtnStyle.GHOST -> Dim
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .then(if (style == BtnStyle.GHOST) Modifier.border(1.dp, Line, shape) else Modifier)
            .clip(shape)
            .background(bg, shape)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionBar(
    state: GameState,
    req: Request?,
    selected: Int?,
    multiCount: Int,
    submit: (Action) -> Unit,
    onCancel: () -> Unit,
) {
    val me = state.players.getOrNull(0) ?: return
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 12.dp).heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (req) {
            null -> {
                if (!state.finished) Text("等待其他玩家行动…", color = Dim, fontSize = 12.sp)
            }

            is PlayRequest -> {
                val card = selected?.let { id -> me.hand.firstOrNull { it.uid == id } }
                val opts = if (selected != null) req.actions.filter { it.cardId == selected && !it.recast } else emptyList()
                val recast = if (selected != null) req.actions.any { it.cardId == selected && it.recast } else false
                // (目标列表, 转化牌名) 去重；借刀杀人有两个目标：持有武器者 + 被指定出杀者
                val targetOpts = opts.filter { it.targets.isNotEmpty() }.map { it.targets to it.asName }.distinct()
                val zeroOpts = opts.filter { it.targets.isEmpty() }.map { it.asName }.distinct()

                if (selected != null && card != null && (opts.isNotEmpty() || recast)) {
                    if (targetOpts.isEmpty()) {
                        zeroOpts.forEach { asName ->
                            val label = if (asName.isNotEmpty()) "使用【${card.name}】当【${asName}】" else "使用【${card.name}】"
                            Btn(label, BtnStyle.OK, tag = "btn-use") { submit(Action.PlayCard(selected, emptyList(), asName)) }
                        }
                    } else {
                        targetOpts.forEach { (tids, asName) ->
                            val label = when {
                                tids.size >= 2 -> "→ ${state.players.getOrNull(tids[0])?.name ?: "?"} 对 ${state.players.getOrNull(tids[1])?.name ?: "?"} 出【杀】"
                                asName.isNotEmpty() -> "→ ${state.players.getOrNull(tids[0])?.name ?: "?"}（当【${asName}】）"
                                else -> "→ ${state.players.getOrNull(tids[0])?.name ?: "?"}"
                            }
                            Btn(label, BtnStyle.TARGET, tag = "btn-target") {
                                submit(Action.PlayCard(selected, tids, asName))
                            }
                        }
                    }
                    if (recast) {
                        Btn("重铸【${card.name}】（弃置并摸一张）", BtnStyle.OK, tag = "btn-recast") {
                            submit(Action.Recast(selected))
                        }
                    }
                    Btn("取消", BtnStyle.GHOST, tag = "btn-cancel") { onCancel() }
                } else {
                    Text("出牌阶段：点手牌→再点目标", color = Dim, fontSize = 12.sp)
                }
                req.skills.forEach { s ->
                    Btn("发动【${s.label}】", BtnStyle.OK, tag = "btn-skill") { submit(Action.UseSkill(s.id)) }
                }
                Btn("结束出牌", BtnStyle.PRIMARY, tag = "btn-end") { submit(Action.EndPlay) }
            }

            is RespondRequest -> {
                val card = selected?.let { id -> me.hand.firstOrNull { it.uid == id } }
                val opt = selected?.let { id -> req.actions.firstOrNull { it.kind == RespondKind.CARD && it.cardId == id } }
                Text(
                    req.reason + if (req.need.isNotEmpty()) "（需要【${req.need}】）" else "",
                    color = Dim, fontSize = 12.sp,
                )
                if (card != null && opt != null) {
                    val label = if (opt.asName.isNotEmpty()) "打出【${card.name}】当【${opt.asName}】" else "打出【${card.name}】"
                    Btn(label, BtnStyle.OK, tag = "btn-use") { submit(Action.RespondCard(card.uid, opt.asName)) }
                }
                if (req.actions.any { it.kind == RespondKind.BAGUA }) {
                    Btn("发动【八卦阵】判定", BtnStyle.GHOST, tag = "btn-bagua") { submit(Action.Bagua) }
                }
                Btn("放弃", BtnStyle.GHOST, tag = "btn-pass") { submit(Action.Pass) }
            }

            is DiscardRequest -> {
                Text("手牌上限 ${me.hp} · 请弃 ${req.count} 张（已选 $multiCount）", color = Dim, fontSize = 12.sp)
            }

            is PickRequest -> {
                Text(req.prompt, color = Dim, fontSize = 12.sp)
                req.options.forEach { o ->
                    Btn(o.label, BtnStyle.TARGET, tag = "btn-pick") { submit(Action.Pick(o.id)) }
                }
            }
        }
    }
}

@Composable
private fun ResultOverlay(state: GameState, onRestart: () -> Unit, onHome: () -> Unit) {
    val win = state.winner == "lord"
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD1080B0E))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 290.dp, max = 330.dp)
                .background(Panel, RoundedCornerShape(14.dp))
                .border(1.dp, Line, RoundedCornerShape(14.dp))
                .padding(horizontal = 30.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(if (win) "胜利" else "失败", color = if (win) Gold else Red, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(state.winnerText, color = TextMain, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            Text("种子 ${state.seed} · 共 ${state.turn} 个回合", color = Dim, fontSize = 11.sp)
            Spacer(Modifier.height(12.dp))
            // 终局身份公开：每个人是什么身份、什么武将、是否存活
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF10151A), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                state.players.forEach { p ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (p.id == 0) "你" else p.name,
                            color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.width(56.dp),
                        )
                        Text(
                            p.role.label,
                            color = roleColor(p.role), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(44.dp),
                        )
                        Text(
                            "${p.general.label}·${p.general.skill}" + if (p.general.skill2.isNotEmpty()) "/${p.general.skill2}" else "",
                            color = Color(0xFFB9C4CD), fontSize = 11.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (p.alive) "存活" else "阵亡",
                            color = if (p.alive) Green else Dim, fontSize = 11.sp,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Btn("再来一局", BtnStyle.PRIMARY, tag = "btn-restart", onClick = onRestart)
            Spacer(Modifier.height(8.dp))
            Btn("返回首页", BtnStyle.GHOST, tag = "btn-home", onClick = onHome)
        }
    }
}

private fun roleColor(role: Role): Color = when (role) {
    Role.LORD -> Gold
    Role.LOYAL -> Green
    Role.REBEL -> Red
    Role.SPY -> Color(0xFFC58BE8)
}

private fun hpText(hp: Int, maxHp: Int): String =
    "❤".repeat(hp.coerceAtLeast(0)) + "·".repeat((maxHp - hp).coerceAtLeast(0))