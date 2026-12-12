# DESIGN.md — iDUT 设计规范

> **改 UI 之前先读这份文件。**
> 这里的每个数值都是能为之辩护的有意选择，不是随手写的。

参考来源：Apple《Designing Fluid Interfaces》(WWDC 2018)、《Principles of Great Design》、
《The Details of UI Typography》(WWDC 2020)；Emil Kowalski 设计工程哲学。

---

## 一、动效（Motion）

### 1.1 先问：这个该不该动？

**频率决定一切。** 按用户一天看到它的次数判断：

| 频率 | 决定 |
| --- | --- |
| 每天 100+ 次（返回、Tab 切换、列表行、页面路由） | **不要动画。永远不要。** |
| 每天几十次（悬停、频繁开关、列表展开） | 去掉，或做到几乎察觉不到 |
| 偶尔（弹窗、抽屉、Toast、设置） | 标准动画 |
| 罕见 / 首次（引导、成功、空状态） | 这里是「惊喜预算」该花的地方 |

> 键盘触发的动作**绝对不能有动画**。用户一天触发几百次，
> 动画会让它变慢、像在等系统。Raycast 就没有开关动画 —— 那才是对的。

### 1.2 再问：它为什么动？

必须能说成下面五种之一，**说不出来就不要做**：

- **反馈** — 界面听到了用户（按钮按下缩放）
- **空间一致性** — 东西从哪来、往哪去（抽屉从触发按钮处展开）
- **状态指示** — 让状态变化可读（按钮变形、折叠展开）
- **防止跳变** — 内容凭空出现/消失，需要用动效搭桥
- **解释** — 演示功能怎么用（仅限引导/营销）

「因为好看」不在这个名单里。在经常见到的元素上，这是不做的理由。

### 1.3 缓动曲线

**永远不要用 `ease-in`** —— 它开始慢，而开始的那一下正是用户最关注的时刻。
同样 200ms，`ease-out` 感觉比 `ease-in` 快。

| 场景 | 曲线 |
| --- | --- |
| 进场 / 退场 | `EaseOut` |
| 屏幕上移动 / 变形 | `EaseInOut` |
| 悬停 / 颜色变化 | `EaseInOut`（轻） |
| 恒定运动（进度条、跑马灯） | `Linear` |
| 默认 | `EaseOut` |

Compose 里内置的 `FastOutSlowInEasing` 偏弱。需要更强的曲线时用：

```kotlin
// 强 ease-out：UI 进出场用这个
val EaseOutStrong = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

// 强 ease-in-out：屏幕上移动
val EaseInOutStrong = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)

// iOS 风格抽屉曲线
val EaseDrawer = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
```

### 1.4 时长

| 元素 | 时长 |
| --- | --- |
| 按钮按压反馈 | 100–160ms |
| Tooltip、小弹层 | 125–200ms |
| 下拉、选择器 | 150–250ms |
| 模态、抽屉 | 200–500ms |

**UI 动画必须在 300ms 以内。** 模态、抽屉、Toast 是明确的例外。
180ms 的下拉比 400ms 的感觉更跟手。

### 1.5 弹簧（gesture 驱动时用）

Apple 把物理三件套（mass/stiffness/damping）换成了两个设计师友好的参数：

- **Damping ratio** — 控制过冲。`1.0` = 临界阻尼，不弹；`< 1.0` = 会弹
- **Response** — 多快到达目标（秒）。这不是「时长」，弹簧没有固定时长

Apple 实际在用的数值：

| 交互 | Damping | Response |
| --- | --- | --- |
| 移动 / 重排（如画中画） | `1.0` | `0.4` |
| 旋转 | `0.8` | `0.4` |
| 抽屉 / 面板 | `0.8` | `0.3` |

**默认用 damping `1.0`**，只在手势本身带了惯性（拖拽松手、快速滑动）时才加到 `0.8`。
一个刚淡入的菜单不该弹；一个被甩出去的卡片该弹。

Compose 对应写法：

```kotlin
// 默认：不弹
spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)

// 手势惯性：轻微弹
spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)

// 当前项目在用的（可继续，damping 0.85 略弹，适合进度条这类"活着"的元素）
spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow)
```

### 1.6 进场与退场

- **退场必须走和进场同一条路。** 从右边滑进来的面板，必须往右边退出。
  从右边进来、从底部出去会让人失去方向感。
