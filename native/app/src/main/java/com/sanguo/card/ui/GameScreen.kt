package com.sanguo.card.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import com.sanguo.card.core.General
import com.sanguo.card.core.META
import com.sanguo.card.core.PlayOption
import com.sanguo.card.core.PlayRequest
import com.sanguo.card.core.PlayerView
import com.sanguo.card.core.Slot
import com.sanguo.card.core.cardDesc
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
            stats = vm.stats.collectAsState().value,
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

    val soundOn by vm.soundOn.collectAsState()
    val musicOn by vm.musicOn.collectAsState()
    val stats by vm.stats.collectAsState()
    val guide by vm.guideNeeded.collectAsState()
    val pace by vm.pace.collectAsState()
    val paused by vm.paused.collectAsState()

    // 每个新请求重置选择状态
    var selected by remember(prompt?.seq) { mutableStateOf<Int?>(null) }
    var multi by remember(prompt?.seq) { mutableStateOf<Set<Int>>(emptySet()) }
    var skillDetail by remember { mutableStateOf<PlayerView?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showBattleLog by remember { mutableStateOf(false) }

    val selectedCard = selected?.let { id -> me?.hand?.firstOrNull { it.uid == id } }
    // 需要选多个目标的牌（铁索连环最多 2 人、方天画戟最多 3 人）：选中后点座位可多选
    val multiOptions: List<PlayOption> = if (req is PlayRequest && selected != null && selectedCard?.name != "借刀杀人") {
        req.actions.filter { it.cardId == selected && !it.recast && it.targets.size >= 2 && it.targets.distinct().size == it.targets.size }
    } else emptyList()
    val multiMode = multiOptions.isNotEmpty()
    var pickedSeats by remember(prompt?.seq, selected) { mutableStateOf(listOf<Int>()) }

    // 出牌阶段选中手牌后，可直接点击座位卡选择目标（单目标类牌；转化的杀优先用普通用法）
    val targetOptions: Map<Int, PlayOption> = when {
        req !is PlayRequest || selected == null -> emptyMap()
        multiMode -> {
            val singles = req.actions.filter { it.cardId == selected && !it.recast && it.targets.size == 1 }
            val ids = (multiOptions + singles).flatMap { it.targets }.distinct()
            ids.associateWith { id -> singles.firstOrNull { it.targets[0] == id } ?: multiOptions.first { id in it.targets } }
        }
        else -> req.actions
            .filter { it.cardId == selected && !it.recast && it.targets.size == 1 }
            .groupBy { it.targets[0] }
            .mapValues { (_, list) -> list.firstOrNull { it.asName.isEmpty() } ?: list.first() }
    }

    // 选中手牌后，给不能选的座位标出原因（距离 / 范围 / 无手牌等）
    val selectedAsName = targetOptions.values.firstOrNull()?.asName ?: ""
    val blockedHints: Map<Int, String> = if (req is PlayRequest && selectedCard != null && targetOptions.isNotEmpty() && !multiMode && me != null) {
        val eff = when {
            selectedCard.name == "杀" || selectedCard.name == "火杀" || selectedCard.name == "雷杀" -> "杀"
            else -> selectedAsName.ifEmpty { selectedCard.name }
        }
        val hintMap = mutableMapOf<Int, String>()
        val range = attackRangeOf(me)
        for (p in state.players.drop(1)) {
            if (!p.alive || targetOptions.containsKey(p.id)) continue
            val h = when {
                eff == "杀" -> {
                    val d = distanceOf(me, p, state.players)
                    when {
                        p.general == General.ZHUGE_LIANG && p.hand.isEmpty() -> "空城（无手牌）"
                        d <= range -> null
                        else -> "距离 $d · 范围 $range"
                    }
                }
                eff == "决斗" -> if (p.general == General.ZHUGE_LIANG && p.hand.isEmpty()) "空城（无手牌）" else null
                eff == "顺手牵羊" -> {
                    val d = distanceOf(me, p, state.players)
                    when {
                        p.hand.isEmpty() && p.equips.values.all { it == null } -> "没有牌"
                        d > 1 -> "距离 $d · 需≤1"
                        else -> null
                    }
                }
                eff == "火攻" -> if (p.hand.isEmpty()) "无手牌" else null
                eff == "乐不思蜀" -> if (p.judgeZone.any { it.name == "乐不思蜀" }) "判定区已有" else null
                eff == "兵粮寸断" -> {
                    val d = distanceOf(me, p, state.players)
                    when {
                        p.judgeZone.any { it.name == "兵粮寸断" } -> "判定区已有"
                        d > 1 -> "距离 $d · 需≤1"
                        else -> null
                    }
                }
                else -> null
            }
            if (h != null) hintMap[p.id] = h
        }
        hintMap
    } else emptyMap()

    val allowed: Set<Int> = when (req) {
        is PlayRequest -> req.actions.map { it.cardId }.toSet()
        is RespondRequest -> req.actions.filter { it.kind == RespondKind.CARD }.map { it.cardId }.toSet()
        is DiscardRequest -> req.cards.toSet()
        else -> emptySet()
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            TopBar(
                state,
                paused = paused,
                onPause = { vm.togglePause() },
                onRestart = { vm.showStart() },
                onRules = { showRules = true },
                onLog = { showBattleLog = true },
                onSettings = { showSettings = true },
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))

            if (state.players.size == 5) {
                SeatsGrid(
                    state.players, state.currentSeat, state.finished, fx,
                    targetOptions = targetOptions,
                    pickedSeats = pickedSeats.toSet(),
                    blockedHints = blockedHints,
                    onTarget = { seatId, opt ->
                        vm.sound.play("click")
                        if (multiMode) {
                            val maxPick = multiOptions.maxOf { it.targets.size }
                            pickedSeats = when {
                                seatId in pickedSeats -> pickedSeats - seatId
                                pickedSeats.size >= maxPick -> pickedSeats
                                else -> pickedSeats + seatId
                            }
                        } else {
                            vm.submit(Action.PlayCard(opt.cardId, opt.targets, opt.asName))
                        }
                    },
                    onSkill = { p -> skillDetail = p },
                )
            }

            LogBox(state.log, Modifier.weight(1f).padding(horizontal = 10.dp), onOpenAll = { showBattleLog = true })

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
                        vm.sound.play("click")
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

            if (selectedCard != null && selected != null) {
                val asUse = when {
                    req is RespondRequest -> req.need.takeIf { it.isNotEmpty() && it != selectedCard.name && it != "改判" }
                    targetOptions.isNotEmpty() && selectedAsName.isNotEmpty() && selectedAsName != selectedCard.name -> selectedAsName
                    else -> null
                }
                SelectedCardInfo(card = selectedCard, asUse = asUse)
            }

            if (guide && !state.finished) {
                GuideBanner(onDismiss = { vm.dismissGuide() })
            }

            ActionBar(
                state = state,
                req = req,
                selected = selected,
                pickedSeats = pickedSeats,
                multiCount = multi.size,
                submit = { action -> vm.submit(action) },
                onCancel = { selected = null },
            )
        }

        // 出牌横幅：谁对谁用了什么
        Banner(fx)

        // 暂停提示：醒目的悬浮条
        if (paused && !state.finished) {
            Box(
                Modifier.fillMaxSize().padding(top = 110.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xF2262F36))
                        .border(1.5.dp, Gold, RoundedCornerShape(16.dp))
                        .clickable { vm.setPaused(false) }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("已暂停 · 点此继续", color = Gold, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        skillDetail?.let { p -> SkillDialog(p) { skillDetail = null } }

        if (showBattleLog) BattleLogDialog(state.log) { showBattleLog = false }

        if (showSettings) {
            SettingsDialog(
                soundOn = soundOn, musicOn = musicOn, stats = stats, pace = pace,
                onSound = { vm.setSound(it) },
                onMusic = { vm.setMusic(it) },
                onPace = { vm.setPace(it) },
                onResetStats = { vm.resetStats() },
                onClose = { showSettings = false },
            )
        }

        if (state.finished) {
            ResultOverlay(state, onRestart = { vm.newGame() }, onHome = { vm.showStart() })
        }
    }
}

