# 三国卡牌 · 单机离线版（v0.8.1）

三国题材身份局卡牌对战，5 人局（1 主公 / 1 忠臣 / 2 反贼 / 1 内奸），你坐主公位，四名 AI 陪打。
全部逻辑跑在本地，无网络请求、无账号、无后端。

引擎已通过全 AI 对局一致性校验（原生 100 局 + JS 200 局：牌数守恒、血量边界、无死循环）。

两个可安装版本：

| 版本 | 产物 | 技术 |
|---|---|---|
| **原生版 v0.8.1（推荐）** | `dist-apk/sanguo-card-native-v0.8.1.apk` | Kotlin + Jetpack Compose，不依赖 WebView |
| WebView 版 v0.1.0 | `dist-apk/sanguo-card-v0.1.0.apk`（77 KB） | 单文件 HTML 套 WebView 壳 |
| 原生版 v0.8.0（旧） | `dist-apk/sanguo-card-native-v0.8.0.apk` | v0.8.1 可直接覆盖安装 |
| 原生版 v0.4.1（旧） | `dist-apk/sanguo-card-native-v0.4.1.apk`（6.2 MB） | v0.5.0 可直接覆盖安装 |
| 原生版 v0.4.0（旧） | `dist-apk/sanguo-card-native-v0.4.0.apk`（6.2 MB） | v0.4.1 可直接覆盖安装 |
| 原生版 v0.3.0（旧） | `dist-apk/sanguo-card-native-v0.3.0.apk`（6.2 MB） | 同上 |
| 原生版 v0.2.0（旧） | `dist-apk/sanguo-card-native-v0.2.0.apk`（5.8 MB） | 同上 |

两版包名相同（`com.sanguo.card`）但签名不同：**装原生版前先卸载旧的 WebView 版**，否则会报「应用未安装」。

---

## 〇、原生版（native/）

`native/` 是一个标准 Gradle 工程：Kotlin 规则引擎 + Jetpack Compose 界面，没有 WebView、没有 JS 运行时。

```
native/
  app/src/main/java/com/sanguo/card/
    core/Cards.kt       牌堆（154 张标准牌池：杀/火杀/雷杀/酒/兵粮寸断/藤甲/白银狮子/仁王盾/9 把武器）、mulberry32、洗牌
    core/General.kt     13 名武将（含双技能）与技能、时机枚举 Timing、三档难度 Difficulty
    core/Protocol.kt    请求 Request 与动作 Action 的密封类（含技能选项 UseSkill）
    core/Engine.kt      规则内核：suspend 函数，ask() 是挂起点，fire() 是时机总线
    core/HumanAgent.kt  真人玩家：CompletableDeferred 等界面提交
    core/Replay.kt     动作记录 / 回放（ReplayingAgent）与存档编解码（SaveCodec）
    ai/Ai.kt            打分 AI：身份概率推断 + 分难度策略
    ui/StartScreen.kt  首页：标题、游戏介绍、难度选择、战绩、开始 / 继续 / 玩法说明
    ui/RulesScreen.kt   玩法说明：身份、流程、牌表、距离、濒死、操作
    ui/GameScreen.kt    牌桌：头像徽章座位卡（可点击选目标）、战报、设置、手牌、动作栏、出牌横幅、伤害飘字、新手提示、结算弹层
    ui/GameViewModel.kt 开局、继续、自动存档、音效/音乐开关、本地战绩、新手提示状态
    ui/SoundFx.kt       SoundPool 短音（含点牌音）+ MediaPlayer 循环背景音乐（res/raw）
  app/src/test/         引擎回归 + Robolectric 界面/流程测试
  gradlew               自带 Gradle 包装器
```

构建（需要 JDK 17、Android SDK platform-34 与 build-tools 34.0.0）：

