import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policies_bloc.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_editor.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/environment-policies/side_panel.dart';
import 'package:openapi_dart_common/openapi.dart';

/// Portfolio settings, Environment policies: the portfolio's policies with the environments that have each, and the
/// environments that have none. For portfolio admins and superusers.
class EnvironmentPoliciesRoute extends StatefulWidget {
  const EnvironmentPoliciesRoute({super.key});

  @override
  State<EnvironmentPoliciesRoute> createState() => _EnvironmentPoliciesRouteState();
}

class _EnvironmentPoliciesRouteState extends State<EnvironmentPoliciesRoute> {
  late EnvironmentPoliciesBloc bloc;
  final _panel = GlobalKey();
  GlobalKey<EnvironmentPolicyEditorState> _editor = GlobalKey();

  /// whether the editor is open, and the policy it was opened with, null for a new one
  bool _editing = false;
  EnvironmentPolicy? _policy;
  String? _portfolioId;

  bool _confirming = false;
  String? _replacementId;
  String? _error;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    bloc = BlocProvider.of<EnvironmentPoliciesBloc>(context);
    _portfolioId = bloc.mrClient.currentPid;
    // the bloc isn't made again each time this page is shown, so can be out of date
    bloc.refresh();
    FHAnalytics.sendScreenView('environment-policies');
  }

  void _close() => setState(() {
        _editing = false;
        _policy = null;
        _confirming = false;
        _error = null;
      });

  void _open(EnvironmentPolicy? policy) {
    if (_editing && _policy?.id == policy?.id) return;
    if (_editing && _editor.currentState?.dirty == true) {
      setState(() => _error = AppLocalizations.of(context)!.envPolicyFinishFirst);
    } else {
      setState(() {
        _editor = GlobalKey();
        _editing = true;
        _policy = policy;
        _confirming = false;
        _replacementId = null;
        _error = null;
      });
    }
    showPanel(_panel);
  }

  Future<void> _delete(AppLocalizations l10n) async {
    final policy = _policy!;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await bloc.delete(policy, replacementId: _replacementId);
      bloc.mrClient.addSnackbar(Text(l10n.envPolicyDeleted(policy.name)));
      if (mounted) _close();
    } catch (e, s) {
      if (e is ApiException && (e.code == 409 || e.code == 404 || e.code == 400)) {
        await bloc.refresh();
        if (mounted) {
          final now = bloc.policies?.firstWhereOrNull((p) => p.id == policy.id);
          setState(() {
            // what it is now, so it can be deleted once it has been looked at again
            if (now != null) {
              _policy = now;
              _editor = GlobalKey();
            }
            _confirming = false;
            _replacementId = null;
            _error = l10n.envPolicyDeleteConflict(policy.name);
          });
        }
      } else {
        await bloc.mrClient.dialogError(e, s);
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _assign(EnvironmentWithoutPolicy without, EnvironmentPolicy policy, AppLocalizations l10n) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await bloc.assign(without.environment, policy);
      bloc.mrClient.addSnackbar(Text(l10n.envPolicyAssigned(without.environment.name, policy.name)));
    } catch (e, s) {
      await bloc.mrClient.dialogError(e, s);
      await bloc.refresh();
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);

    return SelectionArea(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          FHHeader(title: l10n.environmentPolicies),
          const FHPageDivider(),
          Padding(
            padding: const EdgeInsets.all(FHSpace.medium),
            child: Wrap(
              crossAxisAlignment: WrapCrossAlignment.center,
              alignment: WrapAlignment.spaceBetween,
              spacing: FHSpace.large,
              runSpacing: FHSpace.medium,
              children: [
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 620.0),
                  child: Text(l10n.envPoliciesInfo,
                      style: theme.textTheme.bodyMedium?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
                ),
                SelectionContainer.disabled(
                  child: FHTestId(
                    'environment-policy-create',
                    child: FilledButton.icon(
                      onPressed: () {
                        if (bloc.policies != null) _open(null);
                      },
                      icon: const Icon(Icons.add),
                      label: Text(l10n.envPolicyNew),
                    ),
                  ),
                ),
              ],
            ),
          ),
          Flexible(
            fit: FlexFit.loose,
            child: StreamBuilder<List<EnvironmentPolicy>?>(
              stream: bloc.policiesStream,
              builder: (context, snapshot) {
                if (snapshot.hasError) {
                  return PoliciesFailed(onRetry: () => bloc.refresh());
                }
                if (!snapshot.hasData) {
                  return const Center(child: CircularProgressIndicator());
                }
                // another portfolio's policy isn't edited in this one
                if (_portfolioId != bloc.mrClient.currentPid) {
                  _portfolioId = bloc.mrClient.currentPid;
                  _editing = false;
                  _policy = null;
                  _error = null;
                }

                final policies = snapshot.data!;
                return SingleChildScrollView(
                  padding: const EdgeInsets.all(FHSpace.medium),
                  child: ListAndPanel(
                    list: _cards(policies, l10n),
                    panel: _editing ? _editorPanel(policies, l10n) : null,
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }

  Widget _cards(List<EnvironmentPolicy> policies, AppLocalizations l10n) => LayoutBuilder(
        builder: (context, constraints) {
          const gap = FHSpace.medium;
          final columns = constraints.maxWidth >= FHWindow.expanded ? 2 : 1;
          final width = (constraints.maxWidth - gap * (columns - 1)) / columns;
          return Wrap(
            spacing: gap,
            runSpacing: gap,
            children: [
              for (final policy in policies) SizedBox(width: width, child: _card(policy, l10n)),
              SizedBox(width: width, child: _withoutPolicy(policies, l10n)),
            ],
          );
        },
      );

  static const _applicationWidth = 130.0;

  /// Says that the names under it are applications, and beside each its environments.
  Widget _headings(String environments, AppLocalizations l10n) {
    final theme = Theme.of(context);
    final style = theme.textTheme.labelMedium?.copyWith(color: theme.colorScheme.onSurfaceVariant);
    return Container(
      padding: const EdgeInsets.only(bottom: 4.0),
      decoration: BoxDecoration(border: Border(bottom: BorderSide(color: theme.colorScheme.outlineVariant))),
      child: Row(
        spacing: 10.0,
        children: [
          SizedBox(width: _applicationWidth, child: Text(l10n.envPolicyApplication, style: style)),
          Expanded(child: Text(environments, style: style)),
        ],
      ),
    );
  }

  Widget _card(EnvironmentPolicy policy, AppLocalizations l10n) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final colours = policyColoursOf(context, policy)!;
    final applications = groupBy(policy.environments ?? <EnvironmentPolicyUse>[], (use) => use.applicationId).values;
    final open = _editing && _policy?.id == policy.id;

    return Card(
      margin: EdgeInsets.zero,
      clipBehavior: Clip.antiAlias,
      shape: RoundedRectangleBorder(
        side: BorderSide(color: open ? scheme.primary : scheme.outlineVariant, width: open ? 2.0 : 1.0),
        borderRadius: FHRadius.medium,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Container(
            color: colours.container,
            padding: const EdgeInsets.fromLTRB(18.0, 6.0, 8.0, 6.0),
            child: Row(
              children: [
                Container(
                    width: 14.0,
                    height: 14.0,
                    decoration: BoxDecoration(color: colours.strong, shape: BoxShape.circle)),
                const SizedBox(width: 10.0),
                Expanded(
                  child: Wrap(
                    spacing: 10.0,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [
                      Text(policy.name, style: theme.textTheme.titleMedium?.copyWith(color: colours.onContainer)),
                      if (policy.originalProduction)
                        Text(l10n.envPolicyOriginal,
                            style: theme.textTheme.bodySmall?.copyWith(color: colours.onContainer)),
                    ],
                  ),
                ),
                SelectionContainer.disabled(
                  child: FHTestId(
                    'environment-policy-edit-${policy.name}',
                    child: TextButton(
                      style: TextButton.styleFrom(foregroundColor: colours.onContainer),
                      onPressed: () => _open(policy),
                      child: Text(l10n.edit, semanticsLabel: l10n.envPolicyEditNamed(policy.name)),
                    ),
                  ),
                ),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(18.0, 14.0, 18.0, 16.0),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: 6.0,
              children: [
                PolicyFacts(policy),
                const SizedBox(height: 4.0),
                if (applications.isNotEmpty) _headings(l10n.environments, l10n),
                for (final uses in applications)
                  Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    spacing: 10.0,
                    children: [
                      SizedBox(
                        width: _applicationWidth,
                        child: Text(uses.first.applicationName),
                      ),
                      Expanded(
                        child: Text(uses.map((use) => use.name).join(', '),
                            style: const TextStyle(fontWeight: FontWeight.w500)),
                      ),
                    ],
                  ),
                if (applications.isEmpty)
                  Text(l10n.envPolicyUnused, style: TextStyle(color: scheme.onSurfaceVariant)),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _withoutPolicy(List<EnvironmentPolicy> policies, AppLocalizations l10n) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    return Container(
      padding: const EdgeInsets.all(18.0),
      decoration: BoxDecoration(border: Border.all(color: scheme.outline), borderRadius: FHRadius.medium),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 12.0,
        children: [
          Text(l10n.envPolicyNoneDefault, style: theme.textTheme.titleMedium),
          const PolicyFacts(null),
          if (bloc.withoutPolicy.isNotEmpty) _headings(l10n.environmentLabel, l10n),
          for (final without in bloc.withoutPolicy)
            _withoutPolicyRow(without, policies, l10n),
        ],
      ),
    );
  }

  Widget _withoutPolicyRow(EnvironmentWithoutPolicy without, List<EnvironmentPolicy> policies, AppLocalizations l10n) {
    final names = [
      SizedBox(width: _applicationWidth, child: Text(without.applicationName)),
      Expanded(
        child: Text(without.environment.name, style: const TextStyle(fontWeight: FontWeight.w500)),
      ),
    ];
    final picker = SelectionContainer.disabled(
      child: FHTestId(
        'environment-policy-assign-${without.applicationName}-${without.environment.name}',
        child: FHDropdownButton<EnvironmentPolicy>(
          hint: Text(l10n.envPolicyChoose),
          items: [
            for (final policy in policies) DropdownMenuItem(value: policy, child: PolicyChip.of(context, policy)),
          ],
          onChanged: _busy ? null : (policy) => _assign(without, policy!, l10n),
        ),
      ),
    );
    return LayoutBuilder(
      key: ValueKey(without.environment.id),
      // beside the names where they keep room to be read, else under them
      builder: (context, constraints) => constraints.maxWidth >= 400.0
          ? Row(spacing: 10.0, children: [...names, picker])
          : Column(
              crossAxisAlignment: CrossAxisAlignment.end,
              spacing: FHSpace.small,
              children: [
                Row(crossAxisAlignment: CrossAxisAlignment.start, spacing: 10.0, children: names),
                picker,
              ],
            ),
    );
  }

  Widget _editorPanel(List<EnvironmentPolicy> policies, AppLocalizations l10n) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final policy = _policy;
    final uses = policy?.environments?.length ?? 0;
    return SidePanel(
      key: _panel,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: FHSpace.medium,
        children: [
          EnvironmentPolicyEditor(
            key: _editor,
            bloc: bloc,
            policy: policy,
            saveLabel: policy == null ? l10n.envPolicyCreate : l10n.envPolicySave,
            cancelLabel: l10n.cancel,
            onSaved: (_) => _close(),
            onCancel: _close,
          ),
          if (_error != null) PolicyError(_error!),
          if (policy != null && !policy.originalProduction && !_confirming) ...[
            const Divider(height: 1.0),
            Align(
              alignment: Alignment.centerLeft,
              child: SelectionContainer.disabled(
                child: FHTestId(
                  'environment-policy-delete',
                  child: TextButton(
                    style: TextButton.styleFrom(foregroundColor: scheme.error),
                    onPressed: () => setState(() {
                      _confirming = true;
                      _error = null;
                    }),
                    child: Text(l10n.envPolicyDelete),
                  ),
                ),
              ),
            ),
          ],
          if (policy != null && _confirming)
            DeleteConfirmation(
              title: l10n.envPolicyDeleteTitle(policy.name),
              strong: true,
              deleteLabel: l10n.envPolicyDelete,
              onDelete: _busy ? null : () => _delete(l10n),
              onKeep: () => setState(() => _confirming = false),
              child: uses == 0
                  ? null
                  : Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      spacing: 6.0,
                      children: [
                        Text(l10n.envPolicyDeleteMove(uses)),
                        SelectionContainer.disabled(
                          child: FHTestId(
                            'environment-policy-replacement',
                            child: Material(
                              color: scheme.surfaceContainerLow,
                              borderRadius: FHRadius.extraSmall,
                              child: FHDropdownButton<String?>(
                                isExpanded: true,
                                value: _replacementId,
                                items: [
                                  DropdownMenuItem(value: null, child: PolicyChip.of(context, null)),
                                  for (final other in policies)
                                    if (other.id != policy.id)
                                      DropdownMenuItem(value: other.id, child: PolicyChip.of(context, other)),
                                ],
                                onChanged: (id) => setState(() => _replacementId = id),
                              ),
                            ),
                          ),
                        ),
                      ],
                    ),
            ),
        ],
      ),
    );
  }
}
