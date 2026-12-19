# iDUT 更新日志

| 版本 | 日期 | 主题 |
|---|---|---|
| **v1.0.4** | 2026-12-19 | 校园跑次数统计（社团/竞赛抵扣） |
| v1.0.3 | 2026-12-17 | 返回键 + 流体云刷新 |
| v1.0.2 | 2026-12-13 | 版本更新提醒 |
| v1.0.1 | 2026-12-12 | 登录稳定性 + 图标默认值 |
| v1.0.0 | 2026-12-11 | 首个正式版本 |
| v0.5.1 | 2026-12-11 | 体质测评修复 + UI 统一 |
| v0.5.0 | 2026-12-11 | 全面可用性修复 + 体验优化 |
| v0.4.4 | 2026-12-05 | 渐变修复 |
| v0.4.3 | 2026-12-05 | 首页渐变 + 登录态保活 |
| v0.4.2 | 2026-12-04 | 补丁 |
| v0.4.1 | 2026-12-04 | 补丁 |
| v0.4.0 | 2026-12-04 | 流体云 + 通知 + 心跳 |
| v0.3.1 | 2026-12-03 | 校园跑监测 |
| v0.3.0 | 2026-12-02 | 课表完善 + 服务扩展 |
| v0.2.1 | 2026-11-30 | 功能完善 |
| v0.2.0 | 2026-11-30 | 课表、玉兰卡、校园跑核心功能 |
| v0.1.1 | 2026-11-29 | 基础 UI + 导航 |
| v0.1.0 | 2026-11-29 | 项目初始化 + CAS 登录 |

---

## v1.0.4 — 2026-12-19

### 校园跑次数统计：加入社团 / 竞赛抵扣

**规则**

每学期要求 30 次。除了自己跑（健身长跑），还有一些抵扣项：

- **体育社团** —— 最多抵 10 次
- **体育竞赛** —— 最多抵 10 次

有效次数 = 健身长跑 + min(社团, 10) + min(竞赛, 10)，上限 30。

**接口**

从 `mobile/crmTesult/selectResultDetail` 拿到学期成绩汇总：

```json
{
  "data": {
    "enduranceNum": "14",     // 健身长跑
    "communityNum": "13",     // 体育社团
    "oncampusNum": "17",      // 体育竞赛
    "totalNum": "44"
  }
}
```

请求参数需要 `userId`、`schoolYear`、`schoolTerm`：

- 学年：9 月之后算当年，之前算上一年
- 学期：9 月 ~ 次年 2 月 = first，3 月 ~ 8 月 = second

**实现**

`fetchSemesterCounts()` 在 `loadAt()` 里调用，拿不到就退回原来的
`completion_progress` 逻辑。

---

## v1.0.3 — 2026-12-17

### 返回键逻辑修复

**问题**：小应用内点返回直接退出，丢失页面内导航状态。

比如在「体质测评 → 课外锻炼」时，返回应该回到体质测评页，而不是退出应用。

**根因**：`MainScreen` 的 route 分支里有一个 `BackHandler { route = null }`，
它把 `WebPageScreen` 自己的返回逻辑（先 `webView.goBack()`，失败才关闭）盖掉了。
Compose 的 BackHandler 是后注册的优先，外层那个后注册，所以永远先执行。

**改法**：删掉这个通用 BackHandler，让 `WebPageScreen` 自己处理网页历史。
只有 `CampusRunScreen`（原生页，没有网页历史）保留一个 BackHandler 直接关闭。

### 校园跑流体云锁屏不刷新

**问题**：跑完步锁屏后，流体云上的里程不更新，要点一下刷新才变。

**排查过程**：

起初以为是通知内容没变 / 倒计时的 `when` 被反复重置，改了倒计时逻辑也没解决。
后来用日志实测才发现真正的根因：

```
17:45:34  handleAppChangedToBg   ← 锁屏 / 切到后台
17:45:44  osense.compress: do shrink  ← ColorOS 冻结进程
          → 之后 26 秒没有轮询日志
```

**ColorOS 的耗电管理（osense）在 App 进后台后约 3 秒就冻结进程。**
App 的 5 秒轮询停了 → 通知不再更新 → 流体云自然也就一直显示最后一次内容。

而 `idle`（未起跑）分支里没有 WakeLock 和心跳，**完全没有防冻结保护**，
进程被冻后根本轮不到下一轮去重新拿锁。另外心跳闹钟也会被系统的
Alarm 策略推迟（`policyWhenElapsed` 被改写到几天后）。

**改法**：

- 未起跑状态也保持 WakeLock + 心跳，不再一进 idle 就释放
- 同时把 iDUT 加入系统的耗电管理白名单（不受限制）

**补**：平台下发的 `running_countdown_time` 是「固定起点值」而不是「剩余秒数」，
顺手改成把平台值当锚点 + 本地按已过时间递减，倒计时更稳。

---

## v1.0.2 — 2026-12-13

### 版本更新提醒

**背景**

之前用户装完就再也不会知道有新版本 —— 只能自己来 GitHub 看。

**实现**

查询 GitHub Releases 最新版本，与本地 `Version.NAME` 比对：

```
GET https://api.github.com/repos/Loooif/Better-iDUT/releases/latest
```

- **频率**：24 小时最多一次，未认证的 GitHub API 限流是 60 次/小时/IP
- **版本比较**：逐段数字比对，`1.0.10 > 1.0.9`；带 `-Beta` 后缀的视为预发布，不会覆盖正式版
- **失败处理**：网络异常静默忽略，不影响正常使用

**两处提醒**

