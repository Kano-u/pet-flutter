// 宠物包列表与导入（源自 dsh-go 的 pets/pet_library.dart 的精华版）。
//
// 内置包在 Android assets 里、导入包在 filesDir/pets/<id>，都由原生
// （PetLibrary/PetImporter）列出和校验；Dart 侧只做解析、预览和状态。

import 'dart:convert';
import 'dart:typed_data';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../l10n/l10n.dart';
import 'pet_bridge.dart';
import 'pet_pack.dart';
import 'pet_prefs.dart';
import 'pet_state.dart';

/// 导入的包用自带的 id（任意 `[a-z0-9][a-z0-9._-]{0,63}`），非内置即用户包。
bool isUserPet(String id) => id != noPetId && !builtInPets.contains(id);

enum PetImportProblem { notAZip, noPack, badPack, missingSheet, badSheet, tooLarge, storage }

/// 导入失败（带原生校验的一句话原因）。
class PetImportException implements Exception {
  const PetImportException(this.problem, [this.detail]);

  final PetImportProblem problem;
  final String? detail;

  @override
  String toString() => 'PetImportException($problem, $detail)';
}

/// What went wrong with a pack, in words.
String petImportProblemText(L10n l10n, PetImportException error) => switch (error.problem) {
  PetImportProblem.notAZip => l10n.botsPetImportNotZip,
  PetImportProblem.noPack => l10n.botsPetImportNoPack,
  PetImportProblem.badPack => l10n.botsPetImportBadPack(error.detail ?? ''),
  PetImportProblem.missingSheet => l10n.botsPetImportMissingSheet(error.detail ?? ''),
  PetImportProblem.badSheet => l10n.botsPetImportBadSheet(error.detail ?? ''),
  PetImportProblem.tooLarge => l10n.botsPetImportTooLarge,
  PetImportProblem.storage => l10n.botsPetImportStorage,
};

PetImportProblem _problemOf(String? name) => switch (name) {
  'NotZip' => PetImportProblem.notAZip,
  'NoPack' => PetImportProblem.noPack,
  'BadPack' => PetImportProblem.badPack,
  'MissingSheet' => PetImportProblem.missingSheet,
  'BadSheet' => PetImportProblem.badSheet,
  'TooLarge' => PetImportProblem.tooLarge,
  _ => PetImportProblem.storage,
};

/// 一只宠物的包（解析后）。加载失败时为 null。
final petPackProvider = FutureProvider.family<PetPack?, String>((ref, id) async {
  if (id == noPetId) return null;
  final entries = await PetBridge.listPacks();
  for (final e in entries) {
    if (e.id != id || e.json == null) continue;
    try {
      final raw = jsonDecode(e.json!);
      if (raw is Map) return PetPack.parse({for (final kv in raw.entries) '${kv.key}': kv.value});
    } on Object {
      return null;
    }
  }
  return null;
});

/// 当前选中的宠物包（无宠物 / 坏包时为 null）。
final currentPetPackProvider = Provider<PetPack?>((ref) {
  final id = ref.watch(petPrefsProvider.select((p) => p.packId));
  if (id == noPetId) return null;
  return ref.watch(petPackProvider(id)).value;
});

/// 导入的宠物包（按 id 排序，与原生 `PetLibrary.list` 一致）。
class UserPetsController extends AsyncNotifier<List<PetPack>> {
  @override
  Future<List<PetPack>> build() async {
    final entries = await PetBridge.listPacks();
    final out = <PetPack>[];
    for (final e in entries) {
      if (e.builtin || e.json == null) continue;
      try {
        final raw = jsonDecode(e.json!);
        if (raw is Map) out.add(PetPack.parse({for (final kv in raw.entries) '${kv.key}': kv.value}));
      } on Object {
        // 坏包跳过（原生 list 已过滤；这里只是兜底）。
      }
    }
    out.sort((a, b) => a.id.compareTo(b.id));
    return out;
  }

  /// 校验并安装一个 pack zip；同 id 的旧包被替换。
  Future<({PetPack pack, bool replaced})> import(Uint8List bytes) async {
    final r = await PetBridge.importPack(bytes);
    if (!r.ok) throw PetImportException(_problemOf(r.error), r.detail);
    final id = r.id!;
    ref.invalidate(petPackProvider(id));
    final pack = await ref.read(petPackProvider(id).future);
    state = AsyncData(await build());
    if (pack == null) throw const PetImportException(PetImportProblem.storage);
    return (pack: pack, replaced: r.replaced);
  }

  /// 删除一只导入的宠物。失败时抛出，宠物保持原样。
  Future<void> remove(String id) async {
    final ok = await PetBridge.deletePack(id);
    if (!ok) {
      state = AsyncData(await build());
      throw StateError('remove failed: $id');
    }
    ref.invalidate(petPackProvider(id));
    state = AsyncData(await build());
  }
}

final userPetsProvider = AsyncNotifierProvider<UserPetsController, List<PetPack>>(UserPetsController.new);
