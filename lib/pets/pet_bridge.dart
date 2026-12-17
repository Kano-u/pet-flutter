// Dart ↔ 原生桥（channel `deepy/pet`）。
//
// 原生层复用 D:\2\pet 的 Kotlin 引擎：PetPrefs（SharedPreferences）是唯一真源，
// 悬浮窗服务 + MCP server 都在那儿。Dart 只读快照、写单键，副作用（刷新悬浮窗、
// 起停服务）由原生完成并把新快照推回来。

import 'dart:async';

import 'package:flutter/services.dart';

const _channel = MethodChannel('deepy/pet');

/// MCP server 的运行状态（来自原生 `McpStatus`）。
class McpStatus {
  const McpStatus({this.state = 'stopped', this.port, this.reason});

  /// stopped / running / failed.
  final String state;
  final int? port;
  final String? reason;

  bool get running => state == 'running';
  bool get failed => state == 'failed';

  static McpStatus fromMap(Object? raw) {
    if (raw is! Map) return const McpStatus();
    return McpStatus(
      state: raw['state'] as String? ?? 'stopped',
      port: (raw['port'] as num?)?.toInt(),
      reason: raw['reason'] as String?,
    );
  }
}

/// 原生 PetPrefs + 环境状态的一份快照。
class PetSnapshot {
  const PetSnapshot({
    this.packId = 'deepy-whale',
    this.sizeKey = 'medium',
    this.customDp = 30,
    this.quiet = false,
    this.fade = true,
    this.autoTuck = false,
    this.roamEnabled = false,
    this.overlayEnabled = false,
    this.agentEnabled = false,
    this.hiddenUntil,
    this.canHost = false,
    this.mcp = const McpStatus(),
  });

  final String packId;
  final String sizeKey;
  final double customDp;
  final bool quiet;
  final bool fade;
  final bool autoTuck;
  final bool roamEnabled;
  final bool overlayEnabled;
  final bool agentEnabled;
  final DateTime? hiddenUntil;
  final bool canHost;
  final McpStatus mcp;

  static PetSnapshot fromMap(Object? raw) {
    if (raw is! Map) return const PetSnapshot();
    final hidden = (raw['hiddenUntil'] as num?)?.toInt() ?? 0;
    return PetSnapshot(
      packId: raw['packId'] as String? ?? 'deepy-whale',
      sizeKey: raw['sizeKey'] as String? ?? 'medium',
      customDp: (raw['customDp'] as num?)?.toDouble() ?? 30,
      quiet: raw['quiet'] as bool? ?? false,
      fade: raw['fade'] as bool? ?? true,
      autoTuck: raw['autoTuck'] as bool? ?? false,
      roamEnabled: raw['roamEnabled'] as bool? ?? false,
      overlayEnabled: raw['overlayEnabled'] as bool? ?? false,
      agentEnabled: raw['agentEnabled'] as bool? ?? false,
      hiddenUntil: hidden > 0 ? DateTime.fromMillisecondsSinceEpoch(hidden) : null,
      canHost: raw['canHost'] as bool? ?? false,
      mcp: McpStatus.fromMap(raw['mcp']),
    );
  }

  bool hiddenAt(DateTime now) => hiddenUntil != null && hiddenUntil!.isAfter(now);
}

/// 一只可选的宠物（内置包或导入包）——`packs.list` 的一项。
class PetPackEntry {
  const PetPackEntry({required this.id, required this.name, required this.builtin, this.json});

  final String id;
  final String name;
  final bool builtin;

  /// pack.json 原文；坏包为 null。
  final String? json;

  static PetPackEntry fromMap(Map<Object?, Object?> raw) => PetPackEntry(
    id: raw['id'] as String? ?? '',
    name: raw['name'] as String? ?? '',
    builtin: raw['builtin'] as bool? ?? false,
    json: raw['json'] as String?,
  );
}

/// 导入结果（原生 `ImportResult`）。
class PetImportResult {
  const PetImportResult({required this.ok, this.id, this.name, this.replaced = false, this.error, this.detail});

  final bool ok;
  final String? id;
  final String? name;
  final bool replaced;
  final String? error;
  final String? detail;
}

/// 桥接单例。测试或无原生端时所有调用回退为默认值，不抛异常。
abstract final class PetBridge {
  static final prefsChanged = StreamController<PetSnapshot>.broadcast();
  static final scrollTarget = StreamController<String>.broadcast();
  static bool _bound = false;

  /// Registers the channel handler (also called lazily by every bridge call).
  static void ensureBound() => _ensureBound();

  static void _ensureBound() {
    if (_bound) return;
    _bound = true;
    _channel.setMethodCallHandler((call) async {
      switch (call.method) {
        case 'prefsChanged':
          prefsChanged.add(PetSnapshot.fromMap(call.arguments));
        case 'scrollTarget':
          if (call.arguments is String) scrollTarget.add(call.arguments as String);
      }
      return null;
    });
  }

  static Future<T?> _call<T>(String method, [Object? args]) async {
    _ensureBound();
    try {
      return await _channel.invokeMethod<T>(method, args);
    } on MissingPluginException {
      return null;
    } on PlatformException {
      return null;
    }
  }

  static Future<PetSnapshot> getPrefs() async {
    final raw = await _call<Object?>('prefs.get');
    return PetSnapshot.fromMap(raw);
  }

  static Future<PetSnapshot> setPref(String key, Object? value) async {
    final raw = await _call<Object?>('prefs.set', {'key': key, 'value': value});
    return raw == null ? PetSnapshot.fromMap(null) : PetSnapshot.fromMap(raw);
  }

  static Future<List<PetPackEntry>> listPacks() async {
    final raw = await _call<List<Object?>>('packs.list');
    if (raw == null) return const [];
    return [
      for (final item in raw)
        if (item is Map) PetPackEntry.fromMap(item),
    ];
  }

  static Future<Uint8List> sheetBytes(String id, String name) async {
    final raw = await _call<Uint8List>('packs.sheet', {'id': id, 'name': name});
    return raw ?? Uint8List(0);
  }

  static Future<PetImportResult> importPack(Uint8List bytes) async {
    final raw = await _call<Map<Object?, Object?>>('packs.import', bytes);
    if (raw == null) return const PetImportResult(ok: false, error: 'storage');
    return PetImportResult(
      ok: raw['ok'] as bool? ?? false,
      id: raw['id'] as String?,
      name: raw['name'] as String?,
      replaced: raw['replaced'] as bool? ?? false,
      error: raw['error'] as String?,
      detail: raw['detail'] as String?,
    );
  }

  static Future<bool> deletePack(String id) async =>
      await _call<bool>('packs.delete', {'id': id}) ?? false;

  static Future<bool> canHost() async => await _call<bool>('overlay.canHost') ?? false;

  static Future<void> openPermissionSettings() => _call<void>('overlay.openPermissionSettings');

  static Future<void> requestNotificationPermission() => _call<void>('overlay.requestNotificationPermission');

  static Future<void> setAppForeground(bool foreground) => _call<void>('app.setForeground', {'foreground': foreground});
}
