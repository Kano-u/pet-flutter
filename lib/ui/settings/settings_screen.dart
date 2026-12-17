// 设置首页：外观（宠物、配色）、关于。写法与视觉沿用 dsh-go 的设置索引页
// （分组卡片、tinted 图标、spot 定位），只保留本 App 用得到的几组。

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../l10n/l10n.dart';
import '../pets/pet_settings_page.dart';
import '../shell/page_frame.dart';
import '../theme/app_icons.dart';
import '../theme/theme.dart';
import 'appearance/appearance_page.dart';
import 'settings_widgets.dart';

/// One hue per group on the hub: rows of a group share it.
abstract final class SettingsHues {
  static const appearance = 1;
  static const help = 7;
}

/// The app's version as shown in 关于 (kept in step with pubspec.yaml).
const appVersionLabel = '1.0.0';

class SettingsScreen extends ConsumerWidget {
  const SettingsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = context.l10n;
    final theme = Theme.of(context);
    return AppPage.list(
      title: l10n.commonSettings,
      // 首页：没有上一页，不留返回键位。
      leading: const SizedBox(width: 44),
      children: [
        SettingsSection(
          title: l10n.hubSettingsAppearance,
          children: const [
            PetEntryTile(tint: SettingsHues.appearance),
            AppearanceEntryTile(tint: SettingsHues.appearance),
          ],
        ),
        SettingsSection(
          title: l10n.aboutTitle,
          children: [
            SettingsTile(
              icon: AppIcons.info,
              tint: SettingsHues.help,
              title: l10n.aboutVersion,
              value: Text(appVersionLabel, style: AppType.tabular(theme.textTheme.bodyMedium!)),
            ),
            SettingsTile(
              icon: AppIcons.info,
              tint: SettingsHues.help,
              title: l10n.aboutCredit,
            ),
          ],
        ),
      ],
    );
  }
}
