// 设置 › 宠物 (dsh-go 的设计与写法): which pet (with live previews), its size,
// quiet mode, the overlay's group, and Agent 控制 (MCP).
// Entry: [PetEntryTile] on the settings index.

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../l10n/l10n.dart';
import '../../pets/pet_library.dart';
import '../../pets/pet_prefs.dart';
import '../../pets/pet_state.dart';
import '../common/expand_reveal.dart';
import '../settings/settings_widgets.dart';
import '../shell/page_frame.dart';
import '../theme/app_icons.dart';
import 'mcp_settings_section.dart';
import 'pet_custom_size.dart';
import 'pet_overlay_settings_section.dart';
import 'pet_picker.dart';

/// 设置 › 宠物: the chosen pet (or 不显示) on the right; opens [PetSettingsPage].
class PetEntryTile extends ConsumerWidget {
  const PetEntryTile({super.key, this.tint = 0});

  /// The hub group's hue.
  final int tint;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final id = ref.watch(petPrefsProvider.select((p) => p.packId));
    final packName = id == noPetId ? null : ref.watch(petPackProvider(id)).value?.name;
    final name = AppLocale.isEnglish ? petNames[id] ?? packName ?? id : packName ?? petNames[id] ?? id;
    return SettingsTile(
      icon: AppIcons.pet,
      tint: tint,
      spot: SettingsIndex.entry(SettingsPageId.pets),
      value: Text(name),
      onTap: () => PetSettingsPage.open(context),
    );
  }
}

/// 宠物设置.
class PetSettingsPage extends ConsumerWidget {
  const PetSettingsPage({super.key});

  static Future<void> open(BuildContext context) =>
      Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => const PetSettingsPage()));

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = context.l10n;
    final prefs = ref.watch(petPrefsProvider);
    final notifier = ref.read(petPrefsProvider.notifier);
    return AppPage.list(
      title: l10n.botsPets,
      children: [
        SettingsSection(
          footer: Text(l10n.botsPetImportSource),
          children: const [PetPicker(importable: true)],
        ),
        ExpandReveal(
          open: prefs.enabled,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              SettingsSection(
                children: [
                  SettingsSegmentTile<PetSize>(
                    spot: Spots.petSize,
                    segments: [for (final s in PetSize.values) PillSegment(s, s.label)],
                    selected: prefs.size,
                    onChanged: (s) => unawaited(notifier.setSize(s)),
                  ),
                  ExpandReveal(open: prefs.size == PetSize.custom, child: const PetCustomSizePanel()),
                ],
              ),
              SettingsSection(
                title: l10n.botsPetInteractGroup,
                children: [
                  SettingsSwitchTile(
                    spot: Spots.petQuiet,
                    subtitle: l10n.botsPetQuietSubtitle,
                    value: prefs.quiet,
                    onChanged: (v) => unawaited(notifier.setQuiet(v)),
                  ),
                  SettingsSwitchTile(
                    title: l10n.botsPetAutoTuck,
                    subtitle: l10n.botsPetAutoTuckSubtitle,
                    value: prefs.autoTuck,
                    onChanged: (v) => unawaited(notifier.setAutoTuck(v)),
                  ),
                  SettingsSwitchTile(
                    title: l10n.botsPetRoam,
                    subtitle: l10n.botsPetRoamSubtitle,
                    value: prefs.roamEnabled,
                    onChanged: (v) => unawaited(notifier.setRoamEnabled(v)),
                  ),
                ],
              ),
              // App 外显示 (the overlay).
              const PetOverlaySettingsSection(),
              // Agent 控制（MCP）.
              const McpSettingsSection(),
            ],
          ),
        ),
      ],
    );
  }
}