1. **通知** —— 发现新版发一条通知，点击直接打开下载页
2. **首页提示条** —— 与错误提示同一套样式（淡色底 + 同色文字 + 胶囊按钮）

用户点「忽略」会记住这个 tag，不再打扰。

**下载**

点更新打开 Release 页面，由系统浏览器接管。Android 不允许静默安装
第三方 APK，用户必须手动确认安装。

---

## v1.0.1 — 2026-12-12

### 登录稳定性

**根因一：skey 为空时直接放弃**

`SessionRefresher.ensure()` 开头判断 skey 为空就 `return false`，等于宣告失败。
而 skey 丢失的场景恰恰最常见 —— App 被系统杀掉、缓存被清、7 天自然过期。
用户能感知到的就是「莫名其妙要重新登录」。

现在改为：检测到 skey 为空时，先看有没有存过账号密码，有就静默重登一次再继续。

**根因二：冷启动主动跳过恢复**

`App.refreshSessionInBackground()` 第一行就是 `if (skey.isEmpty()) return`。
skey 丢了正是最该抢救的时候，结果代码直接退出，等于彻底放弃自愈。

去掉这个判断，交给 `ensure()` 统一处理。

**兜底：续期双失败后完整重登**

skey 和 TGT 两道续期都失败时，可能是凭证在服务端被注销了
（比如又在别的设备登录过一次），续期再怎么试也没用。
新增一次完整登录流程兜底，成功后重新注入 Cookie。

并发安全：整个 `ensure()` 持有 mutex，多个页面同时调用也只会真正重登一次。

### 界面

**首页图标默认值**

`IconStyle.DEFAULT` 从 `OFFICIAL` 改为 `LOCAL`。
学校下发的图标是各种画风的位图，放在一起不协调；
自主绘制的矢量图标与整体视觉一致，更适合做默认值。
用户仍可在「我的 → 服务图标风格」切换回学校图标。

---

## v1.0.0 — 2026-12-11

### 首个正式版本

从 0.5.1 直接定为 1.0.0，标记为可正式发布的第一个版本。
此版本不包含新功能，只是把开发阶段的成果整理成一个可对外发布的版本。

**版本号规则**

- 之后的小改动 +0.0.1（1.0.0 → 1.0.1 → 1.0.2 …）
- 新增功能 +0.1.0（1.0.x → 1.1.0）
- 重要里程碑 +1.0.0

---

## v0.5.1 — 2026-12-11

### 体质测评修复 + UI 统一

---

### 🔧 关键修复

**① 体质测评「进不去」（反复排查多轮才定位）**

- **表面现象**：点体质测评一直白屏 / 卡在网关页
- **误判过程**：先怀疑会话注入、又怀疑 CSS 高度、又怀疑 WebVPN 链路，都不是
- **真正根因**：体质测评和校园跑是**同一个平台**，但入口逻辑分叉了：

  ```kotlin
  // 体质测评（坏）—— 硬编码内网 IP
  return officialUrl(directUrl(PATH_PHYSIQUE), ...)

  // 校园跑（好）—— 用学校下发的真实地址
  val raw = officialUrl?.takeIf { it.startsWith("http") } ?: directUrl(PATH_RUN)
  ```

  学校下发的 `officialUrl` 自带 WebVPN 隧道前缀和票据，外网直接能通。
  体质测评却把它丢掉、改用 `202.118.65.138:8081`（内网 IP），
  校外必然超时，切隧道那条链路又是断的。

- **修复**：两个模式统一走 `officialUrl`，硬编码只在拿不到列表时兜底

**② 体质测评顶栏与其它页面不一致**

- 用的是 Material `TopAppBar`（Android 标准），其它页是 `Surface + Row` 自定义条
- 改成和 `WebPageScreen` 完全同一套：内边距、字号、图标按钮全部对齐
- 标题从「连接体育平台」（抓 token 的过程文案）改为「体质测评」
- 去掉体测页无意义的刷新按钮

**③ 体质测评暗色模式无适配 / 状态栏是蓝色**

- 根因：`SportsWebActivity` 用的是空 `MaterialTheme {}`（默认紫色主题、不响应暗色），
  且 `onCreate` 里完全没配 edge-to-edge
- 修复：改用 `IdutTheme`，补上 `enableEdgeToEdge` + 状态栏图标深浅

**④ 首页图标底色对比度太低**

- 之前底座是中性灰 `#F0F0F3`，白底上几乎看不出边界
- 改成 iOS 做法：底座用**服务主题色的浅调**（浅色 12% / 暗色 18%），
  图标本身也用同色系服务色，每个服务有自己的辨识色

**⑤ 免密登录开关移除**

- 「我的」页删掉整块「登录状态」（凭证状态、启用按钮、清除按钮、对话框）
- 免密登录默认开启不可关闭——登录时 JS 自动捕获凭证保存，无需用户操作
- 已无存量用户，不需要兼容老逻辑

---

## v0.5.0 — 2026-12-11

### 全面可用性修复 + 体验优化

本次版本聚焦**基础体验**：修复所有应用进不去的问题，完善 UI 细节，
让每个校园服务入口真正可用。

---

### 🔧 关键修复

**① 所有应用页「进不去」（本次最重要的修复）**

- **根因**：`WebPageScreen` 从未调用 `WhistleSession.injectAll`，
  页面加载时没有 `whistlekey` Cookie，JS 调接口全 401，
  表现为按钮变灰、内容空白、点击无反应
- **修复**：加载页面前注入完整登录态（CAS 续期 + skey 续期 + Cookie 写入）
- **影响范围**：所有学校应用（教务、缴费、办事大厅等）

