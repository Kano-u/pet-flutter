// 宠物设置 › Agent 控制（MCP）: 允许 Agent 通过内置 MCP server（0.0.0.0:8765）
// 查看桌宠状态、切换动作、让它说话。Server 由原生服务托管（D:\2\pet 引擎），
// 只在桌宠运行时工作；这里只负责开关与状态展示。

import 'dart:async';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../l10n/l10n.dart';
import '../../pets/pet_prefs.dart';
import '../settings/settings_widgets.dart';
import '../theme/app_icons.dart';

/// 手机在局域网中的 IPv4（取第一个非回环地址）；拿不到为 null。
final _lanIpProvider = FutureProvider<String?>((ref) async {
  try {
    final interfaces = await NetworkInterface.list(type: InternetAddressType.IPv4, includeLoopback: false);
    for (final i in interfaces) {
      for (final addr in i.addresses) {
        if (!addr.isLoopback) return addr.address;
      }
    }
  } on Object {
    // 无网络接口（模拟器/桌面）：留空。
  }
  return null;
});

class McpSettingsSection extends ConsumerWidget {
  const McpSettingsSection({super.key});

  static const port = 8765;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = context.l10n;
    final theme = Theme.of(context);
    final prefs = ref.watch(petPrefsProvider);
    if (!prefs.loaded) return const SizedBox.shrink();
    final notifier = ref.read(petPrefsProvider.notifier);
    final mcp = prefs.mcp;
    final ip = ref.watch(_lanIpProvider).value;

    final String status;
    if (!prefs.agentEnabled) {
      status = l10n.mcpOff;
    } else if (!prefs.enabled) {
      status = l10n.mcpNeedsPet;
    } else if (!prefs.canHost) {
      status = l10n.botsPetNeedPermission;
    } else if (mcp.running) {
      status = l10n.mcpRunning('${mcp.port ?? port}');
    } else if (mcp.failed) {
      status = l10n.mcpFailed(mcp.reason ?? '');
    } else {
      status = l10n.mcpOff;
    }

    return SettingsSection(
      title: l10n.mcpSectionTitle,
      footer: Text(l10n.mcpFooter),
      children: [
        SettingsSwitchTile(
          icon: AppIcons.plugin,
          tinted: false,
          title: l10n.mcpAllow,
          subtitle: status,
          value: prefs.agentEnabled,
          onChanged: (v) => unawaited(notifier.setAgentEnabled(v)),
        ),
        if (prefs.agentEnabled && mcp.running) ...[
          InfoRow(label: l10n.mcpAddress, value: 'http://${ip ?? '<手机IP>'}:${mcp.port ?? port}/mcp', mono: true),
          Padding(
            padding: const EdgeInsets.fromLTRB(SettingsMetrics.inset, 6, SettingsMetrics.inset, 12),
            child: Text(
              l10n.mcpAdbHint,
              style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant, height: 1.55),
            ),
          ),
        ],
      ],
    );
  }
}
