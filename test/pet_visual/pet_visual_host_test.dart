import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pet_flutter/ui/pet_visual/pet_visual_host.dart';
import 'package:pet_flutter/ui/theme/theme.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel(petVisualChannelName);
  final calls = <MethodCall>[];

  Future<void> fromNative(String method, Object? args) async {
    final data = const StandardMethodCodec().encodeMethodCall(MethodCall(method, args));
    await TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.handlePlatformMessage(
      petVisualChannelName,
      data,
      (_) {},
    );
  }

  Future<Object?> fromNativeWithReply(String method, Object? args) async {
    final data = const StandardMethodCodec().encodeMethodCall(MethodCall(method, args));
    Object? reply;
    await TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.handlePlatformMessage(
      petVisualChannelName,
      data,
      (data) {
        if (data != null) reply = const StandardMethodCodec().decodeEnvelope(data);
      },
    );
    return reply;
  }

  Future<void> pumpHost(WidgetTester tester) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: buildLightTheme(),
        darkTheme: buildDarkTheme(),
        home: const Material(type: MaterialType.transparency, child: PetVisualHost()),
      ),
    );
    await tester.pump();
  }

  setUp(() {
    calls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(channel, (call) async {
      calls.add(call);
      if (call.method == 'reply' || call.method == 'ready') return true;
      return null;
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(channel, null);
  });

  testWidgets('plain text bubble reports its card size and placement tail', (tester) async {
    await pumpHost(tester);
    expect(calls.any((c) => c.method == 'ready'), isTrue);

    await fromNative('show', {
      'id': 't1',
      'kind': 'text',
      'text': '正在整理文件…',
      'interactive': false,
      'maxWidth': 300.0,
      'maxHeight': 400.0,
    });
    await tester.pump();
    await tester.pump();

    expect(find.text('正在整理文件…'), findsOneWidget);
    final size = calls.lastWhere((c) => c.method == 'size');
    final args = size.arguments as Map;
    expect(args['id'], 't1');
    expect(args['kind'], 'text');
    expect((args['w'] as num).toDouble(), greaterThan(28.0));
    expect((args['h'] as num).toDouble(), greaterThan(18.0));
    expect(args['tailPx'], 9.0);
    expect(args['shadePx'], 10.0);

    await fromNative('placement', {'id': 't1', 'tail': 'up', 'tailAt': 24.0});
    await tester.pump();
    expect(tester.takeException(), isNull);

    await fromNative('clear', {'id': 't1'});
    await tester.pump();
    expect(find.text('正在整理文件…'), findsNothing);
  });

  testWidgets('visual card renders dsh-ui metrics and reports size', (tester) async {
    await pumpHost(tester);
    final card = jsonEncode({
      'type': 'stack',
      'title': '构建结果',
      'children': [
        {'type': 'metric', 'label': '完成度', 'value': '80%', 'tone': 'good'},
        {'type': 'text', 'text': '**通过** 3 项'},
      ],
    });
    await fromNative('show', {
      'id': 'v1',
      'kind': 'view',
      'source': card,
      'interactive': true,
      'maxWidth': 340.0,
      'maxHeight': 520.0,
    });
    await tester.pumpAndSettle();

    expect(find.text('构建结果'), findsOneWidget);
    expect(find.text('完成度'), findsOneWidget);
    expect(find.text('80%'), findsOneWidget);
    final size = calls.lastWhere((c) => c.method == 'size');
    final args = size.arguments as Map;
    expect(args['id'], 'v1');
    expect(args['kind'], 'view');
    expect((args['w'] as num).toDouble(), 340.0);
    expect((args['h'] as num).toDouble(), greaterThan(40.0));
  });

  testWidgets('options card sends [dsh-ui reply] and shows answered state', (tester) async {
    await pumpHost(tester);
    final card = jsonEncode({
      'type': 'stack',
      'title': '部署方案',
      'children': [
        {
          'type': 'options',
          'id': 'plan',
          'options': [
            {'label': '方案 A'},
            {'label': '方案 B'},
          ],
        },
      ],
    });
    await fromNative('show', {
      'id': 'v2',
      'kind': 'view',
      'source': '```dsh-ui\n$card\n```',
      'interactive': true,
      'maxWidth': 340.0,
      'maxHeight': 520.0,
    });
    await tester.pumpAndSettle();

    await tester.tap(find.text('方案 A'));
    await tester.pumpAndSettle();

    final reply = calls.lastWhere((c) => c.method == 'reply');
    final args = reply.arguments as Map;
    expect(args['id'], 'v2');
    expect(args['text'], contains('[dsh-ui reply]'));
    expect(args['text'], contains('方案 A'));
  });

  testWidgets('validate reports parse issues and accepts countdown forms', (tester) async {
    await pumpHost(tester);
    final ok = await fromNativeWithReply('validate', {
      'source': jsonEncode({
        'type': 'stack',
        'children': [
          {'type': 'countdown', 'label': '新年', 'until': '2027-01-01T00:00:00+08:00'},
        ],
      }),
    });
    expect(ok, isNull);

    final durationOk = await fromNativeWithReply('validate', {
      'source': jsonEncode({
        'type': 'stack',
        'children': [
          {'type': 'countdown', 'label': '五分钟', 'seconds': 300},
        ],
      }),
    });
    expect(durationOk, isNull);

    final bad = await fromNativeWithReply('validate', {
      'source': jsonEncode({
        'type': 'stack',
        'children': [
          {'type': 'countdown', 'label': '坏的', 'until': ' someday '},
        ],
      }),
    });
    expect(bad, isA<String>());
    expect(bad as String, contains('view.children[0].until'));
  });

  testWidgets('tapping a text bubble dismisses it', (tester) async {
    await pumpHost(tester);
    await fromNative('show', {
      'id': 't2',
      'kind': 'text',
      'text': '点我消失',
      'interactive': false,
      'maxWidth': 300.0,
      'maxHeight': 400.0,
    });
    await tester.pumpAndSettle();
    await tester.tap(find.text('点我消失'));
    await tester.pump();
    final dismiss = calls.lastWhere((c) => c.method == 'dismiss');
    expect((dismiss.arguments as Map)['id'], 't2');
  });

  testWidgets('visual card close button dismisses the popup', (tester) async {
    await pumpHost(tester);
    final card = jsonEncode({
      'type': 'stack',
      'title': '构建结果',
      'children': [
        {'type': 'text', 'text': '点右上角关闭'},
      ],
    });
    await fromNative('show', {
      'id': 'v4',
      'kind': 'view',
      'source': card,
      'interactive': true,
      'maxWidth': 340.0,
      'maxHeight': 520.0,
    });
    await tester.pumpAndSettle();
    final close = find.byKey(const ValueKey('pet-view-close'));
    expect(close, findsOneWidget);
    await tester.tap(close);
    await tester.pump();
    final dismiss = calls.lastWhere((c) => c.method == 'dismiss');
    expect((dismiss.arguments as Map)['id'], 'v4');
  });

  testWidgets('invalid dsh-ui source falls back to a readable error card', (tester) async {
    await pumpHost(tester);
    await fromNative('show', {
      'id': 'v3',
      'kind': 'view',
      'source': '{not json',
      'interactive': true,
      'maxWidth': 340.0,
      'maxHeight': 520.0,
    });
    await tester.pumpAndSettle();
    expect(find.textContaining('dsh-ui'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