**② 大工教务 uniapp 白屏**

- **根因**：教务改版为 uniapp SPA，`uni-page-wrapper` 高度塌陷为 0px，
  iframe 内容被压成 0 像素高
- **修复**：CSS + JS 双重注入撑满高度链 + MutationObserver 持续维持

**③ 课程提示误判**

- **根因**：20:00 后展示明日课程时，`allFinished` 用今天的时间判断
  明天的课是否上完，导致所有课被误判为「已结束」
- **修复**：`allFinished` 仅在今日课模式下生效

**④ 图书馆退出后状态栏异常**

- **根因**：`onDispose` 恢复时 `setDecorFitsSystemWindows(window, true)`
  破坏了 edge-to-edge；且未重置图标深浅
- **修复**：恢复 `false` + 重置 `isAppearanceLightStatusBars`

---

### ✨ 功能改进

**⑤ 免密登录默认开启**

- 登录时通过 JS 自动捕获账号密码，不再弹框询问
- 「我的」页保留手动开关

**⑥ 常用服务限 8 个**

- 首页 4×2 刚好一屏，超 8 个弹「常用服务已满」提示

**⑦ WebView 白屏 + 暗色优化**

- 背景色跟随深浅模式，暗色模式下网页自动反色
- 加载时显示品牌色遮罩 + 加载环

**⑧ 课程卡片文案优化**

- 「今天没课了」→「无」（蓝色大字，与「X 节」统一）
- 「今天辛苦了」→「明天 3 节」/「明天没课」

**⑨ 应用图标全面映射**

- 精确映射 +50 条，关键词兜底 +25 组
- 兜底按分类给默认图标，不再全用九宫格

**⑩ 加载速度优化**

- 会话注入 5 分钟缓存，CSS 注入精简，WebView 启用缓存

---

## v0.4.4 — 2026-12-05

### 首页滚动 + 顶部渐变（折腾了 8 轮）

**需求**：常用服务超过 8 个时能下滑；标题随滚动收缩；顶部渐变让内容隐入。

**做了三件事**

1. 首页接入 `LargeTitleScaffold`（和「应用」「我的」同一套标题/渐变行为）
2. 底部留白 110dp —— 之前内容被悬浮底栏压住，最后一行永远露不出来
3. `LargeTitleScaffold` 支持 `titleContent`，首页的「问候语 + 日期」两行标题

**渐变调了 8 次都不对，真正原因是最后才查到的**

| 尝试 | 假设 | 结果 |
|---|---|---|
| 1 | 颜色不对（灰白 vs 蓝白） | 无效 |
| 2 | 色标分布 | 无效 |
| 3 | 容器背景结构 | 无效 |
| 4-7 | 高度 150→200→110→96 | 无效 |
| 8 | **Compose 默认关闭 alpha 合成** | ✅ |

**根因**（Stack Overflow 证实）：
Jetpack Compose 出于性能考虑**默认关闭 alpha 合成**。
没有合成时，半透明层的混合结果完全不对 —— 不是"渐变太弱"，
是**根本没画出来**。

**解法**：

```kotlin
.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
```

**为什么「我的」页看着没问题**：`MainScreen` 的 Pager 上有 Haze 的
`hazeSource()`，它把整页渲染到离屏缓冲，顺带开了合成。
首页多套了一层 `Box` 就断开了。属于「碰巧生效」，不能依赖。

**教训**：参数调了 8 次都没用，说明假设错了。应该早点查资料。
已写入 `DESIGN.md §4.2`。

---

## v0.4.3 — 2026-12-05

### 登录态保活：skey 续期 + 票据年龄判断

**问题**：登录时间长了会掉。

**根因**：登录态由两个凭证维持，我们只管了其中一个。

| 凭证 | 有效期 | 之前 | 现在 |
|---|---|---|---|
| accessToken（JWT） | 自带 exp | ✅ 有续期 | ✅ 改用「用一半就换」 |
| **skey（whistlekey）** | 7-8h | ❌ **从来没人续** | ✅ 每半衰期续一次 |
| TGT（CAS Cookie） | 8h | ⚠️ 只在换 token 时顺带 | ✅ 单独按年龄换票 |

skey 一过期，所有 websso / lightapp 接口立刻返回未登录 —— 这就是掉登录的直接原因。

### 新增 `SessionRefresher`

复刻官方 App 的两个续期接口（都不需要密码）：

```
① skey 续期  GET ?m=statistics&a=getSkeyInfo
   → 换新 skey + expires_skey

② TGT 换票   GET ?m=user&a=checkCasService&tgtinfo=...&pword=...
   → 换一批新票 + 可能下发新 pword
```

**策略：用过一半就换**

```
7 小时的 skey → 用到 3.5 小时就换
8 小时的 TGT  → 用到 4 小时就换
```

不是「快过期才续」。临界点续期会和用户请求抢时间，网络一慢就掉线。

### 踩坑：`errcode=10000 【verify no】`

第一次实测直接失败。原因：`getSkeyInfo` 必须带 `verify` 参数。

补齐的公共参数：

```kotlin
"verify" to WhistleSession.verify(context)   // ★ 最关键
"uid" to WhistleSession.userId(context)      // 不能用硬编码 "0"
"equipment_type" to "phone"
"os_version" to Build.VERSION.RELEASE
"phone_type" to Build.MODEL
```

### 其他修正

- `LoginResult` 增加 `skeyExpiresHours`，从响应里解析 `expires_skey`
- `WhistleSession` 记录 skey 获取时刻（`skey_time`）
- **whistlekey 的 Max-Age 改为剩余寿命**，不再是硬编码 14 天
  （硬编码会让 Cookie 比服务端凭证活得更久 → 界面显示已登录、接口全 401）