```bash
cd native
JAVA_HOME=~/jdk/jdk-17.0.21.1+2 ANDROID_HOME=~/android-sdk ./gradlew assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

签名信息不写进仓库：本地构建时 `build.gradle.kts` 会读取被 gitignore 的 `native/local-signing.properties`（`storeFile / storePassword / keyAlias / keyPassword`）；也可以改用环境变量 `SANGUO_KEYSTORE`、`SANGUO_KEYSTORE_PASSWORD`、`SANGUO_KEY_ALIAS`、`SANGUO_KEY_PASSWORD`。升级版本沿用同一份 keystore 即可覆盖安装。

测试：

```bash
./gradlew testDebugUnitTest
# EngineSimTest：100 局全 AI 对战，校验牌数守恒、血量边界、无平局
# NativeUiTest：Robolectric 启动 MainActivity，首页 → 玩法说明 → 牌桌，断言关键节点并截图
# NativeFlowTest：只点界面按钮，从首页「开始对局」一路打到结算弹层
```

### v0.8.1 修复（铁索连环 / 无懈可击询问）

- 修复：自己使用【铁索连环】等锦囊时，如果手里有【无懈可击】，引擎会先问自己「是否用无懈可击抵消」，看起来像牌用不出去；现在锦囊未被抵消时只询问其他角色，被抵消后才询问（含使用者）是否反制
- 【铁索连环】多选目标的操作更明确：选中手牌 → 点座位（金色「已选为目标」）→ 点下方「使用【铁索连环】→ 某某」按钮直接结算，或再点一名座位连两人；提示文字同步更新
- AI 学会在己方锦囊被抵消后主动用【无懈可击】反制
- 新增 Robolectric 回归测试 `TieSuoUiTest`：主公手握铁索连环 + 无懈可击，多选两名目标后应直接连环两人并回到出牌阶段

### v0.8.0 改进（标准牌池补齐，104 → 154 张）

- **基本牌扩充**：【火杀】×5（火焰伤害，藤甲 +1）、【雷杀】×9（雷电伤害）、【酒】×5（出牌阶段每回合限一次，本回合下一张【杀】伤害 +1；濒死时可当【桃】自救）；【闪】15→22、【桃】8→12
- **新延时锦囊**【兵粮寸断】×2：对距离 1 以内角色使用，判定不为梅花则跳过摸牌阶段；【无懈可击】3→7
- **三件新防具**：【藤甲】×2（普通杀/南蛮/万箭无效，火焰伤害 +1）、【仁王盾】×1（黑色【杀】无效）、【白银狮子】×1（每次最多受 1 点伤害，失去时回复 1 点体力）
- **八把标准武器**（加上原有连弩、青釭剑共 10 把）：【雌雄双股剑】（异性目标弃牌或你摸牌）、【寒冰剑】（防止伤害改为弃目标两张牌）、【古锭刀】（空手目标伤害 +1）、【贯石斧】（弃两张手牌强制命中）、【青龙偃月刀】（被闪后可再补一张【杀】）、【方天画戟】（最后一张手牌可多选至多 3 个目标）、【麒麟弓】（命中弃坐骑）、【朱雀羽扇】（普通杀当火杀）
- **规则联动**：【铁索连环】可一次连 1~2 人；【铁索连环】【五谷丰登】改为按目标逐个询问无懈可击（青釭剑仍无视所有防具；酒杀与裸衣/古锭刀/藤甲加伤可叠加）
- **界面**：多目标牌（铁索连环 / 方天画戟）选中后依次点座位多选、金色「已选为目标」提示，再点取消；武器确认（贯石斧/麒麟弓/寒冰剑）出现「发动【武器】」按钮；规则页与牌面速查全部更新
- **AI**：学会喝酒再出杀、挑选火杀打藤甲、按目标无懈五谷/铁索、判断武器是否发动；【鬼才】可改【兵粮寸断】判定
- 存档键升级为 `save_v7`（牌堆变化后旧存档不再回放）
- 仍待补齐：丈八蛇矛（两张手牌当【杀】）与标准版其余 12 名武将（v0.9）

### v0.7.4 改进（回合节奏可控）

- **暂停 / 继续**：顶栏新增「暂停」按钮，暂停后 AI 停在下一个决策点之前等你，牌桌上的受伤/出牌/结算都定格，方便看清楚；屏幕中上方出现「已暂停 · 点此继续」悬浮条，点它或顶栏「继续」恢复
- **三档出牌节奏**：设置里新增「慢 / 标准 / 快」三档（对应 AI 每步停顿 950ms / 560ms / 300ms），默认「标准」比原来的 420ms 更从容；选择本地保存
- 暂停只停 AI，轮到你自己时仍可自由选牌与出牌；新开局 / 返回首页自动解除暂停

### v0.7.3 改进（战报再强化）

- **常驻「最新动态」大字条**：战报区顶部固定展示刚发生的事件，16sp 加粗白字 + 按事件类型着色底纹与边框（伤害红、回复/摸牌绿、出牌金、判定紫），不用盯着滚动日志也能看到最新一步
- **出牌横幅升级**：顶部飘出的「谁对谁用了什么」放大到 20sp 加粗，按类型换色（攻击红、锦囊金、判定紫、胜负绿/红），带缩放弹出动画，停留 1.6 秒
- **日志正文加粗加大**：正文 12→13sp，最新一条 14sp 并带底色高亮；重要行左侧增加对应颜色的竖条标记
- 开局提示类文字（牌局开始 / 你是主公…）不再误判为绿色

### v0.7.2 改进

- **战报更醒目**：牌桌日志区增加「实时战报」标题栏与「查看全部 ›」入口；内容按类型着色——阵亡/濒死/伤害红色加粗、回复/摸牌/获得绿色、出牌/技能/装备金色、判定/改判/传导紫色、回合分隔金色居中；最新一条放大加粗并带底色高亮
- 顶栏「战报」改为金色实心按钮，一眼可见；完整战报弹层同样按类型着色
- 日志区默认显示最近 80 条（原 60 条），显示当前日志条数

### v0.7.1 改进

- **选中手牌直接看效果**：选中手牌后，手牌区下方会显示【牌名 + 花色点数 + 效果说明】信息条，不用再翻玩法说明；转化牌（如关羽红牌当【杀】）会显示「→ 当【杀】」及转化后的效果
- **不能选的目标标原因**：出牌阶段选中牌后，不可选的座位卡会显示原因标签，例如「距离 2 · 范围 1」「距离 2 · 需≤1」「无手牌」「没有牌」
- 新增 `CARD_DESC` 牌面效果速查表（覆盖全部 23 种牌），并有单元测试保证每种牌都有说明
- 修复首页版本号与说明

### v0.7.0 新增（M4：表现层与交互补完）

- **点座位选目标**：出牌阶段选中手牌后，合法目标座位卡发绿光并显示「点此作为目标」，直接点座位卡即可出牌；下方按钮列表仍保留，转化的【杀】优先按普通用法
- **武将头像徽章**：13 名武将各有配色印章式圆形头像，座位卡与己方栏一眼可辨；双技能（司马懿 反馈 / 鬼才）并排展示
- **战报**：顶栏「战报」打开本局完整日志弹层（最多最近 400 条），随时复盘
- **设置**：顶栏「设置」可开关音效、背景音乐（新增合成的古风五声音阶循环 BGM 与点牌音效），查看并清空本地战绩
- **新手提示**：首次开局显示不遮挡操作的提示条，点「知道了」后永久不再出现
- **战绩统计**：首页展示「已对战 X 局 · 胜 Y 局（胜率）」，结算自动累加并本地保存（清空数据不影响）
- 首页底部显示版本号；玩法说明新增「座位选目标」「战报与设置」条目
- 存档键沿用 `save_v6`，v0.6.0 存档可直接继续

### v0.6.0 新增（M5：扩展包 / 军争篇）

- **扩展锦囊**（牌堆 93 → 104 张）：
  - 【借刀杀人】×2：对装备武器的角色使用并指定其攻击范围内另一名角色，其需对后者使用【杀】，否则把武器交给你；界面会列出「谁对谁出杀」可选组合
  - 【五谷丰登】×2：亮出等同于存活人数的牌，从使用者开始每人依次选一张
  - 【铁索连环】×4：选一名角色横置 / 重置连环状态，也可**重铸**（弃置并摸一张）；处于连环状态的角色受到火焰 / 雷电伤害时会传导给其他连环角色，随后全部解除连环
  - 【火攻】×3：目标展示一张手牌，你弃一张同花色手牌则对其造成 1 点火焰伤害（与铁索连环联动）
- **判定改判**：司马懿升级为双技能——新增【鬼才】，任意判定（乐不思蜀 / 闪电 / 八卦阵）生效前可打出一张手牌替换判定牌；AI 会按友敌判断是否改判
- **新武将**（10 → 13 名）：
  - 吕布 4 血【无双】：使用【杀】目标需连续打出两张【闪】；使用【决斗】对手每次需打出两张【杀】
  - 许褚 4 血【裸衣】：摸牌阶段少摸一张，本回合【杀】与【决斗】伤害 +1
  - 华佗 3 血【急救】：回合外可将一张红色手牌当【桃】使用
- 界面：座位与己方栏显示「连环」标记、双技能标签可点开查看；出牌栏支持双目标与「重铸」按钮；火攻弃牌、鬼才改判、借刀出杀都复用卡牌响应交互
- 玩法说明同步更新四位新锦囊、双技能展示与操作提示
- 存档键升级为 `save_v6`，旧版本存档自动作废
- 回归测试新增：借刀 / 五谷 / 铁索 / 火攻 / 铁索传导 / 无双 / 裸衣 / 急救 / 鬼才 100 局覆盖断言

### v0.5.0 新增（M3：AI 身份推断 + 难度分级 + 转化类技能）

- **AI 身份概率推断**：每个 AI 为其他座位维护「忠臣 / 反贼 / 内奸」三项概率，先验来自剩余身份数量，再根据公开行为（打主公、救主公、对我出手等）做贝叶斯式更新；每次行动前重算，因此回放/读档后依然一致
- **内奸专属策略**：内奸先保主公、优先清反贼；只剩主公与自己时果断反水抢胜利，解决残局互相观望
- **三档难度**（首页可选，随存档保存）：
  - 简单：沿用旧敌意启发式，不用【无懈可击】，【桃】只救自己，血量宽裕时才【苦肉】
  - 普通：概率推断身份，按敌友关系打【无懈可击】、救队友
  - 困难：更积极的【无懈可击】、【桃】；对【杀】【决斗】预判目标缺【闪】的概率，优先补刀残血
- **转化类技能**（武将扩充到 10 名）：
  - 关羽 4 血【武圣】一张红色手牌当【杀】使用或打出
  - 赵云 4 血【龙胆】【杀】当【闪】、【闪】当【杀】使用或打出
  - 出牌/响应时界面会显示「使用【X】当【杀】」「打出【X】当【Y】」按钮；AI 同样会转化
- 存档键升级为 `save_v5`，旧版本存档自动作废；难度选择持久化保存
- 回归测试新增：三档难度各 60 局稳定性（简单难度不出现无懈可击）、身份推断单测

### v0.4.1 修复

- 终局亮身份：对局结束时公开全部玩家的身份（包括存活者），牌桌上的座位卡也会把「未知」翻成真实身份
- 结算弹层新增身份表：每一行是「玩家 / 身份 / 武将·技能 / 存活或阵亡」，主公金色、忠臣绿色、反贼红色、内奸紫色

### v0.4.0 新增（M2：时机总线 + 无懈可击 + 武将技能）

- **时机总线**：`Timing`（DRAW_PHASE / TURN_END / AFTER_DAMAGED / ON_TRICK_USED）+ `Game.fire(timing, subject, ctx)`，武将按时机订阅技能，回合主干不再写死技能逻辑
- **无懈可击**：牌堆加入 3 张【无懈可击】（共 93 张）；任意锦囊生效前按座位顺序询问所有存活玩家，打出一张就翻转结果并重新问一轮（奇数次抵消、偶数次恢复），AI 会按敌友关系决定是否打出
- **8 名武将**（每局随机 5 名，主公 +1 体力上限，点牌桌技能名可看说明）：
  - 曹操 4 血【奸雄】受到伤害后获得造成伤害的牌
  - 张飞 4 血【咆哮】出【杀】不限次数
  - 貂蝉 3 血【闭月】回合结束摸一张牌
  - 周瑜 3 血【英姿】摸牌阶段多摸一张
  - 黄盖 4 血【苦肉】出牌阶段限一次：失去 1 体力摸两张牌（人类点按钮、AI 自动判断）
  - 司马懿 3 血【反馈】受伤后获得伤害来源的一张牌
  - 马超 4 血【马术】计算与其他角色的距离 -1
  - 黄月英 3 血【集智】使用非延时锦囊时摸一张牌
- 玩法说明新增「六、武将技能」，补上【无懈可击】；首页简介同步更新
- 存档键升级为 `save_v4`，旧版本存档自动作废（牌堆与流程已变，不能混用）

### v0.3.0 新增

- 首页：游戏介绍（背景、身份、胜利条件）+ 开始 / 继续上局 / 玩法说明
- 玩法说明页：六个章节，对局中顶栏「规则」也可随时打开
- 手感：出牌横幅（谁对谁用了什么）、伤害 / 回复飘字、出牌 / 伤害 / 回复 / 判定 / 胜负音效
- 自动存档：对局未结束时每一步写入 SharedPreferences（`seed@动作序列`），退出后首页显示「继续上局」；结束后清除
- 结算弹层新增「返回首页」

存档不是序列化整个局面，而是记录种子 + 全部动作，继续时用同一牌序重放到断点，保证与退出前完全一致。

### GitHub 仓库与自动发版

仓库：<https://github.com/jinkdx/sanguo-android>

`.github/workflows/android-release.yml` 负责自动打包：推送 `v*` 标签（或在 Actions 页手动触发 `workflow_dispatch`）后，在 GitHub 托管的 Ubuntu 机器上用 JDK 17 + `./gradlew :app:assembleRelease` 构建，产出 `sanguo-card-v<版本号>.apk`，并作为 GitHub Release 附件发布。

工作流依赖 4 个仓库 Secrets（Settings → Secrets and variables → Actions）：

| Secret | 内容 |
|---|---|
| `KEYSTORE_BASE64` | `base64 -w0 keystore/sanguo.keystore` 的输出 |
| `KEYSTORE_PASSWORD` | keystore 口令 |
| `KEY_ALIAS` | 密钥别名 |
| `KEY_PASSWORD` | 密钥口令 |

发新版本只要改 `native/app/build.gradle.kts` 里的 `versionCode` / `versionName`，提交后打标签并推送：

```bash
git tag v0.3.0 && git push origin v0.3.0
```

keystore 与任何 token 都不入库。

---

## 一、三种跑法（WebView 版）

| 目的 | 命令 | 说明 |
|---|---|---|
| 直接玩 | 双击 `dist/index.html` | 单文件，零依赖，`file://` 也能跑 |
| 改代码调试 | `npm run serve` → `http://localhost:5173` | 零依赖静态服务器，改完刷新 |
| 验证规则 | `npm run sim` | 200 局全 AI 对战，输出胜率分布与一致性告警 |

