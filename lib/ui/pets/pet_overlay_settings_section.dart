// 宠物设置 › 「App 外显示」: the switch (our pet lives in the system overlay,
// so this is the master switch), 闲着时变淡, and 「立即显示」 while hidden.
// State lives natively (PetPrefs + PetOverlayService), reached through PetBridge.

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../l10n/l10n.dart';
import '../../pets/pet_bridge.dart';
import '../../pets/pet_prefs.dart';
import '../common/expand_reveal.dart';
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

  /// On; without the permission, system settings first and the native side
  /// resolves the pending request when the activity comes back.
  Future<void> _turnOn() async {
    // 现查权限，不用页面里缓存的快照：用户可能刚在系统设置里授权完。
    final canHost = await PetBridge.canHost();
    if (!canHost) {
      await PetBridge.openPermissionSettings();
      return;
    }
    await PetBridge.requestNotificationPermission();
    if (!mounted) return;
    await ref.read(petPrefsProvider.notifier).setOverlayEnabled(true);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = context.l10n;
    final prefs = ref.watch(petPrefsProvider);
    if (!prefs.loaded) return const SizedBox.shrink();
    final notifier = ref.read(petPrefsProvider.notifier);
    final on = prefs.overlayEnabled;
    final now = DateTime.now();
    final hidden = prefs.hiddenAt(now) ? prefs.hiddenUntil : null;
    final refused = on && !prefs.canHost;
    return SettingsSection(
      children: [
        SettingsSwitchTile(
          spot: Spots.petOutsideApp,
          subtitle: refused
              ? l10n.botsPetNotAuthorized
              : (!on && !prefs.canHost ? l10n.botsPetNeedPermission : null),
          value: on,
          onChanged: (v) {
            // 已开启但没授权时，这一下也算「去授权」，不是关掉。
            if (!v && on && prefs.canHost) {
              unawaited(notifier.setOverlayEnabled(false));
            } else {
              unawaited(_turnOn());
            }
          },
        ),
        ExpandReveal(
          open: on,
          child: SettingsSwitchTile(
            spot: Spots.petOverlayFade,
            subtitle: l10n.botsPetFadeIdleHint,
            value: prefs.fade,
            onChanged: (v) => unawaited(notifier.setFade(v)),
          ),
        ),
        if (hidden != null)
          ExpandReveal(
            open: on,
            child: SettingsTile(
              title: l10n.botsPetShowNow,
              value: Text(l10n.botsPetHiddenUntil(_clock(hidden))),
              chevron: false,
              onTap: () => unawaited(notifier.unhide()),
            ),
          ),
      ],
    );
  }

  static String _clock(DateTime t) => '${t.hour}:${t.minute.toString().padLeft(2, '0')}';
}