- TGT 的 Max-Age 按各自 `expires / 2` 写入，与官方 synCookies 一致
- `needsRenew` 改用 JWT 的 `iat`/`exp` 算「用了一半」，拿不到 iat 才退回 5 分钟窗口
- `App.onCreate` 启动时静默续期一次（不阻塞启动）
- `AuthRenewer.status()` 增加微哨健康度一行

### 实测结果

```
skey 续期成功 · 有效期 8h
换票成功 · 2 张
启动续期: healthy=true · 健康 · skey 剩 7h59m
```

---

## 2026-12-05 — 新增设计规范文档

读了 Emil Kowalski 的 22 个设计/动效 skill，提炼出适用于本项目的部分。

### 新增 DESIGN.md

把参考来源里能直接用的数值固化成规范：

- **动效决策框架**：频率 → 目的 → 工具 → 属性 → 曲线 → 时长 → 中断 → 退场
- **缓动曲线**：`EaseOutStrong` / `EaseInOutStrong` / `EaseDrawer` 的具体贝塞尔值
- **时长表**：按钮 100-160ms、下拉 150-250ms、模态 200-500ms，UI 不超 300ms
- **弹簧参数**：Apple 原始数值（damping 1.0 / response 0.4 等）
- **字体阶梯**：现有 `IOSDesign` token 的完整对照表
- **踩坑记录**：`layerBackdropReal` 不能挂滚动容器（附正确写法）

### 新增 AGENTS.md

项目约定 + 改 UI 前先读 DESIGN.md 的指引 + 体育平台三个坑。

参考来源：Apple WWDC《Designing Fluid Interfaces》、
Emil Kowalski 设计工程哲学（github skills 包）。

---

# iDUT 更新日志

> 版本规则：每次改动 +0.0.1；积累到重要里程碑时跳大版本号。
> 本文档由开发过程实时记录，按版本倒序排列（最新在上）。

---

## v0.4.2 — 2026-12-04

- **读取失败不再显示假目标**：`goalMeters` 之前有空值兜底 2000，
  失败时显示「— / 2000 米」误导用户。现在没有快照就不显示「/ xxx 米」后缀，
  也不画进度条。
- **加载页文案统一**：不再细分「正在登录 / 正在切换网关 / 正在读取」，
  一律显示「正在连接并加载数据」。只有真正需要人介入时才换说法
  （需要你登录一次 / 请在页面上进入健身长跑 / 连接失败）。

---

## v0.4.1 — 2026-12-04

> **修正状态错位 + 加载进度语义。**

### 卡片状态与时段错位

**现象**：早上跑完的记录贴在晚上的标签上，显示「已结束·未通过」+「晚操」，而晚操还没开始。

**根因**：`pickActive()` 全局优先挑 `exercise_run_status=2`（已结束）的记录，
而时段标签 `currentPeriodLabel()` 是按当前时间独立计算的 —— 两者不是同一条记录。

**改法**：

```
正在跑（有倒计时）→ 用那条
否则 → 只看当前时段的 amDel / pmDel
```

状态文案收敛为四种：`未起跑` / `已起跑` / `已完成` / `今日无任务`，
不再出现「已结束」「未通过」。

卡片排版也换了：左上角大字是时段（早操/晚操），右侧是状态。

### 加载进度语义

**现象**：进度条到 100% 了却还要自己点「健身长跑」，点了才关。

**根因**：遮罩直接绑 WebView 的 `progress` —— 那只代表页面框架加载完，
token 还没抓到、接口还没探活。

**改法**：引入阶段进度 `readiness`

| 阶段 | 进度 |
|---|---|
| 启动 | 4% |
| 开始加载入口 | 15% |
| 页面加载中 | 15% → 60% |
| 平台页面就绪 | 60% |
| 抓到平台请求头里的 token | 75% |
| 探活 PASS | 92% |
| 收尾 | 100% |

只有真正就绪才 100%，随即自动关闭。

### 自动进入健身长跑

平台首页不会自己发跑步接口的请求，不点进去就抓不到 token。
新增 JS 自动点击（`健身长跑` / `校园跑` / `长跑` / `课外锻炼`），带 5 次重试，
用户不用再手动点。实测日志：`自动进入跑操页: clicked:健身长跑`。

兜底：12 秒仍未就绪则撤掉遮罩，把界面还给用户（遮罩会挡操作）；
停在统一认证页时也自动撤掉。

---

## v0.4.0 — 2026-12-04

> **校园跑专项：修掉「流体云读秒停住」，页面统一 iOS 风格，重连加动画与进度条。**

### 后台通知：读秒改为系统 chronometer

**根因**：旧实现每秒 `notify()` 改文本，且 `lastSnapshot` 在 tick 循环里从不更新 ——
每一秒都显示 `原值 - 1`，倒计时被写死成同一个数，视觉上就是「跳一下就不动了」。

**改法**（参考 zhchmmx/my-dut）：

```
setWhen(now + countdown * 1000)
setUsesChronometer(true)
setChronometerCountDown(true)
```

由 SystemUI 自己每秒走秒，**零次 App 刷新**，进程被冻结也照样在走。
只在每 10 秒的接口校正时重设截止时刻。

### 刷新策略与防冻结

