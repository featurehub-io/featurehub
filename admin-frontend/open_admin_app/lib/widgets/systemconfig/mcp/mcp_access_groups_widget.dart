import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_access_groups_controller.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_controls.dart';

/// Chooses the groups whose members may connect AI assistants, and the most each group's members may do. What is
/// chosen is saved by the page it is on, with its other settings.
class McpAccessGroupsWidget extends StatelessWidget {
  final McpAccessGroupsController controller;

  const McpAccessGroupsWidget({super.key, required this.controller});

  Widget _scope(McpAccessGroup group, AppLocalizations l10n) =>
      // by id: two portfolios can have groups of the same name
      FHTestId('mcp-group-scope-${group.groupId}',
          child: McpOutlinedDropdown(
              child: DropdownButton<McpScope>(
            value: group.maxScope,
            items: [
              DropdownMenuItem(value: McpScope.read, child: Text(l10n.mcpReadOnly)),
              DropdownMenuItem(value: McpScope.full, child: Text(l10n.mcpReadAndChange)),
            ],
            onChanged: (v) => v == null ? null : controller.setScope(group.groupId, v),
          )));

  /// a group's name, with its portfolio under it
  Widget _name(BuildContext context, McpAccessGroup group) {
    final choice = controller.choice(group.groupId);
    final portfolio = choice?.portfolioName ?? group.portfolioName;
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Text(choice?.groupName ?? group.groupName),
      if (portfolio != null) Text(portfolio, style: Theme.of(context).textTheme.bodySmall),
    ]);
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(listenable: controller, builder: _build);

  Widget _build(BuildContext context, Widget? _) {
    final l10n = AppLocalizations.of(context)!;
    if (controller.error != null && !controller.loaded) {
      return FHLoadingError(error: controller.error, onRetry: controller.load);
    }
    if (!controller.loaded) return const FHLoadingIndicator();

    final unchosen = controller.unchosen;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(l10n.mcpAccessGroupsDescription, style: Theme.of(context).textTheme.bodySmall),
        const SizedBox(height: 8.0),
        if (controller.chosen.isEmpty)
          Text(l10n.mcpNoAccessGroups)
        else
          for (final group in controller.chosen.values) ...[
            const Divider(height: 17.0),
            Row(key: ValueKey(group.groupId), children: [
              Expanded(child: _name(context, group)),
              const SizedBox(width: 8.0),
              _scope(group, l10n),
              FHTestId('mcp-group-remove-${group.groupId}',
                  child: FHIconButton(
                      icon: const Icon(Icons.delete_outline),
                      tooltip: l10n.mcpRemoveGroup,
                      onPressed: () => controller.remove(group.groupId))),
            ]),
          ],
        if (unchosen.isNotEmpty) ...[
          const Divider(height: 17.0),
          Padding(
            padding: const EdgeInsets.only(top: 8.0),
            child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 400.0),
                child: FHTestId('mcp-group-add',
                    child: McpOutlinedDropdown(
                        child: DropdownButton<McpGroupChoice>(
                      isExpanded: true,
                      hint: Text(l10n.mcpAddAGroup),
                      // a group is added, with the least access, as soon as it is chosen
                      value: null,
                      items: [
                        for (final g in unchosen)
                          DropdownMenuItem(value: g, child: Text(g.label, overflow: TextOverflow.ellipsis))
                      ],
                      onChanged: (g) => g == null ? null : controller.add(g, McpScope.read),
                    )))),
          ),
        ],
      ],
    );
  }
}
