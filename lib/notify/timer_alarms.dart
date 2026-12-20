// Stub for dsh-go's system timer alarms (lib/notify/timer_alarms.dart).
// The overlay card's timers still count and say 时间到 while the card stays
// on screen; the desktop pet has no app background timer service, so no
// system alarm is scheduled.

import 'package:flutter/widgets.dart';

/// One timer's alarm; kept under the same shape as dsh-go's for the card code.
typedef TimerAlarm = ({
  String id,
  DateTime at,
  String title,
  String text,
  String publicText,
  String channel,
  String? sessionId,
  String? host,
});

var _count = 0;

String timerAlarmId() => 'pet-timer-${_count++}';

String? timerAlarmHost(BuildContext context) => null;

class TimerAlarms {
  Future<bool> schedule(TimerAlarm alarm) async => true;

  Future<void> cancel(String id) async {}

  Future<bool> askOnce({required bool Function() current, required bool Function() explain}) async => true;

  Future<bool> openSettings() async => false;
}

TimerAlarms timerAlarms = TimerAlarms();
