# 第三方声明（Third-Party Notices）

本项目是「小鲸鱼」桌宠的 Flutter 版，界面与部分代码来自以下项目/素材：

| 项 | 来源 | 许可 | 用途 |
|---|---|---|---|
| dsh-go | https://github.com/ccch1mneyyy/dsh-go | AGPL-3.0（部分源文件头标注 MIT，见文件内 SPDX） | `lib/themes/`、`lib/ui/theme/`、`lib/ui/common/`、`lib/ui/settings/appearance/`、`lib/ui/pets/` 等 UI 设计系统与宠物页面，`android/.../DynamicColorPlugin.kt` |
| deepy-pet | https://github.com/Kano-u/deepy-pet | 见该仓库 | `android/.../pet/ overlay/ mcp/ data/`、`ui/UiKit.kt`：悬浮窗引擎、宠物包校验、MCP server |
| Phosphor Icons | https://phosphoricons.com | MIT | `assets/fonts/DshIcons.ttf`（Phosphor 子集，dsh-go 制作） |

- 本项目自身许可见 `LICENSE`（AGPL-3.0）。
- Flutter / Dart 依赖许可见 `pubspec.lock` 及各包自带 `LICENSE`。
