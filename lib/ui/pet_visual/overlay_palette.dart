// 悬浮窗消息弹窗的雾蓝配色与纯文字气泡绘制。
// 颜色与几何取自 dsh-go 的 OverlayViews.kt（OverlayPalette / BubbleBackground /
// BubbleView），和 pet-flutter 原生的 OverlayLook.kt 保持一致，只为让纯文字气泡与
// dsh-ui 卡片由同一个 Flutter 悬浮窗渲染。

import 'dart:math' as math;

import 'package:flutter/material.dart';

/// Which way the bubble's tail points.
enum PetTail { down, up, left, right }

class OverlayPalette {
  const OverlayPalette({
    required this.fill,
    required this.stroke,
    required this.ink,
    required this.muted,
    required this.pressed,
    required this.accent,
    required this.onAccent,
    required this.tonal,
    required this.onTonal,
    required this.danger,
    required this.surfaceTop,
    required this.surfaceBottom,
    required this.rim,
    required this.hairline,
    required this.shadow,
    required this.field,
  });

  final Color fill;
  final Color stroke;
  final Color ink;
  final Color muted;
  final Color pressed;
  final Color accent;
  final Color onAccent;
  final Color tonal;
  final Color onTonal;
  final Color danger;
  final Color surfaceTop;
  final Color surfaceBottom;
  final Color rim;
  final Color hairline;
  final Color shadow;
  final Color field;

  static const light = OverlayPalette(
    fill: Color(0xFFFBFCFF),
    stroke: Color(0xFFDCE0E8),
    ink: Color(0xFF1E232E),
    muted: Color(0xFF646974),
    pressed: Color(0xFFE7EBF4),
    accent: Color(0xFF4B67B4),
    onAccent: Color(0xFFFFFFFF),
    tonal: Color(0xFFDEE8FF),
    onTonal: Color(0xFF213262),
    danger: Color(0xFFB3261E),
    surfaceTop: Color(0xFFFDFDFF),
    surfaceBottom: Color(0xFFF5F7FC),
    rim: Color(0xE6FFFFFF),
    hairline: Color(0x1F0B152D),
    shadow: Color(0x330B152D),
    field: Color(0xFFEBEEF5),
  );

  static const dark = OverlayPalette(
    fill: Color(0xFF232730),
    stroke: Color(0xFF343841),
    ink: Color(0xFFE6E9F0),
    muted: Color(0xFF9A9EA9),
    pressed: Color(0xFF2D323C),
    accent: Color(0xFF97B1F0),
    onAccent: Color(0xFF121C34),
    tonal: Color(0xFF2E3C5F),
    onTonal: Color(0xFFD8E1F6),
    danger: Color(0xFFFFB4AB),
    surfaceTop: Color(0xFF2C313C),
    surfaceBottom: Color(0xFF262A34),
    rim: Color(0x24FFFFFF),
    hairline: Color(0x1AFFFFFF),
    shadow: Color(0x8C000000),
    field: Color(0xFF383D49),
  );

  static OverlayPalette of(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark ? dark : light;
}

/// 气泡的度量与绘制（与 dsh-go BubbleView / BubbleBackground 一致）。
abstract final class PetBubbleMetrics {
  static const radius = 16.0;
  static const padH = 14.0;
  static const padV = 9.0;
  static const tailW = 14.0;
  static const tailH = 7.0;
  static const shade = 8.0;
  static const strokeW = 1.0;
  static const maxWidth = 240.0;
  static const maxTextWidth = maxWidth - 2 * padH;
  static const maxLines = 6;
  static const fontSize = 14.5;
}

class PetBubblePainter extends CustomPainter {
  const PetBubblePainter({
    required this.palette,
    required this.tail,
    required this.tailAt,
    this.tailW = PetBubbleMetrics.tailW,
    this.tailH = PetBubbleMetrics.tailH,
    this.shade = PetBubbleMetrics.shade,
    this.strokeW = PetBubbleMetrics.strokeW,
    this.radius = PetBubbleMetrics.radius,
  });

  final OverlayPalette palette;
  final PetTail tail;
  final double tailAt;
  final double tailW;
  final double tailH;
  final double shade;
  final double strokeW;
  final double radius;

  @override
  void paint(Canvas canvas, Size size) {
    final inset = strokeW / 2 + shade;
    final box = Rect.fromLTRB(
      inset + (tail == PetTail.left ? tailH : 0),
      inset + (tail == PetTail.up ? tailH : 0),
      size.width - inset - (tail == PetTail.right ? tailH : 0),
      size.height - inset - (tail == PetTail.down ? tailH : 0),
    );
    final card = Path()..addRRect(RRect.fromRectAndRadius(box, Radius.circular(radius)));
    final tailPath = Path();
    final at = tailAt + shade;
    switch (tail) {
      case PetTail.down:
      case PetTail.up:
        final tx = at.clamp(box.left + radius, math.max(box.left + radius, box.right - radius)).toDouble();
        final edge = tail == PetTail.down ? box.bottom - strokeW : box.top + strokeW;
        final tip = tail == PetTail.down ? box.bottom + tailH : box.top - tailH;
        tailPath
          ..moveTo(tx - tailW / 2, edge)
          ..lineTo(tx, tip)
          ..lineTo(tx + tailW / 2, edge);
      case PetTail.left:
      case PetTail.right:
        final ty = at.clamp(box.top + tailW / 2, math.max(box.top + tailW / 2, box.bottom - tailW / 2)).toDouble();
        final edge = tail == PetTail.right ? box.right - strokeW : box.left + strokeW;
        final tip = tail == PetTail.right ? box.right + tailH : box.left - tailH;
        tailPath
          ..moveTo(edge, ty - tailW / 2)
          ..lineTo(tip, ty)
          ..lineTo(edge, ty + tailW / 2);
    }
    tailPath.close();
    final path = Path.combine(PathOperation.union, card, tailPath);

    // Soft cool-ink shadow underneath (dsh-go uses Paint.setShadowLayer).
    final shadow = Paint()
      ..color = palette.shadow
      ..maskFilter = MaskFilter.blur(BlurStyle.normal, shade * 0.75);
    canvas.save();
    canvas.translate(0, shade * 0.3);
    canvas.drawPath(path, shadow);
    canvas.restore();

    final fill = Paint()
      ..shader = LinearGradient(
        begin: Alignment.topCenter,
        end: Alignment.bottomCenter,
        colors: [palette.surfaceTop, palette.surfaceBottom],
      ).createShader(box);
    canvas.drawPath(path, fill);

    final fade = math.min(box.height / 3, radius * 1.5);
    final rim = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = strokeW
      ..shader = LinearGradient(
        begin: Alignment.topCenter,
        end: Alignment.bottomCenter,
        colors: [palette.rim, palette.rim.withAlpha(0)],
      ).createShader(Rect.fromLTWH(box.left, box.top, box.width, fade));
    canvas.drawPath(path, rim);

    final hairline = Paint()
      ..color = palette.hairline
      ..style = PaintingStyle.stroke
      ..strokeWidth = strokeW;
    canvas.drawPath(path, hairline);
  }

  @override
  bool shouldRepaint(PetBubblePainter old) =>
      old.palette != palette || old.tail != tail || old.tailAt != tailAt || old.radius != radius;
}