- **退场要同时、更短、更简单。** 不要反向交错退出 —— 用户已经决定离开了。
- **非对称时长**：用户在决策的环节慢（长按确认 2s linear），
  系统的响应快（松手回弹 200ms ease-out）。
- **永远不要从 `scale(0)` 开始。** 现实里没有东西从「无」中出现。
  最低从 `0.95` 起，配合透明度。

```kotlin
scale = animateFloatAsState(
    targetValue = if (visible) 1f else 0.95f,
    animationSpec = tween(200, easing = EaseOutStrong)
)
alpha = animateFloatAsState(
    targetValue = if (visible) 1f else 0f,
    animationSpec = tween(200, easing = EaseOutStrong)
)
```

### 1.7 弹层必须从触发它的位置展开

popover / 下拉 / tooltip 的锚点应该是**触发它的元素**，不是屏幕中心。
**模态框除外** —— 它不挂在任何触发元素上，保持居中。

### 1.8 可中断

用户必须能在动画中途抓住它并反向。
- **不要用 `keyframes` 做可能被反复触发的东西** —— 它会从零重新开始
- 用 `tween` 或 `spring`，它们会从当前值重新定向

### 1.9 交错入场

多个元素一起入场时，给它们错开的延迟（30–80ms），**总时长控制在 300ms 内**。
超过 8 个元素只交错前几个，剩下的跟着最后一个一起出现 —— 别让第 20 个等 20 倍延迟。

**延迟必须非均匀。** 每个元素延迟一样，整组看起来像节拍器。

---

## 二、字体

### 2.1 字号阶梯（`IOSDesign`）

| Token | 字号 / 行高 / 字距 / 字重 | 用途 |
| --- | --- | --- |
| `LargeTitle` | 30 / 36 / -0.5 / SemiBold | 页面大标题 |
| `Title1` | 28 / 34 / +0.36 / Bold | 二级标题 |
| `Title2` | 22 / 28 / -0.26 / SemiBold | 卡片标题 |
| `Title3` | 20 / 25 / -0.45 / SemiBold | 区块标题 |
| `Headline` | 17 / 22 / -0.41 / SemiBold | 强调正文 |
| `Body` | 17 / 22 / -0.41 / Normal | 正文 |
| `Callout` | 16 / 21 / -0.32 / Normal | 次要正文 |
| `Subhead` | 15 / 20 / -0.24 / Normal | 辅助信息 |
| `Footnote` | 13 / 18 / -0.08 / Normal | 说明文字 |
| `Caption1` | 12 / 16 / 0 / Normal | 极小注释 |
| `Caption2` | 11 / 13 / +0.07 / Normal | 标签 |

### 2.2 字距随字号变化，不能定死一个值

大字要**负字距**（字越大，读起来越散），小字要**微正字距**（可读性）。
上面表格里的值已经是这个规律，**直接用 token，不要手写字号**。

### 2.3 行高随字号反向变化

大标题紧（1.2 倍），正文松（1.3 倍）。

### 2.4 层级靠「字重 + 字号 + 行高」三者，不靠字号单打

想要强调时优先加字重 —— 它增加存在感但不占更多空间。

---

## 三、颜色

| 名称 | 值 | 用途 |
| --- | --- | --- |
| `Blue` | `0xFF007AFF` | 品牌蓝，全局强调色 |
| `Green` | `0xFF34C759` | 成功、已完成 |
| `Red` | `0xFFFF3B30` | 错误、危险 |

**规则：**

- 页面强调色统一用 `IOSDesign.Blue`。不要为了某个功能另开一套色（校园跑曾试过绿色，已回退）
- 文字颜色只用 `labelColor()` / `secondaryLabelColor()` / `tertiaryLabelColor()`，**不要写死灰**
- 深色模式必须验证。任何新增色都要在浅色、深色下各看一遍

---

## 四、表面与材质

- 卡片圆角：`IOSDesign.RadiusCard`（26dp）
- 卡片间距：12dp；页面左右内边距：16dp
- 玻璃材质统一走 `CapsuleButton` / `GlassPill`，**不传 backdrop 时会退化成近乎透明的安全玻璃**，
  在浅色页面上几乎看不见 —— 需要可见玻璃就必须提供采样源

### 4.2 半透明遮罩必须强制离屏合成（血泪）

**Jetpack Compose 默认关闭 alpha 合成。**

