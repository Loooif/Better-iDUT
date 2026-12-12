# AGENTS.md

给 AI 代理和开发者读的项目约定。

## 改 UI 之前

**先读 [DESIGN.md](DESIGN.md)。** 里面有动效决策框架、缓动曲线、时长表、
字体阶梯、颜色 token 和踩过的坑。不改 UI 可以跳过。

## 项目速览

- **平台**：Android，Kotlin + Jetpack Compose
- **包名**：`com.dlut.idut`
- **设计语言**：仿 iOS（见 `ui/theme/IOSDesign.kt`、`ui/theme/LiquidGlass.kt`）
- **构建**：`./gradlew assembleDebug`，产物在 `app/build/outputs/apk/debug/`

## 目录约定

```
app/src/main/java/com/dlut/idut/
  ui/          页面与组件（Screen 后缀为整页）
  ui/theme/    设计 token、玻璃材质、主题
  sports/      体育平台（校园跑、体质测评）
  data/        数据层（服务列表、缓存）
```

## 硬性约束

1. **不要手写字号和颜色** —— 用 `IOSDesign` 里的 token
2. **`layerBackdropReal` 不能挂在可滚动容器上** —— 会崩溃，见 DESIGN.md §4.1
3. **改动前先读代码**，不要凭印象改
4. **每次改动都记 `UPDATE_LOG.md`** —— 写清改了什么、为什么

## 平台相关的坑

体育平台（`sports/`）有三个必须知道的事：

- 学校下发的 `mobileCheckJump` 是**官方 App 的验证跳转**，不指向具体页面。
  真实地址是固定的 `/mobilenew/#/physica`（体质测评）和 `/mobilenew/#/extExercise`（校园跑）
- 页面地址在 `mobilenew` 下，**不是** `mobile`
- 校外必须走 WebVPN（`SportsPlatform.webVpnUrl()`），校内可直连 `202.118.65.138:8081`
