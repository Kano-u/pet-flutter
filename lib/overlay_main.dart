// 第二个 FlutterEngine 的入口：桌宠消息悬浮窗（纯文字气泡 + dsh-ui 卡片）。
// 由原生 PetVisualHost 在悬浮窗服务启动时预热；主 App 的 main.dart 不受影响。

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'l10n/l10n.dart';
import 'state/appearance_state.dart';
import 'ui/pet_visual/pet_visual_host.dart';
import 'ui/theme/theme.dart';

Future<void> runOverlayMain() async {
  WidgetsFlutterBinding.ensureInitialized();
  final appearance = await _loadAppearance();
  runApp(ProviderScope(child: PetOverlayApp(initial: appearance)));
}

@immutable
class OverlayAppearance {
  const OverlayAppearance({this.mode = ThemeMode.system, this.accent = AppAccent.mist});

  final ThemeMode mode;
  final AppAccent accent;

  @override
  bool operator ==(Object other) => other is OverlayAppearance && other.mode == mode && other.accent.id == accent.id;

  @override
  int get hashCode => Object.hash(mode, accent.id);
}

Future<OverlayAppearance> _loadAppearance() async {
  try {
    final prefs = await SharedPreferences.getInstance();
    final mode = ThemeMode.values.asNameMap()[prefs.getString('theme_mode')] ?? ThemeMode.system;
    final source = AccentSource.values.asNameMap()[prefs.getString('appearance.accent_source')] ?? AccentSource.preset;
    final preset = AppAccent.preset(prefs.getString('appearance.preset'));
    final accent = switch (source) {
      AccentSource.preset => preset,
      AccentSource.custom => AppAccent.derive(
        Color(prefs.getInt('appearance.custom_color') ?? AppearanceSettings.defaultCustom),
      ),
      // 悬浮窗不接壁纸取色通道，跟随壁纸时退回预设。
      AccentSource.wallpaper => preset,
    };
    return OverlayAppearance(mode: mode, accent: accent);
  } catch (_) {
    return const OverlayAppearance();
  }
}

class PetOverlayApp extends StatefulWidget {
  const PetOverlayApp({super.key, required this.initial});

  final OverlayAppearance initial;

  @override
  State<PetOverlayApp> createState() => _PetOverlayAppState();
}

class _PetOverlayAppState extends State<PetOverlayApp> {
  late OverlayAppearance _appearance = widget.initial;
  bool _reloading = false;

  Future<void> _reload() async {
    if (_reloading) return;
    _reloading = true;
    try {
      final next = await _loadAppearance();
      if (mounted && next != _appearance) setState(() => _appearance = next);
    } finally {
      _reloading = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    final reduced = WidgetsBinding.instance.platformDispatcher.accessibilityFeatures.disableAnimations;
    return MaterialApp(
      title: '小鲸鱼',
      debugShowCheckedModeBanner: false,
      locale: AppLocale.zhCN,
      supportedLocales: AppLocale.supported,
      themeAnimationStyle: const AnimationStyle(duration: Duration.zero),
      theme: buildLightTheme(accent: _appearance.accent, instantPages: reduced, floating: true),
      darkTheme: buildDarkTheme(accent: _appearance.accent, instantPages: reduced, floating: true),
      themeMode: _appearance.mode,
      builder: (context, child) => ColoredBox(color: Colors.transparent, child: child ?? const SizedBox.shrink()),
      home: PetVisualHost(onShown: () => unawaited(_reload())),
    );
  }
}