```kotlin
// ❌ 渐变「不存在」—— 看起来完全没效果
Box(Modifier.height(150.dp).background(Brush.verticalGradient(...)))

// ✅ 必须显式开启
Box(
    Modifier
        .height(150.dp)
        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .background(Brush.verticalGradient(...))
)
```

**现象**：渐变代码完全正确，参数也对，但屏幕上就是看不到渐变。

**原因**：没有 alpha 合成时，半透明层的混合结果和预期完全不同。
不是"渐变太弱"，是**根本没画出来**。

**为什么有的页面看起来没事**：如果外层有 Haze 的 `hazeSource()`、
或任何 `graphicsLayer(compositingStrategy = Offscreen)`，
整棵子树会被渲染到离屏缓冲，顺带开启了合成。
但这属于「碰巧生效」—— 多套一层 `Box` 就可能断开。
**不要依赖外层，自己显式开。**

参考：https://stackoverflow.com/q/66762472

---

### 4.1 `layerBackdropReal` 的使用限制（血泪）

**绝对不能挂在可滚动的容器上。** 会触发 hwui 渲染递归，直接崩溃。

正确做法 —— 页面根节点用 `Box`，底层放一个**固定不滚动**的层作采样源：

```kotlin
Box(Modifier.fillMaxSize()) {
    Box(
        Modifier.matchParentSize()
            .background(pageBackground())
            .layerBackdropReal(pillBackdrop)   // 固定层，不滚动
    )
    Column(Modifier.verticalScroll(rememberScrollState())) {
        CapsuleButton(backdrop = pillBackdrop, ...)
    }
}
```

---

## 五、图标与点击区

- 图标本体：`IOSDesign.IconGlyph`（26dp）
- 图标底座：`IOSDesign.IconBox`（46dp）
- **点击区不小于 44×44dp**。视觉上小就用透明 padding 撑大，不要放大图形本身

---

## 六、反馈

### 6.1 按下的反馈

**必须在按下瞬间就响应，不是松手才响应。**

```kotlin
val pressed by interactionSource.collectIsPressedAsState()
val scale by animateFloatAsState(
    targetValue = if (pressed) 0.97f else 1f,
    animationSpec = tween(140, easing = EaseOutStrong)
)
```

缩放幅度 `0.95–0.98`，太夸张会显得廉价。

### 6.2 三段反馈：进度 → 结果 → 消失

给用户的信息永远要回答：「现在怎样了」。

### 6.3 减少动效（系统设置）

用户的「减少动画」开关不是「完全不动」，而是**更温和的替代**：
保留透明度/颜色变化，去掉位移和缩放。

---

## 七、文案

- **具体胜过笼统。** 导航项按其内容命名，而非模糊的伞形词
- **不写重复的说明。** 如果进度条已经表示了目标，就不要再写「目标 3000 米」
- **状态文案要有区分度。** 「未起跑」和「0 米」是两个不同状态，不能混用
- **错误信息要可操作。** 「登录已过期」后面要跟怎么办

---

## 八、可访问性

- 深色 / 浅色各验证一遍
- 降低动效设置要响应
- 触控目标 ≥ 44dp
- 不靠颜色单独传达信息（错误要有图标或文字，不只是变红）

---

## 九、本文件的维护

每次用户纠正了一个设计判断，把**规则 + 为什么**写进这里，并注明日期和原话。

格式：

```md
- **规则内容（要有具体数值或 token）**
  Why: 为什么这么做
  <!-- 2026-12-05: "用户原话" -->
```

**没有原因的规则是无效的** —— 下一个人会把它套用到不适用的地方。
如果不知道原因，标 `*inferred*` 并去问。

---

## 附：检查清单（提交 UI 改动前过一遍）

- [ ] 这个动画有明确目的（五种之一）吗？
- [ ] 频率够低，值得加动画吗？
- [ ] 缓动是 `ease-out` 或强曲线，不是 `ease-in` 吗？
- [ ] UI 时长在 300ms 内（模态/抽屉除外）吗？
- [ ] 进场退场走同一条路吗？
- [ ] 没有从 `scale(0)` 开始吗？
- [ ] 用了 `IOSDesign` 的 token，没有手写字号/颜色吗？
- [ ] 深色模式验证过吗？
- [ ] 触控目标 ≥ 44dp 吗？
- [ ] 玻璃材质没有挂在滚动容器上吗？
