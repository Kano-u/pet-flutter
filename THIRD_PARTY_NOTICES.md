# 第三方声明（Third-Party Notices）

本项目是「小鲸鱼」桌宠的 Flutter 版，界面与部分代码来自以下项目/素材：

| 项 | 来源 | 许可 | 用途 |
|---|---|---|---|
| dsh-go | https://github.com/ccch1mneyyy/dsh-go | AGPL-3.0（部分源文件头标注 Apache-2.0 / MIT，见文件内 SPDX） | `lib/themes/`、`lib/ui/theme/`、`lib/ui/common/`、`lib/ui/settings/appearance/`、`lib/ui/pets/` 等 UI 设计系统与宠物页面；`lib/ui/chat/dsh_ui/` 可视化回复渲染器；`lib/plugins/native/native_icons.dart`、`lib/ui_config/`；`android/.../DynamicColorPlugin.kt`；悬浮窗纯文字气泡与 dsh-ui 卡片样式 |
| deepy-pet | https://github.com/Kano-u/deepy-pet | 见该仓库 | `android/.../pet/ overlay/ mcp/ data/`：悬浮窗引擎（气泡渲染改由 Flutter 承载，MCP 扩展了可视化回复工具）、宠物包校验、状态机 |
| Phosphor Icons | https://phosphoricons.com | MIT | `assets/fonts/DshIcons.ttf`（Phosphor 子集，dsh-go 制作） |
| FloatingX | https://github.com/Petterpx/FloatingX | MIT | Android 悬浮窗容器库（`io.github.petterpx:floatingx-core` / `floatingx-system` 3.0.0）：宠物 / 长按菜单 / 拖拽隐藏目标 / 消息气泡窗口的 SystemHost 挂载、定位与生命周期 |

- 本项目自身许可见 `LICENSE`（AGPL-3.0）。
- Flutter / Dart 依赖（含 `gpt_markdown`、`intl` 等）许可见 `pubspec.lock` 及各包自带 `LICENSE`。