@Composable
private fun Banner(fx: Fx) {
    var visible by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("card") }
    LaunchedEffect(fx.seq) {
        if (fx.seq > 0 && fx.kind in setOf("attack", "card", "judge", "win", "lose")) {
            text = fx.text
            kind = fx.kind
            visible = true
            delay(1600)
            visible = false
        }
    }
    val accent = when (kind) {
        "attack", "lose" -> Color(0xFFFF6B5A)
        "judge" -> Color(0xFFC9A2F5)
        "win" -> Color(0xFF6FDDA0)
        else -> Gold
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(140)) + scaleIn(tween(200), initialScale = 0.82f) + slideInVertically(tween(200)) { -it },
            exit = fadeOut(tween(320)) + slideOutVertically(tween(320)) { -it },
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xF21A2128))
                    .border(2.dp, accent, RoundedCornerShape(20.dp))
                    .padding(horizontal = 22.dp, vertical = 12.dp),
            ) {
                Text(text, color = accent, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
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
private fun TopBar(
    state: GameState, paused: Boolean, onPause: () -> Unit,
    onRestart: () -> Unit, onRules: () -> Unit, onLog: () -> Unit, onSettings: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("牌堆 ${state.deckCount} · 弃牌 ${state.discardCount}", color = Dim, fontSize = 11.sp, softWrap = false)
        Spacer(Modifier.weight(1f))
        Text("回合 ${max(1, state.turn)}", color = Dim, fontSize = 11.sp, softWrap = false)
        Spacer(Modifier.width(6.dp))
        TopAction(if (paused) "继续" else "暂停", onPause, highlighted = paused)
        TopAction("规则", onRules)
        TopAction("战报", onLog, highlighted = true)
        TopAction("设置", onSettings)
        TopAction("首页", onRestart)
    }
}

@Composable
private fun TopAction(label: String, onClick: () -> Unit, highlighted: Boolean = false) {
    val shape = RoundedCornerShape(6.dp)
    Text(
        label, color = if (highlighted) Color(0xFF1A1408) else Gold.copy(alpha = 0.85f), fontSize = 12.sp, softWrap = false,
        fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .then(if (highlighted) Modifier.background(Gold, shape) else Modifier)
            .clickable { onClick() }
            .padding(horizontal = if (highlighted) 7.dp else 4.dp, vertical = 4.dp)
    )
}

@Composable
private fun SeatsGrid(
    players: List<PlayerView>, currentSeat: Int, finished: Boolean, fx: Fx,
    targetOptions: Map<Int, PlayOption>, pickedSeats: Set<Int>, blockedHints: Map<Int, String>,
    onTarget: (Int, PlayOption) -> Unit, onSkill: (PlayerView) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        players.drop(1).chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { p ->
                    val opt = if (targetOptions.isNotEmpty()) targetOptions[p.id] else null
                    SeatCard(
                        p,
                        active = p.seat == currentSeat && !finished,
                        fx = fx,
                        targetable = opt != null,
                        picked = p.id in pickedSeats,
                        blockedHint = if (opt == null) blockedHints[p.id] else null,
                        onTarget = { if (opt != null) onTarget(p.id, opt) },
                        onSkill = { onSkill(p) },
                        modifier = Modifier.weight(1f).testTag("seat-${p.id}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun SeatCard(
    p: PlayerView, active: Boolean, fx: Fx, targetable: Boolean, picked: Boolean = false, blockedHint: String? = null,
    onTarget: () -> Unit, onSkill: () -> Unit, modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    val borderColor = when {
        picked -> Gold
        targetable -> Color(0xFF7FD6A8)
        active -> Gold
        else -> Line
    }
    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .alpha(if (p.alive) 1f else 0.42f)
                .background(if (picked) Color(0xFF3A3220) else if (targetable) Color(0xFF233830) else Panel, shape)
                .border(if (picked) 2.dp else if (active || targetable) 1.5.dp else 1.dp, borderColor, shape)
                .then(if (targetable) Modifier.clickable { onTarget() } else Modifier)
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AvatarBadge(p.general, 24)
                Spacer(Modifier.width(5.dp))
                Text(p.name, color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(4.dp))
                SkillChip(p.general.skill, onSkill)
                if (p.general.skill2.isNotEmpty()) {
                    Spacer(Modifier.width(3.dp))
                    SkillChip(p.general.skill2, onSkill)
                }
            }
            Text(if (p.revealed) p.role.label else "未知", color = if (targetable) Color(0xFF9FE8C0) else Gold, fontSize = 10.sp)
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
        if (targetable) {
            Box(
                Modifier.padding(top = 4.dp)
                    .background(if (picked) Gold else Color(0xFF2F6B52), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(if (picked) "已选为目标" else "点此作为目标", color = if (picked) Color(0xFF10151A) else Color(0xFFD8FFE9), fontSize = 9.sp, fontWeight = if (picked) FontWeight.Bold else FontWeight.Normal)
            }
        } else if (blockedHint != null) {
            Box(
                Modifier.padding(top = 4.dp)
                    .background(Color(0xFF3A2A2A), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(blockedHint, color = Color(0xFFE0A08F), fontSize = 9.sp)
            }
        }
        }
        Box(modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 6.dp)) { FloatText(fx, p.id) }
    }
}

/** 武将头像徽章：按武将决定配色的圆形印记，省去大图资源同时每个武将一眼可辨 */
@Composable
private fun AvatarBadge(g: com.sanguo.card.core.General, size: Int = 28) {
    val palette = listOf(
        Color(0xFF8C2F2F), Color(0xFF2F5D8C), Color(0xFF3F6E4A), Color(0xFF7A4E9E),
        Color(0xFF9A6B2F), Color(0xFF2F6F73), Color(0xFF8C3F5D), Color(0xFF5B5F8C),
        Color(0xFF6E5A2F), Color(0xFF3F7A6E), Color(0xFF7A3F3F), Color(0xFF4E5A7A), Color(0xFF6B4E3F),
    )
    val bg = palette[g.ordinal % palette.size]
    Box(
        modifier = Modifier
            .width(size.dp).height(size.dp)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(bg.copy(alpha = 0.95f), bg.copy(alpha = 0.55f))))
            .border(1.dp, Gold.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            when (g.label) { "夏侯惇" -> "惇"; "诸葛亮" -> "亮"; "司马懿" -> "懿"; "黄月英" -> "月"; else -> g.label.take(1) },
            color = Color(0xFFF7F1E3), fontSize = (size * 0.48f).sp, fontWeight = FontWeight.Bold,
        )
    }
}

