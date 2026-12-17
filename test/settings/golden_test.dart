// 设置索引 / 外观 / 宠物设置 的浅深两色 golden（对齐 dsh-go polish-guide §5）。
//
//   flutter test --update-goldens test/settings/golden_test.dart
//
// 生成后人工看图；改页面时同步重新生成。

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pet_flutter/ui/pets/pet_settings_page.dart';
import 'package:pet_flutter/ui/settings/appearance/appearance_page.dart';
import 'package:pet_flutter/ui/settings/settings_screen.dart';
import 'package:pet_flutter/ui/theme/theme.dart';

Future<void> _pump(WidgetTester tester, Widget home, Brightness brightness) async {
  tester.view.devicePixelRatio = 2;
  tester.view.physicalSize = const Size(412 * 2, 892 * 2);
  addTearDown(tester.view.reset);
  await tester.pumpWidget(
    ProviderScope(
      child: MaterialApp(
        debugShowCheckedModeBanner: false,
        theme: buildLightTheme(),
        darkTheme: buildDarkTheme(),
        themeMode: brightness == Brightness.dark ? ThemeMode.dark : ThemeMode.light,
        home: home,
      ),
    ),
  );
  // 背景光晕/入场动画走完，不追无限循环。
  await tester.pump(const Duration(milliseconds: 600));
  await tester.pump(const Duration(milliseconds: 600));
}

void main() {
  for (final brightness in Brightness.values) {
    final mode = brightness == Brightness.dark ? 'dark' : 'light';

    testWidgets('settings index ($mode)', (tester) async {
      await _pump(tester, const SettingsScreen(), brightness);
      await expectLater(find.byType(MaterialApp), matchesGoldenFile('goldens/settings_$mode.png'));
    });

    testWidgets('appearance page ($mode)', (tester) async {
      await _pump(tester, const AppearancePage(), brightness);
      await expectLater(find.byType(MaterialApp), matchesGoldenFile('goldens/appearance_$mode.png'));
    });

    testWidgets('pet settings page ($mode)', (tester) async {
      await _pump(tester, const PetSettingsPage(), brightness);
      await expectLater(find.byType(MaterialApp), matchesGoldenFile('goldens/pet_settings_$mode.png'));
    });
  }
}
