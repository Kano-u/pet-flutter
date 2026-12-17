// 宠物设置的 Dart 侧镜像（源自 dsh-go 的 pets/pet_prefs.dart）。
//
// 真正的真源是原生 PetPrefs（SharedPreferences，文件 `pet_prefs`）：悬浮窗引擎读它。
// 这里通过 PetBridge 读快照、写单键；原生在每次改动后推新快照回来。

import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'pet_bridge.dart';
import 'pet_state.dart';

/// The pets that ship with the app, in picker order.
const builtInPets = ['deepy-whale', 'whale-girl', 'pink-fish'];

/// The default pet.
const defaultPetId = 'deepy-whale';

@immutable
class PetPrefs {
  const PetPrefs({
    this.packId = defaultPetId,
    this.size = PetSize.medium,
    this.customHeight = 30,
    this.quiet = false,
    this.fade = true,
    this.autoTuck = false,
    this.roamEnabled = false,
    this.overlayEnabled = false,
    this.agentEnabled = false,
    this.hiddenUntil,
    this.canHost = false,
    this.mcp = const McpStatus(),
    this.loaded = false,
  });

  /// The chosen pet, or [noPetId] (「不显示」).
  final String packId;
  final PetSize size;

  /// 自定义's body height, dp, within [PetSize.customMin]–[PetSize.customMax].
  final double customHeight;

  /// 「安静模式」: moves only, no bubbles.
  final bool quiet;

  /// 「闲着时变淡」.
  final bool fade;

  /// 「自动缩边」.
  final bool autoTuck;

  /// 「跳跳游走」.
  final bool roamEnabled;

  /// 「App 外显示」 (the floating overlay).
  final bool overlayEnabled;

  /// 「允许 Agent 控制桌宠」 (the built-in MCP server).
  final bool agentEnabled;

  /// 「藏起来 1 小时」 / 隐藏至明天, until then.
  final DateTime? hiddenUntil;

  /// Whether the system grants the overlay permission right now.
  final bool canHost;
  final McpStatus mcp;
  final bool loaded;

  bool get enabled => packId != noPetId;

  bool hiddenAt(DateTime now) => hiddenUntil != null && hiddenUntil!.isAfter(now);

  /// Body height in dp at the current size.
  double get bodyHeight => size == PetSize.custom ? customHeight : size.bodyHeight;

  static PetPrefs fromSnapshot(PetSnapshot s) => PetPrefs(
    packId: s.packId,
    size: _sizeOf(s.sizeKey),
    customHeight: s.customDp,
    quiet: s.quiet,
    fade: s.fade,
    autoTuck: s.autoTuck,
    roamEnabled: s.roamEnabled,
    overlayEnabled: s.overlayEnabled,
    agentEnabled: s.agentEnabled,
    hiddenUntil: s.hiddenUntil,
    canHost: s.canHost,
    mcp: s.mcp,
    loaded: true,
  );

  static PetSize _sizeOf(String key) {
    if (key.startsWith('custom:')) return PetSize.custom;
    return PetSize.fromName(key);
  }
}

class PetPrefsController extends Notifier<PetPrefs> {
  StreamSubscription<PetSnapshot>? _sub;

  @override
  PetPrefs build() {
    ref.onDispose(() => _sub?.cancel());
    _sub = PetBridge.prefsChanged.stream.listen((s) => state = PetPrefs.fromSnapshot(s));
    unawaited(_load());
    return const PetPrefs();
  }

  Future<void> _load() async {
    final snap = await PetBridge.getPrefs();
    if (ref.mounted) state = PetPrefs.fromSnapshot(snap);
  }

  /// Re-reads the native snapshot (on resume: permissions or the overlay may have changed).
  Future<void> refresh() => _load();

  Future<void> _set(String key, Object? value) async {
    final snap = await PetBridge.setPref(key, value);
    if (ref.mounted) state = PetPrefs.fromSnapshot(snap);
  }

  /// A pet, or [noPetId]. Choosing one also brings a hidden pet back.
  Future<void> setPack(String id) async {
    final snap = await PetBridge.setPref('packId', id);
    await PetBridge.setPref('unhide', true);
    if (ref.mounted) state = PetPrefs.fromSnapshot(snap);
  }

  Future<void> setSize(PetSize v) =>
      _set('sizeKey', v == PetSize.custom ? 'custom:${_round(state.customHeight)}' : v.name);

  /// 自定义's height, dp; clamped to its range. Commits as `custom:<dp>`.
  Future<void> setCustomHeight(double dp) async {
    final h = dp.clamp(PetSize.customMin, PetSize.customMax).toDouble();
    await _set('sizeKey', 'custom:${_round(h)}');
  }

  static String _round(double dp) => dp == dp.roundToDouble() ? dp.round().toString() : dp.toStringAsFixed(1);

  Future<void> setQuiet(bool v) => _set('quiet', v);
  Future<void> setFade(bool v) => _set('fade', v);
  Future<void> setAutoTuck(bool v) => _set('autoTuck', v);
  Future<void> setRoamEnabled(bool v) => _set('roamEnabled', v);
  Future<void> setOverlayEnabled(bool v) => _set('overlayEnabled', v);
  Future<void> setAgentEnabled(bool v) => _set('agentEnabled', v);
  Future<void> unhide() => _set('unhide', true);
}

final petPrefsProvider = NotifierProvider<PetPrefsController, PetPrefs>(PetPrefsController.new);
