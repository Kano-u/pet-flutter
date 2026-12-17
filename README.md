# 小鲸鱼 · pet-flutter

独立 Android 桌宠的 Flutter 版：App 内 UI 完全照搬 `D:\2\dsh-go` 的设计体系与宠物页面；
悬浮窗桌宠本体、宠物包引擎与 MCP server 直接复用 `D:\2\pet` 的 Kotlin 实现（未改动）。

## 结构

```
lib/                                  Flutter UI
├─ main.dart / app.dart               入口、MaterialApp、明暗与配色切换
├─ l10n/l10n.dart                     中文文案（tool/gen_l10n.py 生成，取自 dsh-go 的 app_zh.arb + tool/extra_zh.json）
├─ themes/ + ui/theme/                dsh-go 设计系统：OKLCH 配色、GlassSurface、AppPage、AppIcons、AppMotion…
├─ ui/common/                         Pressable、SegmentedPill、AppSheet、ExpandReveal 等通用组件
├─ ui/settings/                       设置索引页、settings_widgets、index/spots、appearance/（外观页）
├─ ui/pets/                           宠物设置页：选择网格（实时预览）、自定义尺寸、悬浮窗、MCP
├─ pets/                              宠物包解析（pack.json / sheets / sprite）与原生桥接客户端
├─ state/appearance_state.dart        配色 / 明暗模式（shared_preferences）
└─ feel/feel.dart                     触感（dsh-go feel 的精简版，底层 HapticFeedback）

android/app/src/main/kotlin/com/deepy/pet_flutter/
├─ PetPlugin.kt                       Dart ↔ 原生桥（channel `deepy/pet`）
├─ MainActivity.kt                    生命周期钩子 + 注册插件
├─ DynamicColorPlugin.kt              Android 12+ 壁纸取色（channel `deepy/dynamic_color`）
├─ overlay/                           悬浮窗界面（扇形长按菜单 / 气泡 / 隐藏目标移植自 dsh-go）
├─ pet/ mcp/ data/                    自 D:\2\pet 原样搬来的引擎（仅改包名）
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
flutter test                                   # 171 项：配色对比度守卫、图标守卫、三页浅/深 golden
flutter build apk --debug                      # 或 --release
cd android && ./gradlew.bat :app:testDebugUnitTest   # 38 项引擎单测（MCP 协议/http、状态机、交互规则）
```

golden 更新：`flutter test --update-goldens test/settings/golden_test.dart`，生成后看图。

## 原生桥（`deepy/pet`）

| 方法 | 说明 |
|---|---|
| `prefs.get` | 返回 PetPrefs 快照：packId / sizeKey / customDp / quiet / fade / autoTuck / roamEnabled / overlayEnabled / agentEnabled / hiddenUntil / canHost / mcp 状态 |
| `prefs.set` `{key, value}` | 写单键并执行副作用，返回新快照；key 含 `unhide` |
| `packs.list` | 内置 + 导入包（带 pack.json 原文） |
| `packs.sheet` `{id, name}` | 序列帧 PNG 字节（内置读 assets，导入读 filesDir） |
| `packs.import` `bytes` | 交给 `PetImporter` 校验安装，返回 ok / id / name / replaced / error |
| `packs.delete` `{id}` | 删除导入包 |
| `overlay.canHost` / `overlay.openPermissionSettings` / `overlay.requestNotificationPermission` | 悬浮窗授权流程 |
| `app.setForeground` | 兼容保留；前台状态由 Activity 生命周期驱动 |

原生 → Dart：`prefsChanged`（快照推送）、`scrollTarget`（悬浮窗长按菜单「换宠物 / 宠物设置」打开宠物页）。

## 来源与许可

- UI 设计系统与宠物页面移植自 [dsh-go](../dsh-go)（AGPL-3.0），原文件头与出处注释保留。
- 悬浮窗引擎、宠物包校验与 MCP server 来自 [pet](../pet)。
