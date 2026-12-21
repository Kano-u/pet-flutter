// 桌宠消息悬浮窗的 Flutter 宿主：纯文字气泡与 dsh-ui 卡片都在这里渲染。
// 原生 PetVisualHost 负责窗口位置/尺寸/触摸与 TTL；这里负责绘制、测量、
// 收集卡片回答并通过 channel `deepy/pet_visual` 回传。

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';

import '../../l10n/l10n.dart';
import '../chat/dsh_ui/dsh_ui_model.dart';
import '../chat/dsh_ui/dsh_ui_reply.dart';
import '../chat/dsh_ui/dsh_ui_scope.dart';
import '../chat/dsh_ui/dsh_ui_widgets.dart';
import '../theme/app_icons.dart';
import '../theme/theme.dart';
import 'overlay_palette.dart';

const petVisualChannelName = 'deepy/pet_visual';

/// One popup message pushed by the native overlay engine.
@immutable
class PetVisualMessage {
  const PetVisualMessage({
    required this.id,
    required this.kind,
    this.text,
    this.source,
    this.interactive = false,
    this.maxWidth = 340,
    this.maxHeight = 520,
  });

  final String id;

  /// `text` (plain speech bubble) or `view` (dsh-ui card).
  final String kind;
  final String? text;
  final String? source;
  final bool interactive;
  final double maxWidth;
  final double maxHeight;

  static PetVisualMessage? fromMap(Object? raw) {
    final m = raw as Map?;
    if (m == null) return null;
    final id = m['id'];
    final kind = m['kind'];
    if (id is! String || kind is! String) return null;
    double numOr(Object? v, double fallback) => v is num && v.isFinite ? v.toDouble() : fallback;
    return PetVisualMessage(
      id: id,
      kind: kind,
      text: m['text'] is String ? m['text'] as String : null,
      source: m['source'] is String ? m['source'] as String : null,
      interactive: m['interactive'] == true,
      maxWidth: numOr(m['maxWidth'], 340),
      maxHeight: numOr(m['maxHeight'], 520),
    );
  }
}

class PetVisualHost extends StatefulWidget {
  const PetVisualHost({
    super.key,
    this.channel = const MethodChannel(petVisualChannelName),
    this.onShown,
  });

  final MethodChannel channel;

  /// Called whenever a new message arrives, so the host can refresh appearance prefs.
  final VoidCallback? onShown;

  @override
  State<PetVisualHost> createState() => _PetVisualHostState();
}

class _PetVisualHostState extends State<PetVisualHost> {
  PetVisualMessage? _message;
  PetTail _tail = PetTail.down;
  double _tailAt = 0;
  DshUiReply? _reply;
  String? _reportedKey;
  bool _textFocused = false;
  Timer? _readyRetry;
  int _readyAttempts = 0;

  @override
  void initState() {
    super.initState();
    widget.channel.setMethodCallHandler(_handle);
    FocusManager.instance.addListener(_onFocusChanged);
    WidgetsBinding.instance.addPostFrameCallback((_) => unawaited(_announceReady()));
  }

  /// The native side may not have installed its channel handler yet when the
  /// engine starts; retry until it acknowledges.
  Future<void> _announceReady() async {
    if (!mounted) return;
    try {
      final ok = await widget.channel.invokeMethod<bool>('ready');
      if (ok == true) return;
    } on MissingPluginException {
      // Native handler not ready yet.
    } on PlatformException {
      // Retry below.
    }
    if (!mounted || _readyAttempts++ >= 40) return;
    _readyRetry = Timer(const Duration(milliseconds: 250), () => unawaited(_announceReady()));
  }

  @override
  void dispose() {
    _readyRetry?.cancel();
    FocusManager.instance.removeListener(_onFocusChanged);
    widget.channel.setMethodCallHandler(null);
    super.dispose();
  }

  void _onFocusChanged() {
    final focus = FocusManager.instance.primaryFocus;
    final context = focus?.context;
    final editing = context != null &&
        (context.widget is EditableText || context.findAncestorWidgetOfExactType<EditableText>() != null);
    if (editing == _textFocused) return;
    _textFocused = editing;
    _invoke('focus', {'id': _message?.id, 'focused': editing});
  }

