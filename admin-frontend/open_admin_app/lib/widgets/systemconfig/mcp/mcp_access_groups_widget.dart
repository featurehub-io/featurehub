import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_access_groups_controller.dart';
import 'package:open_admin_app/widgets/systemconfig/systemconfig_bloc.dart';

/// Chooses the groups whose members may connect AI assistants, and the most each group's members may do.
class McpAccessGroupsWidget extends StatefulWidget {
  /// for tests: otherwise made from the system config bloc's client
  final McpAccessGroupsController? controller;

  /// for tests: makes the controller this widget owns (and disposes), in place of one from the system config bloc
  final McpAccessGroupsController Function()? create;

  const McpAccessGroupsWidget({super.key, this.controller, this.create});

  @override
  State<McpAccessGroupsWidget> createState() => _McpAccessGroupsState();
}

class _McpAccessGroupsState extends State<McpAccessGroupsWidget> {
  McpAccessGroupsController? _controller;
  McpGroupChoice? _adding;
  McpScope _addingScope = McpScope.read;

  /// while the groups are being saved: Save can't be pressed again
  bool _saving = false;

  /// whether the last save failed
  bool _saveFailed = false;

  McpAccessGroupsController get controller => _controller!;

  /// whether this state made the controller, so it is this state's to dispose
  bool _ownsController = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_controller == null) {
      _ownsController = widget.controller == null;
      final made = widget.controller ?? widget.create?.call() ?? _fromBloc();
      _controller = made..addListener(_update);
      made.load();
    }
  }

  McpAccessGroupsController _fromBloc() {
    final client = BlocProvider.of<SystemConfigBloc>(context).mrClient;
    return McpAccessGroupsController(McpSessionServiceApi(client.apiClient),
        PortfolioServiceApi(client.apiClient),
        superusers: client.personState.personInSuperuserGroup());
  }

  void _update() => setState(() {});

  @override
  void dispose() {
    _controller?.removeListener(_update);
    if (_ownsController) _controller?.dispose();
    super.dispose();
  }

  Widget _scope(String testId, McpScope value, ValueChanged<McpScope> changed,
          AppLocalizations l10n) =>
      FHTestId(testId,
          child: DropdownButton<McpScope>(
            value: value,
            items: [
              DropdownMenuItem(value: McpScope.read, child: Text(l10n.mcpReadOnly)),
              DropdownMenuItem(
                  value: McpScope.full, child: Text(l10n.mcpReadAndChange)),
            ],
            onChanged: (v) => v == null ? null : changed(v),
          ));

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    if (controller.error != null && !controller.loaded) {
      return FHLoadingError(error: controller.error, onRetry: controller.load);
    }
    if (!controller.loaded) return const FHLoadingIndicator();

    final unchosen = controller.unchosen;
    if (_adding != null && !unchosen.any((g) => g.groupId == _adding!.groupId)) {
      _adding = null;
    }

    return Padding(
      padding: const EdgeInsets.all(8.0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(l10n.mcpAccessGroupsTitle,
              style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 4.0),
          Text(l10n.mcpAccessGroupsDescription),
          const SizedBox(height: 8.0),
          if (controller.chosen.isEmpty)
            Text(l10n.mcpNoAccessGroups)
          else
            for (final group in controller.chosen.values)
              Row(key: ValueKey(group.groupId), children: [
                Expanded(
                    child: Text(controller.choice(group.groupId)?.label ??
                        group.groupName)),
                // by id: two portfolios can have groups of the same name
                _scope('mcp-group-scope-${group.groupId}', group.maxScope,
                    (s) => controller.setScope(group.groupId, s), l10n),
                FHTestId('mcp-group-remove-${group.groupId}',
                    child: FHIconButton(
                        icon: const Icon(Icons.delete_outline),
                        tooltip: l10n.mcpRemoveGroup,
                        onPressed: () => controller.remove(group.groupId))),
              ]),
          if (unchosen.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(top: 8.0),
              child: Row(children: [
                Expanded(
                    child: FHTestId('mcp-group-add-choice',
                        child: DropdownButton<McpGroupChoice>(
                          isExpanded: true,
                          hint: Text(l10n.mcpChooseGroup),
                          value: _adding,
                          items: [
                            for (final g in unchosen)
                              DropdownMenuItem(value: g, child: Text(g.label))
                          ],
                          onChanged: (g) => setState(() => _adding = g),
                        ))),
                const SizedBox(width: 8.0),
                _scope('mcp-group-add-scope', _addingScope,
                    (s) => setState(() => _addingScope = s), l10n),
                const SizedBox(width: 8.0),
                FHTestId('mcp-group-add',
                    child: OutlinedButton(
                        onPressed: _adding == null
                            ? null
                            : () {
                                controller.add(_adding!, _addingScope);
                                setState(() => _adding = null);
                              },
                        child: Text(l10n.mcpAddGroup))),
              ]),
            ),
          const SizedBox(height: 8.0),
          FHTestId('mcp-groups-save',
              child: FilledButton(
                  onPressed: controller.changed && !_saving
                      ? () async {
                          final client = widget.controller == null
                              ? BlocProvider.of<SystemConfigBloc>(context).mrClient
                              : null;
                          setState(() {
                            _saving = true;
                            _saveFailed = false;
                          });
                          try {
                            await controller.save();
                            client?.addSnackbar(Text(l10n.mcpAccessGroupsSaved));
                          } catch (e, s) {
                            if (mounted) setState(() => _saveFailed = true);
                            client?.dialogError(e, s);
                          } finally {
                            if (mounted) setState(() => _saving = false);
                          }
                        }
                      : null,
                  child: Text(l10n.mcpSaveGroups))),
          if (_saveFailed)
            FHTestId('mcp-groups-save-failed',
                child: Padding(
                  padding: const EdgeInsets.only(top: 8.0),
                  child: Text(l10n.mcpAccessGroupsSaveFailed,
                      style: TextStyle(color: Theme.of(context).colorScheme.error)),
                )),
        ],
      ),
    );
  }
}