`dist/index.html` 是构建产物，由 `npm run build` 从 `src/` 生成，不要手改。

另有一个调试开关：`dist/index.html?autoplay=1` 让 AI 替你打完整局，用来快速看结算和日志是否正常。

---

## 二、目录结构

```
src/
  core/cards.js      牌堆定义（90 张）、洗牌、花色点数工具
  core/engine.js     规则内核：回合流程、时机、结算、胜负判定
  ai/simpleAI.js     AI：合法动作 → 打分 → 决策；敌友靠公开事件推断
  ui/main.js         交互层：把手牌点击翻译成内核的 action
  ui/style.css       移动端竖屏布局
  index.html         页面骨架（开发态用多文件，构建时内联）
tools/
  build.mjs          多文件 → 单文件 dist/index.html
  sim.mjs            无界面模拟，规则回归测试
  serve.mjs          本地静态服务器
dist/index.html      构建产物，最终玩法载体
capacitor.config.json  安卓打包配置
```

**分层原则：`core/` 不 import 任何 DOM 或 AI 代码。** 引擎只认「问一个玩家要一个动作」，至于这个动作是人点的还是 AI 算的，它不关心。这条线守住了，后面加武将技能、加联机、加回放都不用动内核。

---

## 三、当前实现了什么

- 身份局 5 人，主公体力 +1，胜负判定完整（含内奸独存才获胜）
- 回合流程：判定 → 摸牌 → 出牌 → 弃牌（手牌上限 = 当前体力）
- 基本牌：杀（含出杀次数限制）、闪、桃（仅濒死时可用）
- 锦囊：决斗、过河拆桥、顺手牵羊、无中生有、南蛮入侵、万箭齐发、桃园结义、无懈可击（嵌套反制）
- 武将：8 名标准武将各带技能与体力差异，时机总线驱动
- 延时锦囊：乐不思蜀（红桃失效）、闪电（黑桃 2~9 命中，否则顺延下家）
- 装备：诸葛连弩（无限出杀）、青釭剑（无视防具）、八卦阵（判定红色视为闪）、±1 马
- 距离：存活人数环形距离 + ±1 马 + 武器攻击范围
- 濒死结算：按座位顺序依次求桃，救不活则阵亡
- 死亡奖惩：击杀反贼摸三张；主公误杀忠臣弃光所有牌
- AI：不确定他人身份，靠「谁打了主公 / 谁救了我」积累敌意值来选目标

