// 应用根：主题（dsh-go 的 Dsh 主题体系）、明暗与配色切换、首页（设置索引）。
// 源自 dsh-go 的 app.dart（去掉运行时/聊天/启动画面等部分）。

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'l10n/l10n.dart';
import 'pets/pet_bridge.dart';
import 'state/appearance_state.dart';
import 'ui/pets/pet_settings_page.dart';
import 'ui/settings/settings_screen.dart';
import 'ui/theme/theme.dart';

class PetApp extends ConsumerStatefulWidget {
  const PetApp({super.key, this.home});

  /// Overrides the first page (widget tests).
  final Widget? home;

  @override
  ConsumerState<PetApp> createState() => _PetAppState();
}

class _PetAppState extends ConsumerState<PetApp> with WidgetsBindingObserver {
  ThemeData? _light;
  ThemeData? _dark;
  AppAccent? _accent;
  bool? _instantPages;
  bool? _fluid;
  final _navigator = GlobalKey<NavigatorState>();
  StreamSubscription<String>? _scrollSub;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    PetBridge.ensureBound();
    // The floating pet's long-press menu 换宠物/宠物设置 opens this page.
    _scrollSub = PetBridge.scrollTarget.stream.listen((_) {
      final nav = _navigator.currentState;
      if (nav == null) return;
      nav.popUntil((r) => r.isFirst);
      unawaited(nav.push(MaterialPageRoute<void>(builder: (_) => const PetSettingsPage())));
    });
  }

  @override
  void dispose() {
    _scrollSub?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  /// System brightness changed while the app was open: in [ThemeMode.system],
  /// lazily build the opposite brightness theme on demand.
  @override
  void didChangePlatformBrightness() => setState(() {});

  /// The system's remove-animations setting changed while the app was open:
  /// page transitions are chosen in [build], so they would keep the old answer.
  @override
  void didChangeAccessibilityFeatures() => setState(() {});

  void _themesFor(AppAccent accent, bool instantPages, bool fluid, {required bool needDark}) {
    final changed = accent != _accent || instantPages != _instantPages || fluid != _fluid;
    if (changed) {
      _accent = accent;
      _instantPages = instantPages;
      _fluid = fluid;
      _light = null;
      _dark = null;
    }
    if (needDark) {
      _dark ??= buildDarkTheme(accent: accent, instantPages: instantPages, fluid: fluid);
    } else {
      _light ??= buildLightTheme(accent: accent, instantPages: instantPages, fluid: fluid);
    }
  }

  @override
  Widget build(BuildContext context) {
    final themeMode = ref.watch(themeModeProvider);
    final reduced = WidgetsBinding.instance.platformDispatcher.accessibilityFeatures.disableAnimations;
    // 本 App 没有性能档位：动画可关时全关，否则走标准档（灵动档的回弹留给 dsh-go）。
    const fluid = false;
    final platformBrightness =
        MediaQuery.maybePlatformBrightnessOf(context) ?? WidgetsBinding.instance.platformDispatcher.platformBrightness;
    final needDark =
        themeMode == ThemeMode.dark || (themeMode == ThemeMode.system && platformBrightness == Brightness.dark);
    _themesFor(ref.watch(accentProvider), reduced, fluid, needDark: needDark);
    return MaterialApp(
      title: '小鲸鱼',
      debugShowCheckedModeBanner: false,
      navigatorKey: _navigator,
      theme: _light,
      darkTheme: _dark,
      themeMode: themeMode,
      // Palette and light / dark changes cross-fade the whole app (AppMotion).
      themeAnimationStyle: reduced || ThemeRevealHost.active
          ? AnimationStyle(duration: Duration.zero)
          : AnimationStyle(duration: AppMotion.standard, curve: AppMotion.std),
      locale: AppLocale.zhCN,
      supportedLocales: AppLocale.supported,
      localizationsDelegates: const [
        GlobalMaterialLocalizations.delegate,
        GlobalWidgetsLocalizations.delegate,
        GlobalCupertinoLocalizations.delegate,
      ],
      builder: (context, child) => AppMotionScope(
        fluid: fluid,
        child: ThemeRevealHost(child: child ?? const SizedBox.shrink()),
      ),
      home: widget.home ?? const SettingsScreen(),
    );
  }
}
