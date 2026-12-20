// Desktop pet adaptation of dsh-go's dsh_ui_actions.dart.
// The pet popup has no long-press sheet (full screen / save / share / copy),
// so the wrappers just pass their child through.

import 'package:flutter/widgets.dart';

import 'dsh_ui_model.dart';

class DshUiCardActions extends StatelessWidget {
  const DshUiCardActions({super.key, required this.view, required this.child});

  final DshUiView view;
  final Widget child;

  @override
  Widget build(BuildContext context) => child;
}

class DshUiPieceActions extends StatelessWidget {
  const DshUiPieceActions({super.key, required this.node, required this.child});

  final DshUiNode node;
  final Widget child;

  @override
  Widget build(BuildContext context) => child;
}