**明确没做的（M5 完成后）**：借刀杀人 / 五谷丰登 / 铁索连环等扩展锦囊、判定牌的改判、更多武将（含转化牌类技能如武圣/龙胆）、内奸的平衡策略、多人联机。

---

## 四、安卓打包

### 路线 C：免 Gradle 直出 APK（当前产物就是这么打的）

`android-webview/` 是一个不依赖 Gradle、不依赖 Android Studio 的最小 WebView 壳工程，产物在 `dist-apk/sanguo-card-v0.1.0.apk`（77 KB）。

只需要三样东西：JDK 11+（要含 `javac`）、Android SDK 的 `build-tools` 与 `platform`、`zip`。一次准备：

```bash
# 1. JDK（系统只装了 JRE 的话需要单独下）
curl -L -o jdk17.tar.gz "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse"
mkdir -p ~/jdk && tar xzf jdk17.tar.gz -C ~/jdk

# 2. Android SDK 的两个包（直接从 dl.google.com 取，不用 sdkmanager）
mkdir -p ~/android-sdk/dl && cd ~/android-sdk/dl
curl -O https://dl.google.com/android/repository/build-tools_r34-linux.zip
curl -O https://dl.google.com/android/repository/platform-34-ext7_r03.zip
cd ~/android-sdk && unzip -q dl/build-tools_r34-linux.zip && unzip -q dl/platform-34-ext7_r03.zip
# 解压后目录名是 android-14（build-tools 34）和 android-34（platform）
```

