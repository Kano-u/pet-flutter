# 小鲸鱼 · pet-flutter

独立 Android 桌宠的 Flutter 版：App 内 UI 完全照搬 `D:\2\dsh-go` 的设计体系与宠物页面；
悬浮窗桌宠本体、宠物包引擎与 MCP server 基于 `D:\2\pet` 的 Kotlin 实现，消息弹窗（纯文字气泡 +
dsh-go 可视化回复 `dsh-ui` 卡片）改由独立 FlutterEngine 在透明悬浮窗中渲染。

## 结构

```
lib/                                  Flutter UI
├─ main.dart / app.dart               入口、MaterialApp、明暗与配色切换（main.dart 另有悬浮窗入口 overlayMain）
├─ overlay_main.dart                  第二个 FlutterEngine 入口：透明悬浮窗里的消息气泡/dsh-ui 卡片
├─ l10n/l10n.dart                     中文文案（tool/gen_l10n.py 生成，取自 dsh-go 的 app_zh.arb + tool/extra_zh.json）
├─ themes/ + ui/theme/                dsh-go 设计系统：OKLCH 配色、GlassSurface、AppPage、AppIcons、AppMotion…
├─ ui/common/                         Pressable、SegmentedPill、AppSheet、ExpandReveal 等通用组件
├─ ui/chat/dsh_ui/                    dsh-go 可视化回复渲染器（常用卡片：文本/指标/对比/步骤/常用图表/选项/测验/计时器/清单/live 卡）
├─ ui/pet_visual/                     悬浮窗消息宿主：纯文字气泡绘制 + dsh-ui 卡片 + 尺寸/回答通道
├─ ui/settings/                       设置索引页、settings_widgets、index/spots、appearance/（外观页）
├─ ui/pets/                           宠物设置页：选择网格（实时预览）、自定义尺寸、悬浮窗、MCP
├─ pets/                              宠物包解析（pack.json / sheets / sprite）与原生桥接客户端
├─ state/appearance_state.dart        配色 / 明暗模式（shared_preferences）
└─ feel/feel.dart                     触感（dsh-go feel 的精简版，底层 HapticFeedback）

android/app/src/main/kotlin/com/deepy/pet_flutter/
├─ PetPlugin.kt                       Dart ↔ 原生桥（channel `deepy/pet`）
├─ MainActivity.kt                    生命周期钩子 + 注册插件
├─ DynamicColorPlugin.kt              Android 12+ 壁纸取色（channel `deepy/dynamic_color`）
├─ overlay/                           悬浮窗：系统窗口统一由 FloatingX 的 SystemHost 承载；扇形长按菜单（新增「关闭桌宠」）/
│                                     隐藏目标移植自 dsh-go；PetVisualHost（第二 FlutterEngine + FlutterView 透明窗口，
│                                     channel `deepy/pet_visual`）；VisualReplies（卡片回答等待）
├─ pet/ mcp/ data/                    自 D:\2\pet 搬来的引擎，按 dsh-go 界面与可视化回复扩展了气泡/MCP
└─ assets/pets/                       3 个内置宠物包（deepy-whale / whale-girl / pink-fish）
```

状态真源是原生 `PetPrefs`（SharedPreferences 文件 `pet_prefs`）：Dart 通过 `PetBridge` 读快照、写单键，
原生负责副作用（刷新悬浮窗、起停服务与 MCP）并把新快照推回 Dart。

## 构建与测试

需要 Flutter stable（3.50+）与 Android SDK 36。国内镜像变量：

```bash
export PUB_HOSTED_URL=https://pub.flutter-io.cn
export FLUTTER_STORAGE_BASE_URL=https://storage.flutter-io.cn
```

```bash
flutter pub get
flutter analyze
flutter test                                   # 184 项：配色对比度守卫、图标守卫、golden、悬浮窗消息宿主
flutter build apk --debug                      # 或 --release
cd android && ./gradlew.bat :app:testDebugUnitTest   # 62 项引擎单测（MCP 协议/http、回答等待、状态机、交互规则、轮盘几何）
```

golden 更新：`flutter test --update-goldens test/settings/golden_test.dart`，生成后看图。

## 原生桥（`deepy/pet`）

| 方法 | 说明 |
|---|---|
| `prefs.get` | 返回 PetPrefs 快照：packId / sizeKey / customDp / quiet / fade / autoTuck / roamEnabled / agentEnabled / hiddenUntil / canHost / mcp 状态 |
| `prefs.set` `{key, value}` | 写单键并执行副作用，返回新快照；key 含 `unhide` |
| `packs.list` | 内置 + 导入包（带 pack.json 原文） |
| `packs.sheet` `{id, name}` | 序列帧 PNG 字节（内置读 assets，导入读 filesDir） |
| `packs.import` `bytes` | 交给 `PetImporter` 校验安装，返回 ok / id / name / replaced / error |
| `packs.delete` `{id}` | 删除导入包 |
| `overlay.openPermissionSettings` | 打开系统悬浮窗授权页（选宠物时未授权会自动打开） |

