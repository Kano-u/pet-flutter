// 宠物设置 › 显示: the overlay-permission entry, 闲着时变淡, and 「立即显示」
// while hidden. The pet is on whenever a pack (not 不显示) is chosen; the
// native side starts/stops the overlay for it. State lives natively
// (PetPrefs + PetOverlayService), reached through PetBridge.

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../l10n/l10n.dart';
import '../../pets/pet_bridge.dart';
import '../../pets/pet_prefs.dart';
import '../settings/settings_widgets.dart';

class PetOverlaySettingsSection extends ConsumerStatefulWidget {
  const PetOverlaySettingsSection({super.key});

  @override
  ConsumerState<PetOverlaySettingsSection> createState() => _PetOverlaySettingsSectionState();
}

class _PetOverlaySettingsSectionState extends ConsumerState<PetOverlaySettingsSection> {
  late final AppLifecycleListener _lifecycle;

  @override
  void initState() {
    super.initState();
    // Back from system settings: re-read (the permission or the overlay state may have changed).
    _lifecycle = AppLifecycleListener(onResume: () => unawaited(ref.read(petPrefsProvider.notifier).refresh()));
  }

  @override
  void dispose() {
    _lifecycle.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = context.l10n;
    final prefs = ref.watch(petPrefsProvider);
    if (!prefs.loaded || !prefs.enabled) return const SizedBox.shrink();
    final notifier = ref.read(petPrefsProvider.notifier);
    final now = DateTime.now();
    final hidden = prefs.hiddenAt(now) ? prefs.hiddenUntil : null;
    return SettingsSection(
      children: [
        if (!prefs.canHost)
          SettingsTile(
            title: l10n.botsPetNeedPermission,
            onTap: () => unawaited(PetBridge.openPermissionSettings()),
          ),
        SettingsSwitchTile(
          spot: Spots.petOverlayFade,
          subtitle: l10n.botsPetFadeIdleHint,
          value: prefs.fade,
          onChanged: (v) => unawaited(notifier.setFade(v)),
        ),
        if (hidden != null)
          SettingsTile(
            title: l10n.botsPetShowNow,
            value: Text(l10n.botsPetHiddenUntil(_clock(hidden))),
            chevron: false,
            onTap: () => unawaited(notifier.unhide()),
          ),
      ],
    );
  }

  static String _clock(DateTime t) => '${t.hour}:${t.minute.toString().padLeft(2, '0')}';
}