之后每次改完代码重新出包：

```bash
npm run build                                     # 重新生成 dist/index.html
JAVA_HOME=~/jdk/jdk-17.0.21.1+2 ANDROID_SDK=~/android-sdk \
  bash android-webview/build-apk.sh
```

脚本做七件事：`aapt2 compile` 编资源 → `aapt2 link` 生成清单和资源表 → `javac` 编 Activity → `d8` 转 dex → 把 dex 和 `assets/index.html` 塞进 APK → `zipalign` → `apksigner` 签名（首次会自建 `debug.keystore`）。

安装：`adb install -r dist-apk/sanguo-card-v0.1.0.apk`，或把 APK 传到手机点击安装（需允许「安装未知来源应用」）。

包信息：`com.sanguo.card`，minSdk 23（Android 6.0），targetSdk 34，无任何权限申请，竖屏锁定。

### 路线 A：Capacitor（想接原生能力时再用）

前提：本机装 Node 18+、Android Studio（含 SDK 与 JDK 17）、一台开了 USB 调试的手机或模拟器。

```bash
cd sanguo-offline

# 1. 安装 Capacitor（一次性）
npm i @capacitor/core @capacitor/cli @capacitor/android

# 2. 生成安卓工程（一次性）
npx cap add android

# 3. 每次改完前端代码后
npm run build
npx cap sync android

# 4. 出调试包
cd android && ./gradlew assembleDebug
# 产物：android/app/build/outputs/apk/debug/app-debug.apk
```