  Future<void> _invoke(String method, Object? args) async {
    try {
      await widget.channel.invokeMethod<Object?>(method, args);
    } on MissingPluginException {
      // Tests / no native side.
    } on PlatformException {
      // Window went away.
    }
  }

  Future<Object?> _handle(MethodCall call) async {
    switch (call.method) {
      case 'show':
        final message = PetVisualMessage.fromMap(call.arguments);
        if (message == null) return null;
        widget.onShown?.call();
        if (!mounted) return null;
        setState(() {
          _message = message;
          _reply = null;
          _tail = PetTail.down;
          _tailAt = 0;
          _reportedKey = null;
        });
        return null;
      case 'clear':
        final id = call.arguments is Map ? (call.arguments as Map)['id'] : call.arguments;
        if (id is String && _message != null && _message!.id != id) return null;
        if (!mounted) return null;
        setState(() {
          _message = null;
          _reply = null;
          _reportedKey = null;
        });
        return null;
      case 'placement':
        final m = call.arguments as Map?;
        if (m == null) return null;
        final id = m['id'];
        if (id is String && _message != null && _message!.id != id) return null;
        final tail = switch (m['tail']) {
          'up' => PetTail.up,
          'left' => PetTail.left,
          'right' => PetTail.right,
          _ => PetTail.down,
        };
        final at = m['tailAt'];
        if (!mounted) return null;
        setState(() {
          _tail = tail;
          _tailAt = at is num ? at.toDouble() : 0;
        });
        return null;
      case 'validate':
        // 原生 MCP 在显示前先问一遍：解析结果 invalid 时直接返回失败，而不是乐观报 displayed。
        final source = call.arguments is Map ? (call.arguments as Map)['source'] : null;
        if (source is! String) return null;
        return _validateSource(source);
    }
    return null;
  }

  /// null when [raw] parses to a drawable view, else the issue text (path：message).
  static String? _validateSource(String raw) {
    final trimmed = _extractSource(raw);
    if (trimmed.isEmpty) return appL10n.viewUiEmptyCode;
    return switch (parseDshUi(trimmed)) {
      DshUiParsed() => null,
      DshUiInvalid(:final error) => error.toString(),
    };
  }

  void _reportOnce(String key, Future<void> Function() report) {
    if (_reportedKey == key) return;
    _reportedKey = key;
    // Callers already run from a post-frame layout callback.
    unawaited(report());
  }

  Future<bool> _sendReply(String text) async {
    final message = _message;
    if (message == null) return false;
    try {
      final ok = await widget.channel.invokeMethod<bool>('reply', {'id': message.id, 'text': text});
      if (ok == false) return false;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    }
    if (!mounted) return true;
    final reply = parseDshUiReply(text);
    if (reply != null) setState(() => _reply = reply);
    return true;
  }

