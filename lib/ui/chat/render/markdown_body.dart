// Minimal MarkdownBody for the pet overlay's dsh-ui cards.
// Same public surface as dsh-go's chat/render/markdown_body.dart as far as the
// dsh-ui renderer uses it: `MarkdownBody(text:, selectable:, secondary:)`.
// Full chat markdown (code highlight, math, images, links) is owned by dsh-go,
// not the desktop pet overlay.

import 'package:flutter/material.dart';
import 'package:gpt_markdown/gpt_markdown.dart';

import '../../theme/theme.dart';

class MarkdownBody extends StatelessWidget {
  const MarkdownBody({
    super.key,
    required this.text,
    this.selectable = false,
    this.secondary = false,
  });

  final String text;
  final bool selectable;
  final bool secondary;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final base = AppType.chatBody(
      context,
      color: secondary ? theme.colorScheme.onSurfaceVariant : theme.colorScheme.onSurface,
    );
    final body = GptMarkdown(text, style: base);
    return selectable ? SelectionArea(child: body) : body;
  }
}