也可以 `npx cap open android` 用 Android Studio 点运行，真机联调更快。

要点：

- `capacitor.config.json` 里 `webDir: "dist"`，`npm run build` 产出的单文件 HTML 会被整体塞进 APK 的 assets，**运行时不访问任何网络**，飞行模式下一样能玩。
- 页面通过 `https://localhost` 这个内部 scheme 加载，所以就算用了 ES Module 也不会有 `file://` 的跨域问题。
- 建议在 `android/app/src/main/AndroidManifest.xml` 的 `<activity>` 上加 `android:screenOrientation="portrait"`，锁定竖屏，避免旋转后布局跳变。
- 最低支持到 Android 6.0（minSdk 23），但 WebView 内核版本决定 CSS 表现，建议按 minSdk 26 打包。
- 正式包：`keytool -genkey -v -keystore release.keystore -alias sanguo -keyalg RSA -keysize 2048 -validity 10000`，然后在 `android/app/build.gradle` 配 `signingConfigs`，用 `./gradlew assembleRelease`。

### 路线 B：原生 WebView 壳（不想引 Node 依赖时）

Android Studio 新建 Empty Views Activity，把 `dist/index.html` 放进 `app/src/main/assets/`，用 `WebViewAssetLoader` 映射 assets 目录再 `loadUrl("https://appassets.androidplatform.net/assets/index.html")`。直接用 `file://` 加载会因为同源策略拿不到 `localStorage` 且部分内核拒绝执行脚本，不要图省事。

