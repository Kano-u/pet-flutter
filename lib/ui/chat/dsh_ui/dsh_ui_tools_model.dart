part of 'dsh_ui_model.dart';

// `timer` and `countdown` of a live model card: a pomodoro or kitchen timer
// started and paused on the phone, a stopwatch, or the time left until a
// moment (an exam, a launch, New Year).

/// What a [DshUiTimer] counts.
enum DshUiTimerMode {
  /// Down from [DshUiTimer.seconds], started by the person.
  down,

  /// Up from zero, started by the person.
  up,

  /// The time left until [DshUiTimer.until]; always running.
  until,
}

/// The longest a timer may count down: a day.
const dshUiTimerLongest = 24 * 3600;

final class DshUiTimer extends DshUiNode {
  const DshUiTimer({required super.path, required this.mode, this.label, this.seconds = 0, this.until});

  final DshUiTimerMode mode;
  final String? label;

  /// For [DshUiTimerMode.down]: 1 s to a day.
  final int seconds;

  /// For [DshUiTimerMode.until].
  final DateTime? until;
}

/// The `until` value aliases the model writes for a countdown moment.
const _untilKeys = ['until', 'to', 'date', 'deadline', 'target', 'time', 'at'];

DshUiNode _timer(Map<String, Object?> raw, String path, _Ctx ctx) {
  final label = _clip(_string(raw['label'] ?? raw['title']), DshUiLimits.label);
  // `null` when absent; a present-but-unreadable value stays non-null (and fails below).
  Object? rawUntil;
  for (final key in _untilKeys) {
    if (raw.containsKey(key) && raw[key] != null) {
      rawUntil = raw[key];
      break;
    }
  }
  final rawSeconds = raw['seconds'] ?? raw['duration'];
  final rawMinutes = raw['minutes'];
  final hasLength = rawSeconds != null || rawMinutes != null;
  if (rawUntil != null) {
    final until = _parseUntil(rawUntil);
    if (until == null) {
      // `{"type":"countdown","seconds":300}`: a countdown with a length is just a down timer.
      if (raw['type'] == 'countdown' && hasLength) return _countdownTimer(path, label, rawSeconds, rawMinutes, ctx);
      return ctx.broken('$path.until', appL10n.viewUiTimerUntil, type: 'countdown');
    }
    return DshUiTimer(path: path, mode: DshUiTimerMode.until, label: label, until: until);
  }
  if (raw['type'] == 'countdown') {
    // The model asked for a countdown: without `until` it needs a length.
    if (hasLength) return _countdownTimer(path, label, rawSeconds, rawMinutes, ctx);
    return ctx.broken('$path.until', appL10n.viewUiTimerUntil, type: 'countdown');
  }
  if (hasLength) return _countdownTimer(path, label, rawSeconds, rawMinutes, ctx);
  return DshUiTimer(path: path, mode: DshUiTimerMode.up, label: label);
}

DshUiNode _countdownTimer(String path, String? label, Object? rawSeconds, Object? rawMinutes, _Ctx ctx) {
  // Capped before rounding: a day and a bit is plenty, and `1e308 * 60`
  // would be infinite.
  const ceiling = dshUiTimerLongest + 1.0;
  double? minutesSeconds;
  if (rawSeconds == null && rawMinutes != null) {
    final minutes = _asNum(rawMinutes);
    if (minutes != null) minutesSeconds = (minutes.clamp(-1.0, ceiling / 60) * 60).roundToDouble();
  }
  final seconds = switch ((_durationSeconds(rawSeconds), minutesSeconds)) {
    (final num s, _) when s.isFinite => s.clamp(-1.0, ceiling).round(),
    (null, final num m) when m.isFinite => m.round(),
    _ => null,
  };
  if (seconds == null || seconds <= 0) {
    return ctx.broken('$path.seconds', appL10n.viewUiTimerSeconds, type: 'timer');
  }
  if (seconds > dshUiTimerLongest) ctx.note('$path.seconds', appL10n.viewUiTimerSeconds);
  return DshUiTimer(path: path, mode: DshUiTimerMode.down, label: label, seconds: seconds.clamp(1, dshUiTimerLongest));
}

double? _asNum(Object? raw) {
  if (raw is num) return raw.isFinite ? raw.toDouble() : null;
  if (raw is String) {
    final n = double.tryParse(raw.trim());
    return n != null && n.isFinite ? n : null;
  }
  return null;
}

