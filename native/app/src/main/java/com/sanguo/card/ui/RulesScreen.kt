package com.sanguo.card.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 玩法说明：全屏滚动页，可从首页或对局中打开 */
@Composable
fun RulesScreen(onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("玩法说明", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("返回", color = Gold, fontSize = 14.sp, modifier = Modifier.clickable { onClose() }.padding(6.dp))
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Section("一、身份与目标") {
                Bullet("主公（你）", "5 点体力，身份公开。目标：消灭所有反贼与内奸。")
                Bullet("忠臣", "暗中保护主公。主公获胜时忠臣一并获胜。")
                Bullet("反贼（两人）", "目标是杀死主公，主公阵亡即获胜。")
                Bullet("内奸", "先帮主公清掉反贼，最后再单独击败主公，才能独享胜利。")
                P("除主公外，其他玩家阵亡时才会翻开身份。留意谁在打主公、谁在救主公，是判断敌友的关键。")
                P("每局开局时，五名玩家会从 ${com.sanguo.card.core.General.entries.size} 名武将中各随机获得一名，武将决定你的体力上限和专属技能；主公额外 +1 体力上限。")
            }

            Section("二、一回合的流程") {
                Bullet("判定阶段", "处理判定区里的延时锦囊，例如【乐不思蜀】【兵粮寸断】【闪电】。")
                Bullet("摸牌阶段", "摸两张牌。")
                Bullet("出牌阶段", "任意出牌，但【杀】每回合默认只能出一次（装备【诸葛连弩】后不限）。")
                Bullet("弃牌阶段", "手牌数不能超过当前体力，超出的部分要弃掉。")
            }

            Section("三、三种牌") {
                Bullet("基本牌", "【杀】攻击一名玩家（普通杀 / 火杀 / 雷杀，后两者带火焰或雷电属性）；【闪】抵消【杀】；【桃】仅在濒死时用来回复体力；【酒】出牌阶段喝一口（每回合限一次），本回合下一张【杀】伤害 +1，濒死时也能当【桃】自救。")
                Bullet("锦囊牌", "立刻生效并进入弃牌堆。")
                Trick("决斗", "与目标轮流打出【杀】，先出不来的一方受到 1 点伤害。")
                Trick("过河拆桥", "弃置一名玩家的一张牌（手牌随机，装备可指定）。")
                Trick("顺手牵羊", "与拆桥相同，但只能对距离 1 以内的玩家使用，并把牌拿到自己手里。")
                Trick("无中生有", "摸两张牌。")
                Trick("无懈可击", "在任意锦囊牌生效前打出，抵消它的效果；别人也可以再用【无懈可击】反制，让锦囊重新生效。【五谷丰登】【铁索连环】会按目标逐个询问。")
                Trick("南蛮入侵", "所有其他玩家需打出【杀】，否则受到 1 点伤害。")
                Trick("万箭齐发", "所有其他玩家需打出【闪】，否则受到 1 点伤害。")
                Trick("桃园结义", "所有存活玩家各回复 1 点体力。")
                Trick("借刀杀人", "对装备了武器的玩家使用，并指定其攻击范围内另一名玩家：其需对该玩家使用一张【杀】，否则把武器交给你。")
                Trick("五谷丰登", "亮出等同于存活人数的牌，从使用者开始每人依次拿一张；对每名角色结算前都可以被【无懈可击】抵消。")
                Trick("火攻", "目标展示一张手牌，你弃一张同花色手牌，则对其造成 1 点火焰伤害。")
                Trick("铁索连环", "选择 1~2 名角色：横置（连环）或重置其状态（选中后可连点两名座位一次连两人）；也可重铸（弃置此牌并摸一张牌）。处于连环状态的角色受到火焰 / 雷电伤害时，伤害会传导给其他连环角色，随后全部解除连环。")
                Trick("兵粮寸断", "延时锦囊：对距离 1 以内一名角色使用，置于其判定区；其下回合判定不为梅花则跳过摸牌阶段。")
                Bullet("延时锦囊", "放在目标玩家的判定区，到其回合的判定阶段才生效。")
                Trick("乐不思蜀", "判定不为红桃则跳过出牌阶段。")
                Trick("闪电", "判定为黑桃 2~9 则受到 3 点雷电伤害（会沿【铁索连环】传导），否则移动到下家的判定区。")
                Bullet("装备牌", "放在自己面前持续生效，同类装备会被替换。")
                Trick("诸葛连弩", "武器，攻击范围 1，出【杀】不限次数。")
                Trick("青釭剑", "武器，攻击范围 2，出【杀】时无视目标的防具。")
                Trick("雌雄双股剑", "武器，攻击范围 2：出【杀】指定异性角色时，其需弃一张手牌，否则你摸一张牌。")
                Trick("寒冰剑", "武器，攻击范围 2：出【杀】造成伤害时，可防止伤害改为弃置目标两张牌。")
                Trick("古锭刀", "武器，攻击范围 2：出【杀】对没有手牌的目标伤害 +1。")
                Trick("贯石斧", "武器，攻击范围 3：出【杀】被【闪】抵消时，可弃两张手牌令此【杀】依然造成伤害。")
                Trick("青龙偃月刀", "武器，攻击范围 3：出【杀】被【闪】抵消时，可立即再对其使用一张【杀】。")
                Trick("方天画戟", "武器，攻击范围 4：使用的【杀】是最后一张手牌时，可额外选择至多两个目标。")
                Trick("麒麟弓", "武器，攻击范围 5：出【杀】造成伤害时，可弃置目标的坐骑。")
                Trick("丈八蛇矛", "武器，攻击范围 3：可将两张手牌当【杀】使用或打出。出牌阶段点「发动【丈八蛇矛】」选两张牌再选目标；需要打出【杀】时也会出现对应按钮。")
                Trick("朱雀羽扇", "武器，攻击范围 4：可将普通【杀】当【火杀】使用。")
                Trick("八卦阵", "防具，需要出【闪】时可先判定，红色即视为打出【闪】。")
                Trick("仁王盾", "防具：黑色的【杀】对你无效。")
                Trick("藤甲", "防具：普通【杀】【南蛮入侵】【万箭齐发】对你无效；你受到火焰伤害时伤害 +1。")
                Trick("白银狮子", "防具：你每次最多只受 1 点伤害；失去装备区里的【白银狮子】时回复 1 点体力。")
                Trick("的卢 / 赤兔", "+1 马让别人到你更远；-1 马让你到别人更近。")
            }

            Section("四、距离与范围") {
                P("距离按存活玩家围成的圈计算，两匹马会分别加减 1。空手攻击范围是 1，武器能增加范围。" +
                    "只有攻击范围内的玩家才能被【杀】指定为目标；【顺手牵羊】固定要求距离 1。")
            }

            Section("五、濒死与阵亡") {
                P("体力降到 0 时进入濒死，从你开始按座位顺序，每位玩家都有机会用【桃】把你救回来（自己还可以用【酒】自救）。" +
                    "每人救一点，体力回到 1 以上即脱离濒死。无人施救则阵亡，弃掉全部牌并翻开身份。")
                P("击杀反贼的玩家摸三张牌；主公误杀忠臣要弃光所有手牌和装备，所以出【杀】前先想清楚目标是谁。")
            }

            Section("六、武将技能") {
                P("点牌桌上的技能名可以随时查看技能说明。")
                com.sanguo.card.core.General.entries.forEach { g ->
                    val title = "${g.label}（${g.hp} 血）· ${g.skill}" + if (g.skill2.isNotEmpty()) " / ${g.skill2}" else ""
                    val body = g.desc + if (g.skill2.isNotEmpty()) "\n【${g.skill2}】${g.desc2}" else ""
                    Bullet(title, body)
                }
            }

            Section("七、操作提示") {
                Bullet("出牌", "点手牌 → 点目标 → 按绿色按钮。有主动技能（如黄盖的【苦肉】）时，出牌阶段会出现「发动技能」按钮。随时可按「取消」或「结束出牌」。")
                Bullet("响应", "被【杀】【决斗】或群体锦囊指定时，下方会提示需要什么牌，点牌后按「打出」，或按「放弃」。手里有【无懈可击】时，任何锦囊生效前都会询问你是否抵消。")
                Bullet("弃牌", "手牌超过体力时，点选要弃的牌，选够数量自动弃掉。")
                Bullet("转化与重铸", "有转化技能时（如关羽【武圣】、赵云【龙胆】、朱雀羽扇），选牌后会出现「使用【X】当【杀】/【火杀】」按钮；【铁索连环】选中后可点「重铸」弃掉并摸一张。借刀杀人选中后会列出「谁对谁出杀」的选项。")
                Bullet("多选目标", "【铁索连环】选中后依次点 1~2 个座位，再点「连 X」确认；装备【方天画戟】且【杀】是最后一张手牌时，可依次点 2~3 个座位同时出杀。再点已选座位可取消它。")
                Bullet("武器确认", "装备【贯石斧】【麒麟弓】【寒冰剑】触发时，下方会出现「发动【武器】」按钮，点它确认效果，或点「放弃」保持原效果。")
                Bullet("新武将操作", "张辽【突袭】在摸牌阶段弹出按钮，点「发动【突袭】」后逐个选目标偷牌，可点「不再选择」提前结束；甄姬【洛神】黑色判定后点「发动【洛神】」继续、点「放弃」收手；诸葛亮【观星】逐张点「放到牌堆顶 / 牌堆底」；郭嘉【遗计】每次受伤后选把两张牌交给谁；刘备【仁德】点「发动【仁德】」选目标后逐张点手牌送出，再点「完成」；夏侯惇【刚烈】判定成功后伤害来源选「弃两张手牌」或「放弃」吃伤害。")
                Bullet("座位选目标", "出牌阶段选中手牌后，可攻击的座位卡会发绿光并显示「点此作为目标」，直接点座位卡即可出牌，也可以点下方按钮选择目标。")
                Bullet("战报与设置", "顶栏「战报」可查看本局完整日志；「设置」里可以开关音效和背景音乐、查看或清空本地战绩；「首页」返回主菜单（自动存档保留进度）。")
                Bullet("重开与存档", "首页「开始对局 / 继续上局」自动读档；对局中直接退出也没关系，下次打开可从首页「继续上局」恢复。")
                Bullet("难度选择", "首页可在简单 / 普通 / 困难之间切换 AI 难度：简单凭直觉出牌、不会用【无懈可击】；普通会按公开行为推断身份；困难推断更敏锐、出牌更狠。难度随存档一起保存。")
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Text(title, color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    content()
    Spacer(Modifier.height(18.dp))
}

@Composable
private fun Bullet(name: String, desc: String) {
    Row(modifier = Modifier.padding(vertical = 4.dp)) {
        Text("• ", color = Dim, fontSize = 13.sp)
        Column {
            Text(name, color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, color = Color(0xFFB9C4CD), fontSize = 13.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
private fun Trick(name: String, desc: String) {
    Row(modifier = Modifier.padding(start = 14.dp, top = 2.dp, bottom = 2.dp)) {
        Text("【$name】", color = Color(0xFFE8D9B0), fontSize = 13.sp)
        Spacer(Modifier.padding(start = 4.dp))
        Text(desc, color = Color(0xFFB9C4CD), fontSize = 13.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun P(text: String) {
    Text(text, color = Color(0xFFB9C4CD), fontSize = 13.sp, lineHeight = 21.sp, modifier = Modifier.padding(vertical = 4.dp))
}