- 跑步中：10 秒轮询一次（校正 chronometer + 更新距离）
- 未起跑：60 秒一次
- 通知加【刷新】按钮（过打卡点后可手动强制校正）+【停止】按钮
- 跑步中持有 `PARTIAL_WAKE_LOCK`
- 60 秒一次 `setAlarmClock` 心跳闹钟，进程被冻结也能顶一次刷新
- 从最近任务划掉 → 2 秒后闹钟拉起服务
- 网络失败不再停止监测（1 分钟后重试）；只有登录失效才停
- 监测最长 4 小时自动结束

新增：`CampusRunNotifier.kt`（通知与流体云构建）、`CampusRunHeartbeat.kt`（心跳）
重写：`CampusRunMonitor.kt`
权限：`WAKE_LOCK`、`SCHEDULE_EXACT_ALARM`

### 校园跑页面

按首页语言重做：30sp 大标题 / 纯白卡片 26dp / 玻璃胶囊按钮。

- 状态卡：距离大字 46sp + 圆角进度条 + 打卡倒计时块
- 本地倒计时（deadline 模型，elapsedRealtime 计时），与通知 chronometer 同步
- 无数据时显示 `—` 而不是 `0`，空进度条不画
- 错误文案改成人话（登录过期 / 网络不稳 / 平台无响应）
- 并发加载时旧请求失败不会盖掉新数据

### 重连加载页

原来只有一条 1dp 细线 + 底部小字，用户分不清「在等」还是「卡住」。

新增 `SportsLoadingOverlay`：

- 暗化遮罩 + 白色圆角卡片（阴影浮起）
- 跑者图标呼吸缩放 + 三颗弹跳点
- 圆角进度条 + 百分比
- 标题按阶段变化：正在打开平台 / 等待登录 / 读取数据 / 切换网络通道
- 文案翻译成人话，不再暴露「正在切换校园网关」这类调试语言

---

## v0.3.1 — 2026-12-03

> **这一版是设计语言的整体重写：全面对齐 iOS 26 的 Liquid Glass。**

### 设计系统

新增两套基座：

- **`IOSDesign`** — 设计令牌
  - iOS 系统色板（Blue `#007AFF` / Green / Orange / Pink …）
  - 分组背景 `#F2F2F7` + 卡片白 `#FFFFFF`（深色为纯黑 + `#1C1C1E`）
  - Dynamic Type 全层级 + **负字距**（大标题 -0.5，这是 iOS 排版的标志）
  - 圆角梯度：卡片 26dp / 控件 13dp / 胶囊 percent 50

- **`LiquidGlass` / `GlassBackdrop`** — 材质
  - `liquidGlassReal()`：AGSL 镜片折射（Android 13+），底层用 `io.github.kyant0:backdrop`
  - `glassBar()`：底栏专用玻璃，四层光学（顶高光 / 底反光 / 侧折射 / 内阴影）
  - `contentCard()`：内容层卡片，**无描边**——iOS 靠色差分层，不靠线

参数取自 iOS 26 模拟器实测校准值：玻璃色 `rgb(250,250,255) @ 62%`、blur sigma 4-8px、折射带 8-16px、只有亮边无暗边。

### 底栏：可拖动的液态透镜

复刻 iOS 26 tab bar 的交互模型：

- 浮动胶囊，真背景模糊 + 折射
- **按下即抬升**：按哪个 tab，胶囊平滑滑到那里（不是瞬移）
- **拖动跟手**：1:1 移动，越界时渐进橡皮筋（`f(x) = (1-1/(x·c/d+1))·d/c`）
- **松手吸附**：以手指离开位置为准取整，不做速度投掷
- **液态形变**：拖动时横向拉伸 1.15 / 纵向 1.08，弹簧参数取自 UIKitCore 逆向值（Lift 0.625 / Unlift 0.70）
- 硬约束：胶囊永不滑出底栏

### 图标

- iOS app icon 形态：彩色渐变底 + 白色图标 + 顶部内高光
- 配色改用**色相环取色**（按名称哈希映射到 360° 色相），47 个服务 47 种颜色，只保留 5 个强语义色（缴费橙 / 图书紫 / 运动绿 / 心理粉 / 网络青）

### 页面

- 标题统一为 30sp SemiBold（Android 字体比 SF Pro 字面大，直接照搬 34pt 会显笨重）
- 课表：iOS 日历风格 —— 日程块淡色底 + 左侧 3dp 色条；表头日期为主角（14sp）、星期为辅助（11sp）、今天蓝底圆形
- 课程详情：iOS 26 卡片弹窗（300dp / 26dp 圆角 / 抓取条 / 胶囊按钮）
- 搜索框：`BasicTextField` 自建，38dp 高度，实心 `#E9E9EB`，边界清晰
- 首页：`LazyColumn` → `Column + verticalScroll`（LazyLayout 的 zIndex 无效，导致拖动的图标被卡片遮住）

### 大标题 + 渐变遮罩（iOS navigationBar 行为）

- 标题**固定不动**，滚动时从 30sp 收缩到 23sp（ColorOS / iOS 的大标题行为）
- 标题下方 150dp 是**白色→透明的渐变遮罩**，内容上滑时"隐入"渐变
- 分类条固定在标题下方（玻璃态，不随内容滚动）

### 首页拖动排序

- **手势集中在容器**（不是每个 item）——之前挂在 item 上，手指跨格时手势重建，拖动乱飘
- **拖动时实时交换**，其他图标让位（iOS 主屏行为）
- `graphicsLayer` else 分支显式归零（否则拖完后 translationX/scale 残留）
- 边界限制 ±1.5 格（拖出网格不跳变）

### 分类按钮真折射