  @override
  Widget build(BuildContext context) {
    final message = _message;
    if (message == null) return const SizedBox.shrink();
    final palette = OverlayPalette.of(context);
    final Widget child;
    if (message.kind == 'view') {
      final view = _parseView(message.source);
      final Widget content = view == null
          ? _ErrorCard(text: _parseError(message.source))
          : DshUiCard(
              key: ValueKey('pet-card-${message.id}'),
              view: view,
              memoryKey: message.id,
            );
      final state = _reply == null ? DshUiState.live : DshUiState(DshUiInteraction.answered, reply: _reply);
      final width = message.maxWidth;
      final height = message.maxHeight;
      const closeBar = 34.0;
      child = DshUiScope(
        sessionId: 'pet',
        messageId: message.id,
        state: state,
        onReply: _sendReply,
        child: _MeasureSize(
          onSize: (size) {
            _reportOnce(
              '${message.id}:${size.width}:${size.height}',
              () => _invoke('size', {
                'id': message.id,
                'kind': 'view',
                'w': size.width,
                'h': size.height,
              }),
            );
          },
          child: SizedBox(
            width: width,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                SizedBox(
                  height: closeBar,
                  child: Align(
                    alignment: Alignment.centerRight,
                    child: _OverlayCloseButton(
                      key: const ValueKey('pet-view-close'),
                      palette: palette,
                      onTap: () => unawaited(_invoke('dismiss', {'id': message.id})),
                    ),
                  ),
                ),
                ConstrainedBox(
                  constraints: BoxConstraints(maxHeight: math.max(120.0, height - closeBar)),
                  child: SingleChildScrollView(
                    primary: false,
                    child: Padding(
                      padding: const EdgeInsets.all(12),
                      child: content,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      );
    } else {
      final text = message.text ?? '';
      child = GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: () => unawaited(_invoke('dismiss', {'id': message.id})),
        child: PetTextBubble(
          key: ValueKey('pet-bubble-${message.id}'),
          text: text,
          tail: _tail,
          tailAt: _tailAt,
          palette: palette,
          onCardSize: (w, h) {
            _reportOnce(
              '${message.id}:$w:$h',
              () => _invoke('size', {
                'id': message.id,
                'kind': 'text',
                'w': w,
                'h': h,
                'tailPx': PetBubbleMetrics.tailH,
                'shadePx': PetBubbleMetrics.shade,
              }),
            );
          },
        ),
      );
    }
    return Material(
      type: MaterialType.transparency,
      child: Align(
        alignment: Alignment.topLeft,
        child: _PopupReveal(key: ValueKey('reveal-${message.id}'), child: child),
      ),
    );
  }

  static String _extractSource(String? raw) {
    final text = raw ?? '';
    final fence = RegExp(r'```dsh-ui\s*\r?\n([\s\S]*?)\r?\n?```').firstMatch(text);
    return (fence?.group(1) ?? text).trim();
  }

  static DshUiView? _parseView(String? source) {
    final trimmed = _extractSource(source);
    if (trimmed.isEmpty) return null;
    return switch (parseDshUi(trimmed)) {
      DshUiParsed(:final view) => view,
      DshUiInvalid() => null,
    };
  }

  static String _parseError(String? source) {
    final trimmed = _extractSource(source);
    if (trimmed.isEmpty) return appL10n.viewUiInvalidJson('');
    return switch (parseDshUi(trimmed)) {
      DshUiParsed() => '',
      DshUiInvalid(:final error) => appL10n.viewUiResendMessage(error),
    };
  }
}

/// 新消息出现时的轻微放大；只动缩放、不动透明度——悬浮窗在后台时引擎可能暂停出帧，
/// 停在半途的透明度会让气泡/卡片停在半透明状态。系统关了动画就直接显示。
class _PopupReveal extends StatelessWidget {
  const _PopupReveal({super.key, required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context) {
    final reduced = MediaQuery.maybeDisableAnimationsOf(context) ?? false;
    if (reduced) return child;
    return TweenAnimationBuilder<double>(
      tween: Tween(begin: 0, end: 1),
      duration: const Duration(milliseconds: 160),
      curve: Curves.easeOutCubic,
      child: child,
      builder: (context, t, child) =>
          Transform.scale(scale: 0.97 + 0.03 * t, alignment: Alignment.center, child: child),
    );
  }
}

/// 可视化卡片 / 选项 / 图表悬浮窗右上角的关闭键：点一下直接收起当前弹窗。
class _OverlayCloseButton extends StatelessWidget {
  const _OverlayCloseButton({super.key, required this.palette, required this.onTap});

  final OverlayPalette palette;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      button: true,
      label: appL10n.commonClose,
      child: Material(
        color: palette.fill,
        shape: CircleBorder(side: BorderSide(color: palette.stroke)),
        elevation: 2,
        shadowColor: palette.shadow,
        child: InkWell(
          customBorder: const CircleBorder(),
          onTap: onTap,
          child: SizedBox(
            width: 30,
            height: 30,
            child: Icon(AppIcons.close, size: 16, color: palette.ink),
          ),
        ),
      ),
    );
  }
}

class _ErrorCard extends StatelessWidget {
  const _ErrorCard({required this.text});

  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return GlassSurface(
      tier: GlassTier.card,
      borderRadius: AppShape.radiusLg,
      padding: const EdgeInsets.all(16),
      child: Text(text, style: theme.textTheme.bodyMedium?.copyWith(color: theme.colorScheme.onSurface)),
    );
  }
}

/// Reports its child's laid-out size once per size change.
class _MeasureSize extends SingleChildRenderObjectWidget {
  const _MeasureSize({required this.onSize, required Widget super.child});

  final ValueChanged<Size> onSize;

  @override
  RenderObject createRenderObject(BuildContext context) => _RenderMeasureSize(onSize);

  @override
  void updateRenderObject(BuildContext context, _RenderMeasureSize renderObject) {
    renderObject.onSize = onSize;
  }
}

class _RenderMeasureSize extends RenderProxyBox {
  _RenderMeasureSize(this.onSize);

  ValueChanged<Size> onSize;
  Size? _last;

  @override
  void performLayout() {
    super.performLayout();
    final current = size;
    if (current == _last) return;
    _last = current;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (attached) onSize(current);
    });
  }
}