需要开启：

```java
WebSettings s = webView.getSettings();
s.setJavaScriptEnabled(true);
s.setDomStorageEnabled(true);
webView.setWebViewClient(new WebViewClient());
```

另外重写 `onBackPressed()`，在对局中弹「退出确认」，别让返回键直接杀掉进程。

### 体积参考

单文件 HTML 约 42 KB，加上 Capacitor 运行时与 WebView 壳，debug APK 约 4~6 MB，release 约 3 MB。以后加美术资源和音频是体积增长的主要来源。

---

## 五、后续里程碑

| 阶段 | 内容 | 关键风险 |
|---|---|---|
| ~~M2~~ ✅ | 时机总线 + 武将技能框架，8 个标准武将（v0.4.0） | 技能插队会让结算链变复杂，必须先建好时机系统再写技能 |
| ~~M2~~ ✅ | 无懈可击与嵌套连锁（v0.4.0） | 需要递归的「是否无懈」询问队列 |
| ~~M3~~ ✅ | 身份概率推断 + 内奸策略 + 三档难度 + 转化类技能（关羽/赵云）（v0.5.0） | 必须复用引擎做模拟；残局必须强制敌对，否则会互相观望到平局 |
| ~~M5~~ ✅ | 扩展包（军争篇）：借刀杀人 / 五谷丰登 / 铁索连环 / 火攻、判定改判【鬼才】、新武将吕布/许褚/华佗（v0.6.0） | 扩展包依赖 M2 的时机系统是否够通用 |
| ~~M4~~ ✅ | 表现层与交互补完：点座位选目标、头像徽章、战报、设置、BGM、新手提示、战绩统计（v0.7.0） | 动画要独立于状态，避免影响测试与回放 |
| 下一步 M6 | 标准牌池补齐（v0.8）：酒、火杀、雷杀、兵粮寸断、多件武器防具、铁索连两人、五谷/铁索按目标无懈 | 装备技能需接入时机总线，规则边界多，要做大规模模拟回归 |

---

## 六、已知取舍

- 手牌点击是「选中 → 点目标 → 确认」两步，比拖拽少一半代码，触屏误触率也低，但不如拖拽有手感。M4 可以补拖拽。
- 过河拆桥 / 顺手牵羊只能从「手牌随机一张」或某件装备里选，不能精确挑手牌——这本来就是原规则（看不到手牌）。
- AI 目前不知道别人的身份，所以偶尔会救错人、打错人，这是设计上的不确定性，不是 bug。
- 每局随机种子会打在结算面板上，出问题时报这个种子就能复现。