/// A duration written as a number of seconds or a short string: `"5m"`, `"1h30m"`,
/// `"1.5 分钟"`, `"90 秒"`. Null when it is not a duration.
double? _durationSeconds(Object? raw) {
  final plain = _asNum(raw);
  if (plain != null) return plain;
  if (raw is! String) return null;
  final text = raw.trim().toLowerCase();
  if (text.isEmpty) return null;
  final part = RegExp(r'(\d+(?:\.\d+)?)\s*(毫秒|ms|秒|s|secs?|seconds?|分钟|分|m|mins?|minutes?|小时|时|h|hrs?|hours?)');
  var total = 0.0;
  var index = 0;
  for (final m in part.allMatches(text)) {
    if (text.substring(index, m.start).trim().isNotEmpty) return null;
    final v = double.parse(m.group(1)!);
    final unit = m.group(2)!;
    if (unit == '毫秒' || unit == 'ms') {
      total += v / 1000;
    } else if (unit.startsWith('s') || unit == '秒') {
      total += v;
    } else if (unit.startsWith('m') || unit.startsWith('分')) {
      total += v * 60;
    } else {
      total += v * 3600;
    }
    index = m.end;
  }
  if (index == 0 || text.substring(index).trim().isNotEmpty) return null;
  return total;
}

/// Reads the moment of a countdown leniently: ISO 8601 (with or without a
/// zone), `YYYY/M/D H:mm`, Chinese `YYYY年M月D日 HH:mm` / `M月D日`, `今天/明天/后天
/// HH:mm`, a bare `HH:mm` (today, or tomorrow once it has passed), or a Unix
/// timestamp in seconds / milliseconds (number or numeric string).
DateTime? _parseUntil(Object? raw, {DateTime Function()? now}) {
  if (raw is num) return _epochMoment(raw);
  if (raw is! String) return null;
  final text = raw.trim();
  if (text.isEmpty) return null;
  final numeric = num.tryParse(text);
  if (numeric != null) return _epochMoment(numeric);
  final standard = DateTime.tryParse(text);
  if (standard != null) return standard;
  final current = (now ?? DateTime.now)();

  final clock = _parseClockText(text);
  if (clock != null) {
    var at = _makeDate(current.year, current.month, current.day, clock.$1, clock.$2, clock.$3);
    if (at == null) return null;
    if (!at.isAfter(current)) {
      final tomorrow = _makeDate(current.year, current.month, current.day + 1, clock.$1, clock.$2, clock.$3);
      if (tomorrow != null) at = tomorrow;
    }
    return at;
  }

  final relative = RegExp(r'^(今天|明天|后天|大后天)\s*(.*)$').firstMatch(text);
  if (relative != null) {
    final days = switch (relative.group(1)!) { '明天' => 1, '后天' => 2, '大后天' => 3, _ => 0 };
    final rest = relative.group(2)!.trim();
    final time = rest.isEmpty ? (0, 0, 0) : _parseClockText(rest);
    if (time == null) return null;
    return _makeDate(current.year, current.month, current.day + days, time.$1, time.$2, time.$3);
  }

  // Loose ISO: single-digit month / day / hour, `/` or `.` separators, optional seconds and zone.
  final iso = RegExp(
    r'^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})'
    r'(?:[T\s]+(\d{1,2}):(\d{1,2})(?::(\d{1,2})(?:\.(\d{1,6}))?)?)?'
    r'\s*(Z|[+-]\d{2}:?\d{2})?$',
    caseSensitive: false,
  ).firstMatch(text);
  if (iso != null) {
    final y = int.parse(iso.group(1)!);
    final mo = int.parse(iso.group(2)!);
    final d = int.parse(iso.group(3)!);
    final h = int.tryParse(iso.group(4) ?? '') ?? 0;
    final mi = int.tryParse(iso.group(5) ?? '') ?? 0;
    final s = int.tryParse(iso.group(6) ?? '') ?? 0;
    final ms = iso.group(7) == null ? 0 : int.parse(iso.group(7)!.padRight(3, '0').substring(0, 3));
    final zone = iso.group(8);
    if (zone == null) {
      return _makeDate(y, mo, d, h, mi, s, ms: ms);
    }
    if (zone.toUpperCase() == 'Z') return _makeDate(y, mo, d, h, mi, s, ms: ms, utc: true);
    final sign = zone.startsWith('-') ? -1 : 1;
    final digits = zone.substring(1).replaceAll(':', '');
    final zh = int.parse(digits.substring(0, 2));
    final zm = int.parse(digits.substring(2, 4));
    if (zh > 23 || zm > 59) return null;
    return _makeDate(y, mo, d, h, mi, s, ms: ms)?.toUtc().subtract(Duration(hours: sign * zh, minutes: sign * zm)).toLocal();
  }

  final cnFull = RegExp(
    r'^(\d{4})\s*年\s*(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]?(?:\s*(\d{1,2})\s*[:：时点]\s*(\d{1,2})(?:\s*[:：分]\s*(\d{1,2})\s*秒?)?)?$',
  ).firstMatch(text);
  if (cnFull != null) {
    return _makeDate(
      int.parse(cnFull.group(1)!),
      int.parse(cnFull.group(2)!),
      int.parse(cnFull.group(3)!),
      int.tryParse(cnFull.group(4) ?? '') ?? 0,
      int.tryParse(cnFull.group(5) ?? '') ?? 0,
      int.tryParse(cnFull.group(6) ?? '') ?? 0,
    );
  }
  final cnShort = RegExp(
    r'^(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]?(?:\s*(\d{1,2})\s*[:：时点]\s*(\d{1,2})(?:\s*[:：分]\s*(\d{1,2})\s*秒?)?)?$',
  ).firstMatch(text);
  if (cnShort != null) {
    final mo = int.parse(cnShort.group(1)!);
    final d = int.parse(cnShort.group(2)!);
    final h = int.tryParse(cnShort.group(3) ?? '') ?? 0;
    final mi = int.tryParse(cnShort.group(4) ?? '') ?? 0;
    final s = int.tryParse(cnShort.group(5) ?? '') ?? 0;
    final today = _makeDate(current.year, current.month, current.day, 0, 0, 0);
    var at = _makeDate(current.year, mo, d, h, mi, s);
    if (at == null) return null;
    if (today != null && at.isBefore(today)) at = _makeDate(current.year + 1, mo, d, h, mi, s);
    return at;
  }

  return DateTime.tryParse(text.replaceAll('/', '-').replaceAll('：', ':'));
}