- 用 `rememberLayerBackdrop`（内容折射源）+ `drawBackdrop` + `lens`（AGSL 真折射）
- **结构关键**：`layerBackdrop` 标记在 LazyColumn（兄弟节点），按钮用 `drawBackdrop` 采样 —— 不在同一子树，避免引用环 → SIGSEGV
- 参数与底栏对齐（blur 8 / lens 18,26），半圆胶囊（`percent = 50`）

### 应用页

- 标题改「应用」，删「65 项」小标题、删搜索框
- 分类条玻璃态固定在标题下方

### 我的页

- 标题改 iOS LargeTitle + 滚动收缩
- 删无用项：接口记录 / 网络请求 / 版本（开发调试用）
- 头像卡改 iOS 风格（白卡 + 蓝渐变头像）
- 图标风格弹窗改 `IOSAlertDialog`（右侧蓝色对勾，不是 RadioButton）
- 底部留白 132dp（避开底栏，否则「退出登录」点不到）

### 编辑逻辑统一

- `homeEditing` 和 `pickerMode` 联动（全局编辑态）
- 加号只在编辑态显示（平时不显示）
- **任意一页点「完成」都退出编辑**，应用页自动回主页

### 图标

- 改为**黑底金色 LOGO**（用户提供 SVG）
- 金属渐变（`#FFE55C` → `#FFC61A` → `#CC8400`）
- `group` 缩放 0.55 并居中（自适应图标安全区域）

### 登录 / 找回密码（iOS 26 弹窗）

- `IOSAlertDialog` 组件：300dp / 26dp 圆角 / 抓取条 / 胶囊按钮
- 删「激活账号」入口、去掉链接色（iOS 只有一个语气）
- 验证码框 52dp / 26dp 圆角 / 5px 边框

### 构建链

- Kotlin `2.0.21 → 2.2.20`
- Compose BOM `2024.12.01 → 2025.09.00`
- 新增 `dev.chrisbanes.haze:1.7.2`（背景模糊）、`io.github.kyant0:backdrop:1.0.6`（AGSL 折射）

---

## v0.3.0 — 2026-12-02

> **这一版的核心突破：服务数据不再靠自己维护，全部改为学校接口实时下发；并新增校园跑模块。**

### 重大：全部服务接入学校真实接口

之前「全部服务」是硬编码的 45 项，网址大多靠猜，点进去经常 404。这一版彻底换掉。

**接口契约**（逆向对齐官方客户端）：

```
GET service.m.dlut.edu.cn/whistlenew/index.php
    ?m=app&a=opening&offset=0&limit=45&list_type=opening
    &type=popularity&category=all
    &verify=<verify>&school=dlut&device_type=android&platform=android
    &uid=0&app_version=3.3.12&aid=<user_id>&city_id=10
    &identity=student&student_number=<学号>
```

**四个致命细节**（少一个就返回「接口未返回数据」）：

| 项 | 说明 |
|---|---|
| `data.list_data` | 主字段不是 `list`／`apps`，读错就是 0 条 |
| `verify` / `aid` / `student_number` | 服务端靠这些识别身份，缺了直接不返列表 |
| `trideskey: <skey>` | 官方客户端特有 Header，缺了判未登录 |
| `store.m.dlut.edu.cn` | icon 是相对路径，必须拼这个域名才拿得到图 |

另需 `WhistleSigner` 签名（`a`/`sign`/`nonce`），否则报 `{"errcode":8011002,"errmsg":"a is empty."}`。

实测返回 64 项服务，带真实图标。

### 重大：新增校园跑模块

数据来自智慧体育平台（iSCP）。

- **登录**（`SportsWebActivity`）：平台没有开放登录接口，token 只能从网页抓。
  三层获取：拦截平台自身 XHR 的请求头 → JS 扫 localStorage／sessionStorage／全部 iframe → Cookie 兜底。
- **校外访问**：平台写死内网 `202.118.65.138:8081`，校外通过 WebVPN（wengine）隧道访问；
  还需替换页面里的 `mobile-server-config.js`，否则页面自己的 XHR 仍打内网。
  切换前灌注 CAS 登录态，才能静默过网关。
- **接口**：`extExercise/findExeRule`、`extExercise/findExtExercise`，MD5 参数签名。
- **流体云通知**（`CampusRunMonitor`）：前台服务 + `ProgressStyle` 进度条 +
  `requestPromotedOngoing`，显示「已跑距离 / 倒计时」，缩略态只显示倒计时。

### 服务目录重构（三层结构）

| 层 | 职责 |
|---|---|
| `ServiceCatalog` | 只保留 App 有原生实现的两项：智慧图书馆（横屏 + 座位流体云）、校园跑 |
| `OfficialServiceStore` | 保存用户从学校列表里添加的服务快照 |
| `HomeShortcutStore` | **只存 id 列表**，模块改名换图标时首页自动跟随 |

学校接口里也有玉兰卡、网络自助等，但它们本来就是网页，自己再包一层没有增益，
所以删掉了本地副本，直接用原版。只有「智慧图书馆」例外——我们的横屏版明显更好，挡掉学校那份。

### 首页常用服务：取消中转列表

之前的「编辑 → 弹出中转面板 → 挑服务 → 返回」被整套删除。

- **添加**：应用页点 ⊕，直接进首页（`revision` 计数器跨页实时同步）
- **删除**：首页编辑态点红 ➖，立即移除
- **排序**：长按拖动，采用 `sh.calvin.reorderable`（Home Assistant、ProtonVPN 等在用），
  跟手、让位动画、边缘滚动、触感反馈都由库处理