原生 → Dart：`prefsChanged`（快照推送）、`scrollTarget`（悬浮窗长按菜单「换宠物 / 宠物设置」打开宠物页）。

桌宠没有单独的「App 外显示」开关：选择任意宠物包即开启（自动申请悬浮窗权限并启动服务），选择「不显示」即关闭；
开启后悬浮窗在包括本 App 在内的所有应用之上显示，不再按 App 前后台隐藏。
长按桌宠的扇形轮盘里有四项：换宠物、隐藏一会、宠物设置和「关闭桌宠」（直接停止悬浮窗并关闭服务/MCP）。

## 悬浮窗消息与可视化回复（`deepy/pet_visual`）

桌宠说的每一句话（本地随机反应、MCP `pet_say`）和 dsh-go 的 `dsh-ui` 卡片都由第二个 FlutterEngine
（入口 `overlayMain`）在桌宠旁的可调尺寸透明悬浮窗里渲染，保持与 App/dsh-go 同一套主题与组件：

- 纯文字气泡：Flutter 版 dsh-go `BubbleView`（雾蓝渐变、主色光泽、发丝边、圆角水滴尾巴、柔和投影、
  15sp、最多 6 行）；轻点气泡即可关闭，新消息只做轻微放大（不动透明度，避免后台停帧时卡在半透明）。
- 可视化回复：从 dsh-go 移植的 `dsh-ui` 常用卡片——文本 / 指标 / 对比 / 步骤 / 提示条、常用图表
  （bar / hbar / line / area / donut / scatter / radar / gauge / heatmap 等）、选项 / 确认、quiz /
  timer / countdown / checklist、公式与输入等本地交互卡。每张卡片/选项/图表悬浮窗右上角都有一个「×」关闭键，
  点一下直接收起当前弹窗；纯文字气泡轻点关闭。悬浮窗没有页面背景可采样，卡片/气泡改用
  `DshSurfaces.forOverlay` 的不透明表面。暂不支持 `dsh-app` HTML 小应用、全屏放大、
  长按存图分享与插件 genui 视图。
- `countdown` 的 `until` 容错解析 ISO 8601、`YYYY/M/D H:mm`、`YYYY年M月D日 HH:mm`、`今天/明天/后天 HH:mm`、
  纯 `HH:mm` 与 Unix 秒/毫秒时间戳；只给 `seconds` / `minutes` / `duration`（数字或 `"5m"`、`"1h30m"` 等）
  时按倒计时（down）处理。
- 窗口位置由原生 `PetOverlayEngine` 根据宠物画面与安全区计算；纯文字气泡可轻点关闭，卡片可点选，
  输入框聚焦时窗口切为可聚焦并允许输入法。
- 独立悬浮窗引擎没有 Activity 生命周期，默认停在 `detached`（`SchedulerBinding.framesEnabled = false`）：
  App 在后台时，点选项/收到回复后的 `setState` 不会出帧，界面要等下一次原生重排才刷新。宿主在就绪时通过
  `LifecycleChannel.appIsResumed()` 把它标为 `resumed`，保证卡片选中态与显示动画即时重绘。
- MCP 工具：
  - `pet_show_view`：`source` 为 dsh-ui JSON 或带 ```` ```dsh-ui ```` 围栏的文本（≤16 KiB UTF-8），
    `ttlSeconds` 1–300（默认 30）；显示前先在 Dart 端解析校验，通过才返回
    `displayed: true` / `cardId` / `expiresInMs`；不可显示时返回 `displayed: false` 与
    `reason`（`invalid` / `quiet` 等）、`detail`（如 `view.children[0].until：…`）或 `visibilityReason`，
    不会覆盖当前正在显示的气泡/卡片。
  - `pet_wait_reply`：等待用户点选项 / 确认 / 表单提交，`cardId` 可选、`timeoutSeconds` 0–60
    （默认 30）；回答文本沿用 dsh-go 的 `[dsh-ui reply]` 格式返回。
  - `pet_get_state`：气泡带 `view` 标记，并返回最近一次卡片回答 `lastReply`。

## 来源与许可

- UI 设计系统、宠物页面与 `dsh-ui` 渲染器移植自 [dsh-go](../dsh-go)（AGPL-3.0；dsh-ui 部分文件头标注
  Apache-2.0/MIT），原文件头与出处注释保留。
- 悬浮窗引擎、宠物包校验与 MCP server 基于 [pet](../pet) 扩展。
- 悬浮窗容器（宠物窗口 / 长按轮盘 / 拖拽隐藏目标 / 二阶 Flutter 消息气泡窗口）使用
  [FloatingX 3](https://github.com/Petterpx/FloatingX) 的 `SystemHost`（`floatingx-core` + `floatingx-system`，MIT）。
