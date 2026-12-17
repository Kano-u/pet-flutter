// Runs around every test file under test/: loads real fonts (DshIcons 字体与一个系统中文字体)
// so goldens show glyphs instead of the test engine's box font. Missing CJK fonts on a
// machine are tolerated (the test still runs; only golden text looks like boxes there).

import 'dart:async';
import 'dart:io';
import 'dart:ui' show loadFontFromList;

Future<void> testExecutable(FutureOr<void> Function() testMain) async {
  await _loadFonts();
  await testMain();
}

bool _fontsLoaded = false;

Future<void> _loadFonts() async {
  if (_fontsLoaded) return;
  _fontsLoaded = true;

  Future<void> face(String path, List<String> families) async {
    final file = File(path);
    if (!file.existsSync()) return;
    final bytes = file.readAsBytesSync();
    for (final family in families) {
      await loadFontFromList(bytes, fontFamily: family);
    }
  }

  // App 图标（Phosphor 子集）。
  await face('assets/fonts/DshIcons.ttf', const ['DshIcons']);

  // Material 组件（开关圆钮等）用的 Material Icons，从 Flutter SDK 缓存里取。
  final flutterRoot = Platform.environment['FLUTTER_ROOT'];
  if (flutterRoot != null) {
    await face('$flutterRoot/bin/cache/artifacts/material_fonts/MaterialIcons-Regular.otf', const ['MaterialIcons']);
  }

  // 中文：Windows 自带雅黑 / 黑体；其他系统看 PET_TEST_FONT_DIR。
  final dirs = [
    Platform.environment['PET_TEST_FONT_DIR'],
    r'C:\Windows\Fonts',
    '/usr/share/fonts/opentype/noto',
  ].whereType<String>();
  for (final dir in dirs) {
    for (final name in const ['msyh.ttc', 'simhei.ttf', 'NotoSansCJK-Regular.ttc']) {
      final file = File('$dir/$name');
      if (file.existsSync()) {
        // 让 Material 默认字体（Roboto 等）与主题里的通用字体回退到它。
        await face(file.path, const ['Roboto', 'Noto Sans CJK SC', 'monospace']);
        return;
      }
    }
  }
}