- **编辑态显示备注**，末尾常驻「+」格作为添加入口
- 分级震动：拖动／增删／切换编辑用 `LongPress`，切分类用更轻的 `TextHandleMove`

### 图标体系

- `serviceIcon()`：53 条精确名映射 + 80+ 关键词规则 + 按名称哈希的图标池兜底
- 逐项查重后，47 个服务对应 47 个不同图标，零重复
- 新增「图标风格」开关（我的 → 外观）：可选学校原图标或内置矢量图标
- 修复：`ModuleIcon` 里 `remember` 缓存了偏好，导致切换设置后图标不刷新

### 修复：大工教务不显示手机端页面

两个原因叠加：

1. **UA 硬编码成 Windows 桌面 UA** → 学校系统下发 PC 布局。
   改为系统默认 UA 并清掉 `; wv` 和 `Version/x.y` 两个标记
   （很多学校系统一看到 `; wv` 就判定为嵌入式浏览器）。
2. **CAS 换票把手机地址换成 PC 地址**：`cas-auth/jasig/cas/login` 被按域名匹配成了
   `/student/ucas-sso/login`。已改为 `cas-auth` 路径用它自身作 service。

### 修复：每次关闭应用都要重新登录

- **根因**：启动时 `if (!loggedIn) return`，未登录就完全不尝试恢复。
  实际上有两条现成路径（保存的账号密码、有效期 1 年的 CASTGC 票据），从没被调用。
- 改为启动时先静默恢复，成功则无感恢复登录态。
- 首页新增免密引导条：已登录但未保存凭证时提示开启，可关闭且不再打扰。

### 其他

- 应用页分类改为 学习／生活／服务／其他（学校 `category` 字段不可靠，改按名称归类）
- 应用页图标精致化：46dp 圆角矩形底座 + 27dp 图标；⊕ 可点区放大到 40dp
- 首页常用服务格子补 `fillMaxWidth()`——之前不撑满 cell 会按内容宽度靠左，整行看着发歪

---

## v0.2.1 — 2026-11-30

> **这一版的核心突破：完整取代官方 i大工 的登录，并能进入完整的玉兰卡页面。**

### 重大：账号登录（可取代官方 i大工）

复刻官方 `userLoginCas` 流程，用学号密码直接换取完整登录态：

```
GET service.m.dlut.edu.cn/whistlenew/index.php
    ?m=user&a=userLoginCas&school=dlut
    &student_number=&password=<RSA 加密>&client_id=<ANDROID_ID>
    &device_type=android&app_version=3.3.12&uid=0
    &platform=android&city_id=10&equipment_type=phone
    &os_version=&phone_type=&verfiy_image_code=&identity=
```

- **请求签名**（`WhistleSigner`）：学校网关要求官方签名，缺了会把正确密码判成 `94003`。
  签名算法为 `HMAC-SHA256(参数原文 + "&timestamp=" + ts + "&nonce=" + nonce, key)`，
  key 由随机串 `a` 的奇数位替换 Base64 密钥字符得到；同时带 `nonce`、`timestamp`、
  `local_timestamp`、`version`、`a`、`sign` 六个 Header。
- **密码 RSA 加密**：`RSA/ECB/PKCS1Padding`，公钥与官方 APK 一致。
- **图片验证码**：服务端返回 `60061` 时下发验证码图片，输入后重新提交；
  「换一张」走 `m=user&a=checkVerifyImageCode`（POST，`type=1`）。
- **登录态保存**（`WhistleSession`）：`skey` 写 `whistlekey` Cookie（`.dlut.edu.cn`，14 天），
  `tgtinfo` 按域名逐个注入，`pword` 用于免密换票。
- **免密换票**（`checkCasService`）：票据超过一半寿命时用它换新票，不需要密码。

账号登录后官方 i大工会下线，这是学校单点登录的互斥行为，与官方 i大工 一致。

### 重大：玉兰卡完整页面可进入

之前玉兰卡 H5 一直跳 `errorPage`，根因不是服务端限制，而是**客户端检测未通过**：

- **原生桥注入**（`WhistleBridge`）：`whistle.js` 启动时会检查
  `window.__nativeWhistleProxy` 与 `window.JSNativeProxy`。
  这两个对象**只能由原生 `addJavascriptInterface()` 注入**，
  用 JS 伪造的普通对象会被 `configApp` 握手识破。
  桥内实现 `getVersion`（返回 `whistle_version`）、`checkJsApi`、
  `getNetworkType`、`getDeviceId`、`notifyUser`、`scanQRCode`、
  `startNativePage`、`closeWindow`、`setOrientation`、`httpRequestData`。
- **UA 策略修正**：不再硬编码假机型，改为
  `WebSettings.getDefaultUserAgent() + " weishao(3.3.12.75026)"`，
  避免 UA 机型与设备指纹不一致被风控。
- **弹窗拦截**：玉兰卡的「请使用微信客户端或i大工客户端进入」通过
  `WebChromeClient.onJsAlert` 弹出，现改为静默 `confirm()` 不显示。

进入后可用：余额、账户状态、有效期、扫一扫、虚拟卡、
自动充值、玉兰卡充值、查询遗失卡、查询流水（真实消费记录）、
电费充值、卡片挂失、修改限额、网费充值。

### 新增

- **玉兰卡原生详情页**：蓝色卡面显示余额、账户状态、有效期，含刷新余额与功能入口；
  余额优先走 `lightapp.m.dlut.edu.cn/api/library/library/ecard?verify=` 接口。
- **余额 H5 兜底**（`CardBalanceWebReader`）：无 `verify` 时挂一个移出屏幕的 WebView
  打开玉兰卡 H5，轮询读取页面文本用正则提取余额。
