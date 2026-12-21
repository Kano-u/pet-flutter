import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:pet_flutter/ui/chat/dsh_ui/dsh_ui_model.dart';

void main() {
  DshUiNode parseOne(Map<String, Object?> component) {
    final result = parseDshUiUncached(
      jsonEncode({
        'type': 'stack',
        'children': [component],
      }),
    );
    expect(result, isA<DshUiParsed>(), reason: '$result');
    final root = (result as DshUiParsed).view.root as DshUiLayout;
    return root.children.first;
  }

  test('countdown with seconds is a down timer', () {
    final node = parseOne({'type': 'countdown', 'label': '五分钟', 'seconds': 300}) as DshUiTimer;
    expect(node.mode, DshUiTimerMode.down);
    expect(node.seconds, 300);
  });

  test('countdown duration strings and minutes are accepted', () {
    final minutes = parseOne({'type': 'timer', 'duration': '5m'}) as DshUiTimer;
    expect(minutes.mode, DshUiTimerMode.down);
    expect(minutes.seconds, 300);
    final compound = parseOne({'type': 'timer', 'seconds': '1h30m'}) as DshUiTimer;
    expect(compound.seconds, 5400);
    final mins = parseOne({'type': 'timer', 'minutes': 2}) as DshUiTimer;
    expect(mins.seconds, 120);
  });

  test('countdown until accepts ISO, loose dates, Chinese dates and timestamps', () {
    final iso = parseOne({'type': 'countdown', 'until': '2027-01-01T00:00:00+08:00'}) as DshUiTimer;
    expect(iso.mode, DshUiTimerMode.until);
    expect(iso.until!.toUtc(), DateTime.utc(2026, 12, 31, 16));

    final loose = parseOne({'type': 'countdown', 'until': '2027/1/1 8:05'}) as DshUiTimer;
    expect(loose.until, DateTime(2027, 1, 1, 8, 5));

    final cn = parseOne({'type': 'countdown', 'until': '2027年1月1日 08:05'}) as DshUiTimer;
    expect(cn.until, DateTime(2027, 1, 1, 8, 5));

    final epoch = parseOne({'type': 'countdown', 'until': 1798732800}) as DshUiTimer;
    expect(epoch.until, DateTime.fromMillisecondsSinceEpoch(1798732800000));

    final epochMs = parseOne({'type': 'countdown', 'until': '1798732800000'}) as DshUiTimer;
    expect(epochMs.until, DateTime.fromMillisecondsSinceEpoch(1798732800000));
  });

  test('countdown until accepts time-of-day and relative days', () {
    final clock = parseOne({'type': 'countdown', 'until': '23:59'}) as DshUiTimer;
    expect(clock.until, isNotNull);
    expect(clock.until!.hour, 23);
    expect(clock.until!.minute, 59);
    final relative = parseOne({'type': 'countdown', 'until': '明天 08:00'}) as DshUiTimer;
    expect(relative.until, isNotNull);
    expect(relative.until!.hour, 8);
    expect(relative.until!.minute, 0);
  });

  test('unreadable until remains an error with the field path', () {
    final result = parseDshUiUncached(
      '{"type":"stack","children":[{"type":"countdown","until":" someday "}]}',
    );
    expect(result, isA<DshUiInvalid>());
    final error = (result as DshUiInvalid).error;
    expect(error.path, 'view.children[0].until');
  });

  test('timer without length is a stopwatch', () {
    final node = parseOne({'type': 'timer', 'label': '秒表'}) as DshUiTimer;
    expect(node.mode, DshUiTimerMode.up);
  });
}
