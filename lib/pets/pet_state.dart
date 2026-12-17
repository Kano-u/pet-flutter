// 宠物状态名与尺寸的精华版（源自 dsh-go 的 pets/pet_state.dart）。
// 完整状态机在原生引擎（Kotlin）里；Dart 侧只需要动画名与尺寸枚举做预览。

import '../l10n/l10n.dart';

/// The pet's states, in Clawd on Desk's names (the keys of `states` in pack.json).
enum PetStateName {
  idle,
  thinking,
  working,
  juggling,
  sweeping,
  notification,
  attention,
  error,
  carrying,
  sleeping,
  waking;

  /// Unknown names read as [idle].
  static PetStateName fromName(String? name) => values.asNameMap()[name] ?? idle;
}

/// The sizes in 宠物设置, by body height: three presets plus [custom] at the
/// height the person dragged to. The name is the persisted value.
enum PetSize {
  small,
  medium,
  large,
  custom;

  /// The three with a height of their own.
  static const presets = [small, medium, large];

  /// 自定义's range, dp of body height: half to three times 标准.
  static const customMin = 15.0, customMax = 90.0;

  String get label => switch (this) {
    small => appL10n.stateSizeSmall,
    medium => appL10n.stateSizeStandard,
    large => appL10n.stateSizeLarge,
    custom => appL10n.stateSizeCustom,
  };

  /// Target height of the pet's body (its pack's `contentBox`), dp. The
  /// drawn size snaps to a whole number of device pixels per art pixel.
  /// [custom] has none of its own: [PetPrefs] holds it.
  double get bodyHeight => switch (this) {
    small => 22,
    medium || custom => 30,
    large => 40,
  };

  static PetSize fromName(String? name) => values.asNameMap()[name] ?? medium;
}

/// 「不显示」: the picker's last option, no pet.
const noPetId = 'none';