- **全部应用页**：内置 108 个真实校园服务，按分类分组、支持搜索、点击直达。
- **PC 页面自适应缩放**：内容宽度超出屏幕时按比例整体缩放，解决校园系统在手机上被裁切。

### 修复

- **免密登录对话框不弹出**：`finishLogin()` 设置对话框后立刻调用 `onSuccess()`
  导致页面被销毁，对话框来不及显示。
- **4xx 响应被误判为「连接服务器失败」**：`HttpURLConnection` 在 4xx/5xx 时
  `inputStream` 会抛异常，改为读 `errorStream`。
- **返回键直接退出应用**：改为「网页内后退 → 回到 App 上一页 → 首页 → 退出」。
- **换账号串号**：退出登录时完整清除凭证、Keystore 密钥、全部 Cookie 与缓存。
- **办事大厅业务跳转丢失**：`visitService?service_id=xxx` 需用带 `service_id`
  的完整地址作为 CAS service，否则会被重定向到办事大厅首页。
- **签名串字符错误**：`&timestamp` 被误写成 `×tamp`（HTML 实体 `&times;` 渲染所致），
  导致 `sign is invalid`。

### 其他

- 应用图标改为白底蓝图（矢量绘制，自适应图标）。

---

## v0.2.0 — 2026-11-30

### 新增
- **凭证自动恢复**：App 启动时从 Cookie 读回 `accessToken`，重启后不再要求重新登录
  - 修复 `CookieManager.getCookie()` 的 path 匹配问题：`accessToken` 的 path 不是 `/`，
    需要遍历 `/`、`/tp/`、`/tp/h`、`/sems-tp-nup/` 等多个路径才能读到
- **CASTGC 持久化**（`CookieKeeper`）：把 SSO 主票据从 session cookie 改写为 1 年有效期的持久化 cookie
- **三级 token 续期**（`AuthRenewer`）：
  1. prefs 中有且未过期 → 直接用
  2. Cookie 中有有效 token → 取回
  3. 用 CASTGC 向 portal 换新 token
- **401 自动重试**：接口返回失败时强制续期并重试一次
- **首页数据缓存**（`HomeCache`）：进程级缓存 + 3 分钟时效窗口 + 单飞合并并发请求
  - 解决「切换页面就重新加载」的体感问题
- **版本信息单一数据源**（`Version.kt`），「我的」页面自动显示版本号

### 优化
- 登录流程：token 读取加入 6 次重试（每次 400ms），避免 cookie 延迟写入导致读空
- 登录成功后自动清空首页缓存，确保切号后数据正确
- 环形进度圈文字垂直居中（补偿 `CircularProgressIndicator` 自身内边距）
- 课表页全面切换为 Material 3 语义色，支持深色模式
- 课表课程块配色重做：浅色模式深字浅底、深色模式亮字深底，对比度达标

### 修复
- 登录后 `accessToken` 被清空导致首页显示「未登录」
- 启动续期失败时误清 token
- 课表连堂课只渲染第一格、下方留空的问题
- 课表列与表头错位（`padding` 改为 `Spacer` 精确占位）

---

## v0.1.1 — 2026-11-29

### 新增
- **打通 i大工 apim 接口**（全部实测通过）
  - `getLearnweekbyDate` 当前教学周
  - `getClassbyUserInfo` 课表（含 `SKZC` 周次位图）
  - `getPassCard` 玉兰卡余额
  - `getWlzzList` 校园网流量与网费
  - `getMyCloudInfo` 校园网盘
  - `getBookNumber` 借阅数量
  - `getMyInfo` 用户信息
- **课表页**：12 节 × 7 天网格、周次滑动切换、点课程看详情、回到本周悬浮按钮
- **周次位图解析**：`SKZC` 是 24 位字符串，逐位标记该周是否有课，比起止周精确
- **首页重做为 Material Design 3**
  - 问候语 + 姓名同行显示
  - 玉兰卡 / 校园网 / 网盘 / 借书四类卡片，数据全部来自真实接口
  - 环形进度显示流量使用百分比
  - 卡片可点击查看详情
- **深色模式**（`IdutDarkColors` + `IdutTheme`），跟随系统自动切换
- **「我的」页重做**：头像 + 姓名学号学院 + 统计卡 + 分组设置 + 凭证状态

### 优化
- 同步数据不再跳转 WebView，改为纯后台接口请求
- 去掉卡片阴影，改为纯扁平设计
- 统一排版常量（`PagePadH` / `CardGapV` / `CardPadding` / `CardRadius`）
- 去掉卡片上多余的「查看详情」「›」等诱导交互提示

### 修复
- 课表混入往期学期课程（接口返回全部历史，需按 `KKXND` + `KKXQM` 过滤）
- 同一课程不同教师分段授课时被去重误删（去重键需包含 `SKZC`）
- 课程块颜色混乱：改为按课程名顺序分配，同课同色、异课异色
- 智能类型转换失败（`snapshot` 为委托属性时的 Kotlin 限制）

---

## v0.1.0 — 2026-11-29

### 新增
- 项目初始化：Android + Jetpack Compose + Material 3
- WebView 登录页，复用学校 CAS 统一身份认证
- Cookie 会话管理（`SessionManager`）
- 底部导航：首页 / 应用 / 课表 / 我的
- 应用页：常用校园服务入口聚合
- 接口记录器（`ApiRecorder`）与网络记录器（`NetRecorder`），便于调试

### 已知限制
- 只有框架和登录，未接入任何真实数据接口
- 首页数据为占位示例

---
