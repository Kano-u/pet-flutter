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
    ink: Color(0xFF1B2230),
    muted: Color(0xFF646974),
    pressed: Color(0xFFE7EBF4),
    accent: Color(0xFF4B67B4),
    onAccent: Color(0xFFFFFFFF),
    tonal: Color(0xFFDEE8FF),
    onTonal: Color(0xFF213262),
    danger: Color(0xFFB3261E),
    surfaceTop: Color(0xFFFFFFFF),
    surfaceBottom: Color(0xFFF0F4FF),
    rim: Color(0xF2FFFFFF),
    hairline: Color(0x1A0B152D),
    shadow: Color(0x330B152D),
    field: Color(0xFFEBEEF5),
  );

  static const dark = OverlayPalette(
    fill: Color(0xFF232730),
    stroke: Color(0xFF343841),
    ink: Color(0xFFE9ECF3),
    muted: Color(0xFF9A9EA9),
    pressed: Color(0xFF2D323C),
    accent: Color(0xFF97B1F0),
    onAccent: Color(0xFF121C34),
    tonal: Color(0xFF2E3C5F),
    onTonal: Color(0xFFD8E1F6),
    danger: Color(0xFFFFB4AB),
    surfaceTop: Color(0xFF303644),
    surfaceBottom: Color(0xFF252A35),
    rim: Color(0x30FFFFFF),
    hairline: Color(0x24FFFFFF),
    shadow: Color(0x8C000000),
    field: Color(0xFF383D49),
  );

  static OverlayPalette of(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark ? dark : light;
}

/// 气泡的度量与绘制（在 dsh-go BubbleView / BubbleBackground 的基础上
/// 放大了圆角、留白与字号，尾巴改为圆角水滴形，并加了一层淡主色光泽）。
abstract final class PetBubbleMetrics {
  static const radius = 18.0;
  static const padH = 16.0;
  static const padV = 11.0;
  static const tailW = 18.0;
  static const tailH = 9.0;
  static const shade = 10.0;
  static const strokeW = 1.0;
  static const maxWidth = 248.0;
  static const maxTextWidth = maxWidth - 2 * padH;
  static const maxLines = 6;
  static const fontSize = 15.0;
  static const lineHeight = 1.36;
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
    final path = Path.combine(PathOperation.union, card, _tailPath(box));

    // 柔和的两层冷墨投影（dsh-go 用 Paint.setShadowLayer；这里叠一层主投影）。
    final shadow = Paint()
      ..color = palette.shadow
      ..maskFilter = MaskFilter.blur(BlurStyle.normal, shade * 0.85);
    canvas.save();
    canvas.translate(0, shade * 0.36);
    canvas.drawPath(path, shadow);
    canvas.restore();

    final fill = Paint()
      ..shader = LinearGradient(
        begin: Alignment.topCenter,
        end: Alignment.bottomCenter,
        colors: [palette.surfaceTop, palette.surfaceBottom],
      ).createShader(box);
    canvas.drawPath(path, fill);

    // 左上角一抹很淡的主色光泽，让白底不再死板。
    canvas.save();
    canvas.clipPath(path);
    final wash = Paint()
      ..shader = RadialGradient(
        center: const Alignment(-0.75, -1.1),
        radius: 1.7,
        colors: [palette.accent.withValues(alpha: 0.14), palette.accent.withValues(alpha: 0)],
      ).createShader(box);
    canvas.drawRect(box, wash);
    canvas.restore();

    final fade = math.min(box.height / 3, radius * 1.6);
    final rim = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = strokeW
      ..strokeJoin = StrokeJoin.round
      ..shader = LinearGradient(
        begin: Alignment.topCenter,
        end: Alignment.bottomCenter,
        colors: [palette.rim, palette.rim.withValues(alpha: 0)],
      ).createShader(Rect.fromLTWH(box.left, box.top, box.width, fade));
    canvas.drawPath(path, rim);

    final hairline = Paint()
      ..color = Color.alphaBlend(palette.accent.withValues(alpha: 0.10), palette.hairline)
      ..style = PaintingStyle.stroke
      ..strokeWidth = strokeW
      ..strokeJoin = StrokeJoin.round;
    canvas.drawPath(path, hairline);
  }

  /// 圆角水滴形尾巴：底部两角略收窄，尖端用小圆弧收口。
  Path _tailPath(Rect box) {
    final path = Path();
    final at = tailAt + shade;
    final half = tailW / 2;
    switch (tail) {
      case PetTail.down:
      case PetTail.up:
        final down = tail == PetTail.down;
        final dir = down ? 1.0 : -1.0;
        final tx = at.clamp(box.left + radius, math.max(box.left + radius, box.right - radius)).toDouble();
        final anchor = down ? box.bottom - 2 : box.top + 2;
        final tip = down ? box.bottom + tailH : box.top - tailH;
        path
          ..moveTo(tx - half, anchor)
          ..lineTo(tx - 2.4, tip - dir * 1.8)
          ..quadraticBezierTo(tx, tip + dir * 1.0, tx + 2.4, tip - dir * 1.8)
          ..lineTo(tx + half, anchor)
          ..close();
      case PetTail.left:
      case PetTail.right:
        final right = tail == PetTail.right;
        final dir = right ? 1.0 : -1.0;
        final ty = at.clamp(box.top + tailW / 2, math.max(box.top + tailW / 2, box.bottom - tailW / 2)).toDouble();
        final anchor = right ? box.right - 2 : box.left + 2;
        final tip = right ? box.right + tailH : box.left - tailH;
        path
          ..moveTo(anchor, ty - half)
          ..lineTo(tip - dir * 1.8, ty - 2.4)
          ..quadraticBezierTo(tip + dir * 1.0, ty, tip - dir * 1.8, ty + 2.4)
          ..lineTo(anchor, ty + half)
          ..close();
    }
    return path;
  }

  @override
  bool shouldRepaint(PetBubblePainter old) =>
      old.palette != palette || old.tail != tail || old.tailAt != tailAt || old.radius != radius;
}