/// Plain-text speech bubble ported from dsh-go's BubbleView / BubbleBackground.
class PetTextBubble extends StatefulWidget {
  const PetTextBubble({
    super.key,
    required this.text,
    required this.tail,
    required this.tailAt,
    required this.palette,
    required this.onCardSize,
  });

  final String text;
  final PetTail tail;
  final double tailAt;
  final OverlayPalette palette;
  final void Function(double width, double height) onCardSize;

  @override
  State<PetTextBubble> createState() => _PetTextBubbleState();
}

class _PetTextBubbleState extends State<PetTextBubble> {
  String? _reportedKey;

  @override
  Widget build(BuildContext context) {
    final scaler = MediaQuery.textScalerOf(context);
    final direction = Directionality.of(context);
    final style = TextStyle(
      fontSize: PetBubbleMetrics.fontSize,
      fontWeight: FontWeight.w500,
      letterSpacing: 0.1,
      color: widget.palette.ink,
      height: PetBubbleMetrics.lineHeight,
    );
    final painter = TextPainter(
      text: TextSpan(text: widget.text, style: style),
      textDirection: direction,
      textScaler: scaler,
      maxLines: PetBubbleMetrics.maxLines,
      ellipsis: '…',
    )..layout(maxWidth: PetBubbleMetrics.maxTextWidth);
    // 向上取整再布局，避免亚像素宽度让文字在卡片里二次换行。
    final textW = math.min(painter.width.ceilToDouble(), PetBubbleMetrics.maxTextWidth);
    final textH = painter.height;
    painter.dispose();

    final cardW = textW + 2 * PetBubbleMetrics.padH;
    final cardH = textH + 2 * PetBubbleMetrics.padV;
    final side = widget.tail == PetTail.left || widget.tail == PetTail.right;
    final totalW = cardW + 2 * PetBubbleMetrics.shade + (side ? PetBubbleMetrics.tailH : 0);
    final totalH = cardH + 2 * PetBubbleMetrics.shade + (side ? 0 : PetBubbleMetrics.tailH);

    final reportKey = '${widget.text}|$cardW|$cardH';
    if (_reportedKey != reportKey) {
      _reportedKey = reportKey;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) widget.onCardSize(cardW, cardH);
      });
    }

    final textLeft = PetBubbleMetrics.shade +
        (widget.tail == PetTail.left ? PetBubbleMetrics.tailH : 0) +
        PetBubbleMetrics.padH;
    final textTop = PetBubbleMetrics.shade +
        (widget.tail == PetTail.up ? PetBubbleMetrics.tailH : 0) +
        PetBubbleMetrics.padV;

    return SizedBox(
      width: totalW,
      height: totalH,
      child: Stack(
        children: [
          Positioned.fill(
            child: CustomPaint(
              painter: PetBubblePainter(
                palette: widget.palette,
                tail: widget.tail,
                tailAt: widget.tailAt,
              ),
            ),
          ),
          Positioned(
            left: textLeft,
            top: textTop,
            width: textW,
            child: Text(
              widget.text,
              maxLines: PetBubbleMetrics.maxLines,
              overflow: TextOverflow.ellipsis,
              softWrap: true,
              style: style,
            ),
          ),
        ],
      ),
    );
  }
}