(int, int, int)? _parseClockText(String text) {
  final m = RegExp(r'^(\d{1,2})\s*[:：时点]\s*(\d{1,2})(?:\s*[:：分]\s*(\d{1,2})\s*秒?)?$').firstMatch(text);
  if (m == null) return null;
  final h = int.parse(m.group(1)!);
  final mi = int.parse(m.group(2)!);
  final s = int.tryParse(m.group(3) ?? '') ?? 0;
  if (h > 23 || mi > 59 || s > 59) return null;
  return (h, mi, s);
}

DateTime? _epochMoment(num value) {
  if (!value.isFinite) return null;
  final ms = value.abs() >= 1e11 ? value.round() : (value * 1000).round();
  return DateTime.fromMillisecondsSinceEpoch(ms);
}

DateTime? _makeDate(int y, int mo, int d, int h, int mi, int s, {int ms = 0, bool utc = false}) {
  if (mo < 1 || mo > 12 || d < 1 || d > 31 || h < 0 || h > 23 || mi < 0 || mi > 59 || s < 0 || s > 59) return null;
  // Build in UTC first so an out-of-range day (Feb 30) cannot silently roll over.
  final check = DateTime.utc(y, mo, d, h, mi, s, ms);
  if (check.year != y || check.month != mo || check.day != d) return null;
  if (utc) return check;
  return DateTime(y, mo, d, h, mi, s, ms);
}

// ───────────────────────── checklist ─────────────────────────

/// Items a checklist may hold.
const dshUiChecklistItems = 30;

/// One line of a [DshUiChecklist].
final class DshUiCheckItem {
  const DshUiCheckItem(this.label, {this.detail, this.done = false});

  final String label;
  final String? detail;

  /// Ticked from the start (the model's own "already done").
  final bool done;
}

/// `checklist`: lines the person ticks off on the phone (a packing list, the
/// steps of a recipe). The ticks stay with the message; nothing is sent.
final class DshUiChecklist extends DshUiNode {
  const DshUiChecklist({required super.path, required this.items, this.label, super.truncation});

  final String? label;
  final List<DshUiCheckItem> items;
}

DshUiNode _checklist(Map<String, Object?> raw, String path, _Ctx ctx) {
  final rawItems = raw['items'] ?? raw['options'];
  if (rawItems is! List || rawItems.isEmpty) {
    return ctx.broken('$path.items', appL10n.viewUiNoOptions, type: 'checklist');
  }
  final items = <DshUiCheckItem>[];
  for (final item in rawItems) {
    if (items.length == dshUiChecklistItems) break;
    final label = _string(item is Map ? item['label'] ?? item['text'] : item)?.trim();
    if (label == null || label.isEmpty) continue;
    items.add(
      DshUiCheckItem(
        _clip(label, DshUiLimits.label)!,
        detail: item is Map ? _clip(_string(item['detail'])?.trim(), DshUiLimits.label) : null,
        done: item is Map && (item['done'] == true || item['checked'] == true),
      ),
    );
  }
  if (items.isEmpty) return ctx.broken('$path.items', appL10n.viewUiNoOptions, type: 'checklist');
  final cut = rawItems.length > dshUiChecklistItems;
  if (cut) ctx.note('$path.items', appL10n.viewUiItemLimit(rawItems.length, dshUiChecklistItems));
  return DshUiChecklist(
    path: path,
    label: _clip(_string(raw['label'] ?? raw['title']), DshUiLimits.label),
    items: List.unmodifiable(items),
    truncation: cut ? appL10n.viewUiTruncated(appL10n.viewUiChecklistFirst(dshUiChecklistItems)) : null,
  );
}