/** 选中手牌后的效果说明条：直接看牌效，不用翻规则页 */
@Composable
private fun SelectedCardInfo(card: Card, asUse: String?) {
    val desc = if (asUse != null) "作为【$asUse】使用：${cardDesc(asUse)}" else cardDesc(card.name)
    if (desc.isEmpty()) return
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp)
            .background(Color(0xFF1B242C), RoundedCornerShape(8.dp))
            .border(1.dp, Line, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        val title = if (asUse != null) "【${card.name}】→ 当【$asUse】" else "【${card.name}】${suitRank(card)}"
        Text(title, color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(desc, color = Color(0xFFC6D0D9), fontSize = 11.sp, lineHeight = 16.sp)
    }
}

private fun distanceOf(me: PlayerView, other: PlayerView, players: List<PlayerView>): Int {
    val alive = players.filter { it.alive }.sortedBy { it.seat }
    if (alive.size < 2) return 99
    val ia = alive.indexOfFirst { it.id == me.id }
    val ib = alive.indexOfFirst { it.id == other.id }
    if (ia < 0 || ib < 0) return 99
    val d = kotlin.math.abs(ia - ib)
    var r = minOf(d, alive.size - d)
    if (me.equips[Slot.MINUS_HORSE] != null) r -= 1
    if (other.equips[Slot.PLUS_HORSE] != null) r += 1
    if (me.general == General.MACHAO) r -= 1
    return maxOf(1, r)
}

