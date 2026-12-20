// Minimal code block used by dsh-ui's plugin controls when a view has a code
// node. dsh-go's chat code block (Mist highlight + copy) is not needed here.

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../../l10n/l10n.dart';
import '../../theme/app_icons.dart';
import '../../theme/theme.dart';

/// Plain-text stand-in for dsh-go's syntax highlighter (highlighted code is
/// not needed in the pet popup).
TextSpan highlightCode(
  String code,
  String? language,
  Brightness brightness, {
  TextStyle? style,
  Object? accent,
  Object? syntax,
}) => TextSpan(text: code, style: style ?? AppType.mono());

class CodeBlock extends StatelessWidget {
  const CodeBlock({super.key, required this.code, this.language, this.maxHeight});

  final String code;
  final String? language;
  final double? maxHeight;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final content = Container(
      width: double.infinity,
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(12),
      ),
      child: SelectableText(code, style: AppType.monoLabel(color: theme.colorScheme.onSurface)),
    );
    final box = maxHeight == null
        ? content
        : ConstrainedBox(constraints: BoxConstraints(maxHeight: maxHeight!), child: SingleChildScrollView(child: content));
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      mainAxisSize: MainAxisSize.min,
      children: [
        if (language != null && language!.isNotEmpty)
          Row(
            children: [
              Expanded(
                child: Text(
                  language!,
                  style: AppType.monoLabel(color: theme.colorScheme.onSurfaceVariant),
                ),
              ),
              IconButton(
                tooltip: context.l10n.commonCopy,
                icon: const Icon(AppIcons.copy, size: 18),
                onPressed: () => Clipboard.setData(ClipboardData(text: code)),
              ),
            ],
          ),
        box,
      ],
    );
  }
}
