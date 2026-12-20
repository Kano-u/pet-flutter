// 触感（dsh-go 的 feel 系统精简版）：保留同样的调用面（Feel.tick/tap/...、
// feelTap/feelPress/Haptic），底层用 Flutter 自带的 HapticFeedback，
// 不引入 dsh-go 的原生触感引擎与音效资源（本 App 未选那一档功能）。

import 'package:flutter/services.dart';

/// One beat of a haptic, as dsh-go names them. Only the kind matters here.
enum Haptic {
  tick,
  tap,
  press,
  thud,
  detent,
  threshold,
  stopped,
  on,
  off,
  send,
  stream,
  streamBreak,
  streamCode,
  toolStart,
  toolDone,
  toolFail,
  settle,
  success,
  approval,
  question,
  failure,
  notification,
  launch,
  toggleOn,
  toggleOff;

  /// Whether the beat is a faint texture one (skipped on coarse motors in dsh-go).
  bool get isFine => this == tick || this == detent || this == threshold || this == stream || this == streamCode;
}

/// Mirrors dsh-go's `Feel`: asks for haptics as the phone's own effects.
abstract final class Feel {
  static int _asked = 0;

  static void haptic(Haptic kind) {
    _asked++;
    // Nearest of Flutter's own effects; coarse is fine for this app.
    switch (kind) {
      case Haptic.thud:
      case Haptic.failure:
      case Haptic.launch:
        HapticFeedback.heavyImpact();
      case Haptic.press:
      case Haptic.success:
      case Haptic.approval:
      case Haptic.question:
      case Haptic.notification:
      case Haptic.on:
      case Haptic.toggleOn:
        HapticFeedback.mediumImpact();
      case Haptic.tap:
      case Haptic.off:
      case Haptic.toggleOff:
      case Haptic.send:
        HapticFeedback.lightImpact();
      case Haptic.tick:
      case Haptic.detent:
      case Haptic.threshold:
      case Haptic.stream:
      case Haptic.streamBreak:
      case Haptic.streamCode:
      case Haptic.stopped:
        HapticFeedback.selectionClick();
      case Haptic.toolStart:
      case Haptic.toolDone:
      case Haptic.toolFail:
      case Haptic.settle:
        HapticFeedback.selectionClick();
    }
  }

  static void tick() => haptic(Haptic.tick);
  static void tap() => haptic(Haptic.tap);
  static void thud() => haptic(Haptic.thud);
  static void detent() => haptic(Haptic.detent);
  static void threshold() => haptic(Haptic.threshold);
  static void press() => haptic(Haptic.press);

  /// dsh-go's moment: one haptic beat, with an optional sound cue ignored here.
  static void moment(Haptic kind, [Object? sound]) => haptic(kind);

  static void toggle(bool on) => haptic(on ? Haptic.on : Haptic.off);

  /// Runs [action], then feels [kind] unless the action asked for a haptic itself.
  static void unlessFelt(VoidCallback action, [Haptic kind = Haptic.tap]) {
    final before = _asked;
    action();
    if (_asked == before) haptic(kind);
  }
}

/// A tap handler that feels its press first: `InkWell(onTap: feelTap(open))`.
VoidCallback? feelTap(VoidCallback? onTap, [Haptic kind = Haptic.tap]) =>
    onTap == null ? null : () => Feel.unlessFelt(onTap, kind);

/// A long press's handler, felt firmer: [feelTap] with [Haptic.press].
VoidCallback? feelPress(VoidCallback? onLongPress) => feelTap(onLongPress, Haptic.press);

/// A switch's onChanged with the toggle felt: `Switch(onChanged: feelToggle(set))`.
ValueChanged<bool>? feelToggle(ValueChanged<bool>? onChanged) =>
    onChanged == null ? null : (value) => Feel.unlessFelt(() => onChanged(value), value ? Haptic.on : Haptic.off);