private fun attackRangeOf(me: PlayerView): Int {
    val w = me.equips[Slot.WEAPON] ?: return 1
    return META[w.name]?.range ?: 1
}

/** 首局新手提示条：不挡住操作，点「知道了」后不再出现 */
@Composable
private fun GuideBanner(onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
            .background(Color(0xFF243240), RoundedCornerShape(8.dp))
            .border(1.dp, Gold.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "新手提示：你固定是主公。点手牌 → 点发绿光的座位卡即可出牌，底部按钮也能选目标；响应时点牌再按「打出」。",
            color = Color(0xFFE9DDB8), fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "知道了", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("btn-guide").clickable { onDismiss() }.padding(4.dp),
        )
    }
}

/** 完整战报：查看本局全部日志（最多保留最近 400 条） */
@Composable
private fun BattleLogDialog(log: List<String>, onClose: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xCC080B0E))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 300.dp, max = 350.dp)
                .heightIn(max = 560.dp)
                .background(Panel, RoundedCornerShape(14.dp))
                .border(1.dp, Line, RoundedCornerShape(14.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text("本局战报", color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (log.isEmpty()) Text("暂无记录", color = Dim, fontSize = 12.sp)
                log.forEach { line ->
                    val (color, bold) = logStyle(line)
                    if (line.startsWith("──")) {
                        Text(line, color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    } else {
                        Text(line, color = color, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Btn("关闭", BtnStyle.PRIMARY, tag = "btn-log-close", onClick = onClose)
        }
    }
}

/** 设置：音效 / 音乐开关 + 战绩查看与清空 */
@Composable
private fun SettingsDialog(
    soundOn: Boolean, musicOn: Boolean, stats: GameStats, pace: Pace,
    onSound: (Boolean) -> Unit, onMusic: (Boolean) -> Unit, onPace: (Pace) -> Unit,
    onResetStats: () -> Unit, onClose: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xCC080B0E))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 280.dp, max = 320.dp)
                .background(Panel, RoundedCornerShape(14.dp))
                .border(1.dp, Line, RoundedCornerShape(14.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Text("设置", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("音效", color = TextMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
                ToggleButton("音效", on = soundOn, tag = "toggle-sound", onToggle = onSound)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("背景音乐", color = TextMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
                ToggleButton("音乐", on = musicOn, tag = "toggle-music", onToggle = onMusic)
            }
            Spacer(Modifier.height(12.dp))
            Text("出牌节奏（AI 每步停顿）", color = TextMain, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pace.entries.forEach { p ->
                    val on = p == pace
                    Box(
                        modifier = Modifier
                            .weight(1f).height(34.dp)
                            .testTag("pace-${p.name}")
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (on) Gold else Color(0xFF2B343C))
                            .border(1.dp, if (on) Gold else Line, RoundedCornerShape(9.dp))
                            .clickable { onPace(p) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(p.label, color = if (on) Color(0xFF10151A) else TextMain, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "战绩：已对战 ${stats.total} 局 · 胜 ${stats.wins} 局（${stats.winRate}%）",
                color = Dim, fontSize = 12.sp,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("清空战绩", BtnStyle.TARGET, tag = "btn-reset-stats", onClick = onResetStats)
                Btn("关闭", BtnStyle.PRIMARY, tag = "btn-settings-close", onClick = onClose)
            }
        }
    }
}

@Composable
private fun ToggleButton(label: String, on: Boolean, tag: String, onToggle: (Boolean) -> Unit) {
    Box(
        modifier = Modifier
            .testTag(tag)
            .clip(RoundedCornerShape(14.dp))
            .background(if (on) Green else Color(0xFF3A444D))
            .clickable { onToggle(!on) }
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Text(if (on) "已开" else "已关", color = if (on) Color(0xFF0D1A14) else TextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SkillChip(name: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(Color(0xFF3A3324), RoundedCornerShape(4.dp))
            .clickable { onClick() }
            .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Text(name, color = Gold, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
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
private fun LogBox(log: List<String>, modifier: Modifier = Modifier, onOpenAll: () -> Unit = {}) {
    val listState = rememberLazyListState()
    val shown = remember(log) { log.takeLast(80) }
    LaunchedEffect(shown.size, shown.lastOrNull()) {
        if (shown.isNotEmpty()) listState.scrollToItem(shown.size - 1)
    }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF0E1318), shape)
            .border(1.dp, Line, shape),
    ) {
        // 战报标题栏：一眼看到，点右侧可展开完整战报
        Row(
            modifier = Modifier.fillMaxWidth()
                .background(Color(0xFF1A222A), RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("实时战报", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            Text("第 ${max(1, log.size)} 条", color = Dim, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "查看全部 ›", color = Gold.copy(alpha = 0.9f), fontSize = 11.sp,
                modifier = Modifier.clickable { onOpenAll() }.padding(horizontal = 2.dp, vertical = 2.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))

        // 最新动态：本局刚发生的事，大字置顶常驻，不会错过
        val latest = shown.lastOrNull { !it.startsWith("──") } ?: shown.lastOrNull()
        if (latest != null) {
            val (lc, lb) = logStyle(latest)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
                    .background(lc.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                    .border(1.dp, lc.copy(alpha = 0.55f), RoundedCornerShape(8.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(5.dp).height(38.dp).background(lc, RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                    Text("最新动态", color = lc.copy(alpha = 0.9f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(
                        latest, color = Color(0xFFFFFFFF), fontSize = 16.sp,
                        fontWeight = if (lb || lc != Color(0xFFB9C4CD)) FontWeight.Bold else FontWeight.SemiBold,
                        lineHeight = 22.sp,
                    )
                }
                Spacer(Modifier.width(6.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line.copy(alpha = 0.6f)))

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            itemsIndexed(shown) { idx, line ->
                val isLast = idx == shown.lastIndex
                val (color, bold) = logStyle(line)
                if (line.startsWith("──")) {
                    Text(
                        line, color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    )
                } else {
                    val strong = bold || color != Color(0xFFB9C4CD)
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .then(if (isLast) Modifier.background(Color(0xFF1F2A33), RoundedCornerShape(4.dp)) else Modifier)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            Modifier.padding(top = 3.dp).width(3.dp).height(16.dp)
                                .background(if (strong) color else Color.Transparent, RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            line,
                            color = if (isLast) Color(0xFFFFFFFF) else color,
                            fontSize = if (isLast) 14.sp else 13.sp,
                            fontWeight = if (isLast || strong) FontWeight.Bold else FontWeight.Normal,
                            lineHeight = 20.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/** 战报行按内容着色：伤害/阵亡红、回复/摸牌绿、技能与出牌金、判定紫 */
private fun logStyle(line: String): Pair<Color, Boolean> {
    if (line.startsWith("牌局开始") || line.startsWith("你是") || line.startsWith("消灭") || line.startsWith("对局结束") && line.contains("获胜") && false) {
        return Color(0xFFB9C4CD) to false
    }
    return when {
        line.contains("阵亡") || line.contains("濒死") || line.contains("失败") ->
            Color(0xFFFF7A6B) to true
        line.contains("受到") || line.contains("伤害") || line.contains("失去") || line.contains("弃置所有") || line.contains("弃置") ->
            Color(0xFFFF8F80) to true
        line.contains("回复") || line.contains("脱离濒死") || line.contains("摸") || line.contains("获得") || line.contains("救") ->
            Color(0xFF7FD6A8) to false
        line.contains("发动【") || line.contains("使用【") || line.contains("打出【") || line.contains("装备【") || line.contains("重铸") || line.contains("已使用【") ->
            Color(0xFFF0E0B0) to true
        line.contains("判定") || line.contains("改判") || line.contains("生效") || line.contains("失效") || line.contains("抵消") || line.contains("传导") ->
            Color(0xFFCBA8F2) to false
        else -> Color(0xFFB9C4CD) to false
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
        AvatarBadge(me.general, 26)
        Spacer(Modifier.width(6.dp))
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
    val lift by animateDpAsState(if (selected) (-10).dp else 0.dp, label = "lift")
    val isSelected = selected
    Box(
        modifier = Modifier
            .offset(y = lift)
            .width(62.dp)
            .height(88.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .shadow(if (isSelected) 8.dp else 2.dp, shape)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFFF5EFE2), Color(0xFFDED3BB))))
            .border(if (isSelected) 2.dp else 1.dp, if (isSelected) Gold else Color(0xFFB8A98A), shape)
            .semantics { this.selected = isSelected }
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
    pickedSeats: List<Int>,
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
                    val multiOpts = opts.filter { it.targets.size >= 2 && it.targets.distinct().size == it.targets.size && card.name != "借刀杀人" }
                    if (multiOpts.isNotEmpty()) {
                        // 多目标选择：铁索连环（1~2 人）/ 方天画戟（最后一张杀，至多 3 人）
                        val maxPick = multiOpts.maxOf { it.targets.size }
                        val match = if (pickedSeats.isNotEmpty()) {
                            opts.firstOrNull { it.targets.size == pickedSeats.size && it.targets.toSet() == pickedSeats.toSet() }
                        } else null
                        if (match != null) {
                            val names = pickedSeats.mapNotNull { state.players.getOrNull(it)?.name }.joinToString("、")
                            val label = if (card.name == "铁索连环") "使用【铁索连环】→ $names" else "对 $names 出【${match.asName.ifEmpty { card.name }}】"
                            Btn(label, BtnStyle.TARGET, tag = "btn-target") { submit(Action.PlayCard(selected, match.targets, match.asName)) }
                        }
                        if (pickedSeats.size < maxPick) {
                            Text(
                                if (pickedSeats.isEmpty()) "点发绿光的座位卡选择目标（最多 $maxPick 人）"
                                else "已选 ${pickedSeats.size}/$maxPick：点上方按钮直接使用，或再点一名座位一起结算",
                                color = Dim, fontSize = 12.sp,
                            )
                        }
                        Btn("取消", BtnStyle.GHOST, tag = "btn-cancel") { onCancel() }
                    } else {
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
                    }
                } else {
                    val hint = if (selected != null && targetOpts.isNotEmpty()) "点发绿光的座位卡，或点下方按钮选择目标" else "出牌阶段：点手牌→再点目标"
                    Text(hint, color = Dim, fontSize = 12.sp)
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
                    val label = when {
                        req.need == "雌雄双股剑" -> "弃置【${card.name}】"
                        req.need == "杀" && req.trickCard == "青龙偃月刀" ->
                            if (opt.asName.isNotEmpty()) "使用【${card.name}】当【${opt.asName}】" else "使用【${card.name}】"
                        opt.asName.isNotEmpty() -> "打出【${card.name}】当【${opt.asName}】"
                        else -> "打出【${card.name}】"
                    }
                    Btn(label, BtnStyle.OK, tag = "btn-use") { submit(Action.RespondCard(card.uid, opt.asName)) }
                }
                if (req.actions.any { it.kind == RespondKind.SKILL }) {
                    val skillLabel = when {
                        req.need == "杀" && req.trickCard == "激将" -> "发动【激将】（蜀势力代出【杀】）"
                        req.need == "杀" -> "发动【丈八蛇矛】：两张手牌当【杀】"
                        req.need == "刚烈" -> "弃两张手牌（避免伤害）"
                        else -> "发动【${req.need}】"
                    }
                    Btn(skillLabel, BtnStyle.OK, tag = "btn-skill-confirm") { submit(Action.RespondCard(-1)) }
                }
                if (req.actions.any { it.kind == RespondKind.BAGUA }) {
                    Btn("发动【八卦阵】判定", BtnStyle.GHOST, tag = "btn-bagua") { submit(Action.Bagua) }
                }
                Btn("放弃", BtnStyle.GHOST, tag = "btn-pass") { submit(Action.Pass) }
            }

            is DiscardRequest -> {
                val t = if (req.prompt.isNotEmpty()) "${req.prompt}（已选 $multiCount）" else "手牌上限 ${me.hp} · 请弃 ${req.count} 张（已选 $multiCount）"
                Text(t, color = Dim, fontSize = 12.sp)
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