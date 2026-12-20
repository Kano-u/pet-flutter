// Desktop pet adaptation of dsh-go's dsh_ui_actions_image.dart.
// Only the picture-scope hooks the card widgets read are kept; saving and
// sharing pictures is not part of the pet popup.

import 'package:flutter/widgets.dart';

/// Inside a picture being drawn (always absent in the pet popup).
class DshUiPictureScope extends InheritedWidget {
  const DshUiPictureScope({super.key, this.seeds = const {}, required super.child});

  final Map<String, Object?> seeds;

  static bool drawing(BuildContext context) => context.getInheritedWidgetOfExactType<DshUiPictureScope>() != null;

  static Object? seedOf(BuildContext context, String key) =>
      context.getInheritedWidgetOfExactType<DshUiPictureScope>()?.seeds[key];

  @override
  bool updateShouldNotify(DshUiPictureScope old) => false;
}

/// A widget's state that holds something shown but not sent (a multi-choice
/// card's ticked options).
abstract interface class DshUiPictureSeed {
  String get pictureKey;

  Object? get pictureSeed;
}
