import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policies_bloc.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_editor.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/environment-policies/side_panel.dart';
import 'package:openapi_dart_common/openapi.dart';

/// [environments] in the order they are promoted in, first to last.
List<Environment> inPromotionOrder(List<Environment> environments) {
  final after = groupBy(environments, (Environment e) => e.priorEnvironmentId);
  final ids = environments.map((e) => e.id).toSet();
  final ordered = <Environment>[];
  final seen = <String>{};
  void add(Environment env) {
    if (!seen.add(env.id)) return;
    ordered.add(env);
    (after[env.id] ?? []).forEach(add);
  }

  environments.where((e) => !ids.contains(e.priorEnvironmentId)).forEach(add);
  // any left follow each other round in a circle: they are still shown
  environments.forEach(add);
  return ordered;
}

/// The application's environments in promotion order, with a panel beside them that creates, changes and deletes one,
/// and the policy it has.
class EnvListWidget extends StatefulWidget {
  const EnvListWidget({super.key});

  @override
  State<EnvListWidget> createState() => _EnvListState();
}

class _EnvListState extends State<EnvListWidget> {
  late final ManageAppBloc bloc;

  /// only for those who can change environments: nobody else may read which environments have each policy
  EnvironmentPoliciesBloc? _policies;
  bool _admin = false;

  final _panel = GlobalKey();
  GlobalKey<EnvironmentPolicyEditorState> _policyEditor = GlobalKey();
  final _name = TextEditingController();

  /// the environment in the panel as it was last read, null when it is a new one
  Environment? _env;
  bool _open = false;

  /// the policy chosen in the panel, null for none
  String? _policyId;

  /// whether the policy editor is open in the panel, and the policy it has, null for a new one
  bool _editingPolicy = false;
  EnvironmentPolicy? _policy;

  bool _confirming = false;
  bool _busy = false;
  String? _error;
  String? _applicationId;

  @override
  void initState() {
    super.initState();
    bloc = BlocProvider.of<ManageAppBloc>(context);
    _admin = bloc.mrClient.isPortfolioOrSuperAdmin(bloc.portfolio?.id);
    if (_admin) _policies = EnvironmentPoliciesBloc(bloc.mrClient);
    _applicationId = bloc.applicationId;
    bloc.newEnvironmentWanted.addListener(_newWanted);
    WidgetsBinding.instance.addPostFrameCallback((_) => _newWanted());
  }

  @override
  void dispose() {
    bloc.newEnvironmentWanted.removeListener(_newWanted);
    _policies?.dispose();
    _name.dispose();
    super.dispose();
  }

  void _newWanted() {
    if (!mounted || !_admin || !bloc.newEnvironmentWanted.value) return;
    bloc.newEnvironmentWanted.value = false;
    _go(null);
  }

  bool get _dirty =>
      _open &&
      ((_editingPolicy && _policyEditor.currentState?.dirty == true) ||
          _name.text != (_env?.name ?? '') ||
          _policyId != _env?.policy?.id);

  void _reset() {
    _open = false;
    _env = null;
    _policyId = null;
    _name.clear();
    _editingPolicy = false;
    _policy = null;
    _confirming = false;
    _error = null;
  }

  /// Opens [env], or a new environment when it is null, unless what is open has changes that would be lost.
  void _go(Environment? env) {
    final l10n = AppLocalizations.of(context)!;
    if (!_open || _env?.id != env?.id) {
      setState(() {
        if (_dirty) {
          _error = _editingPolicy
              ? l10n.envPolicyFinishFirst
              : _name.text.trim().isEmpty
                  ? l10n.envSaveFirstUnnamed
                  : l10n.envSaveFirst(_name.text.trim());
          return;
        }
        _reset();
        _open = true;
        _env = env;
        _name.text = env?.name ?? '';
        _policyId = env?.policy?.id;
      });
    }
    showPanel(_panel);
  }

  /// The environment in the panel has been read again, as [now]: what hasn't been changed in the panel shows as it is now,
  /// so saving never puts back what someone else has changed.
  void _readAgain(Environment now) {
    final was = _env!;
    _env = now;
    if (_name.text == was.name) _name.text = now.name;
    if (_policyId == was.policy?.id) _policyId = now.policy?.id;
  }

  /// The policy as it was last read, which can be newer than the one the environment was read with.
  EnvironmentPolicy? _policyOf(Environment env) =>
      _policies?.policies?.firstWhereOrNull((p) => p.id == env.policy?.id) ?? env.policy;

  Future<void> _move(List<Environment> environments, int from, int to, AppLocalizations l10n) async {
    if (from == to || to < 0 || to >= environments.length || _busy) return;
    final ordered = List.of(environments);
    ordered.insert(to, ordered.removeAt(from));
    setState(() {
      _busy = true;
      for (final (i, env) in ordered.indexed) {
        env.priorEnvironmentId = i == 0 ? null : ordered[i - 1].id;
      }
    });
    final saved = await bloc.updateEnvs(bloc.applicationId!, ordered);
    if (mounted) setState(() => _busy = false);
    if (saved) bloc.mrClient.addSnackbar(Text(l10n.envOrderUpdated));
  }

  Future<void> _save(List<Environment> environments, AppLocalizations l10n) async {
    if (_busy) return;
    final name = _name.text.trim();
    final env = environments.firstWhereOrNull((e) => e.id == _env?.id);
    String? error;
    if (name.length < 2) {
      error = name.isEmpty ? l10n.envNameRequired : l10n.envNameTooShort;
    } else if (environments.any((e) => e.id != env?.id && e.name.toLowerCase() == name.toLowerCase())) {
      error = l10n.envAlreadyExists(name);
    }
    setState(() {
      _error = error;
      _busy = error == null;
    });
    if (error != null) return;

    try {
      if (env == null) {
        await bloc.createEnv(name, _policyId);
        bloc.mrClient.addSnackbar(Text(l10n.envCreated(name)));
      } else {
        await bloc.updateEnv(env,
            name: name == env.name ? null : name,
            changePolicy: _policyId != env.policy?.id,
            policyId: _policyId);
        bloc.mrClient.addSnackbar(Text(l10n.envUpdated(name)));
      }
      // how many environments each policy has
      await _policies?.refresh();
      if (mounted) setState(_reset);
    } catch (e, s) {
      final chosen = _policies?.policies?.firstWhereOrNull((p) => p.id == _policyId);
      if (e is ApiException && e.code == 409 && env == null) {
        if (mounted) setState(() => _error = l10n.envAlreadyExists(name));
      } else if (e is ApiException && (e.code == 409 || e.code == 422)) {
        // the name is taken, or the environment has changed since it was read: either way the next try needs them as
        // they are now
        await bloc.refreshEnvironments();
        if (mounted) {
          setState(() => _error = e.code == 409 ? l10n.envAlreadyExists(name) : l10n.envChangedElsewhere(env!.name));
        }
      } else if (e is ApiException &&
          (e.code == 400 || e.code == 404) &&
          chosen != null &&
          await _policies!.refresh() &&
          !_policies!.policies!.any((p) => p.id == chosen.id)) {
        if (mounted) {
          setState(() {
            _policyId = null;
            _error = l10n.envPolicyRemovedMeanwhile(chosen.name);
          });
        }
      } else {
        await bloc.mrClient.dialogError(e, s);
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _delete(Environment env, AppLocalizations l10n) async {
    setState(() => _busy = true);
    try {
      if (await bloc.deleteEnv(env.id)) {
        bloc.mrClient.addSnackbar(Text(l10n.envDeleted(env.name)));
        await _policies?.refresh();
        if (mounted) setState(_reset);
      } else {
        bloc.mrClient.customError(messageTitle: l10n.envDeleteError(env.name));
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return SelectionArea(
      child: StreamBuilder<List<Environment>>(
        stream: bloc.environmentsStream,
        builder: (context, snapshot) {
          if (!snapshot.hasData) return const SizedBox.shrink();
          final environments = inPromotionOrder(snapshot.data!);
          // another application was picked, or someone else deleted the one that was open
          if (_applicationId != bloc.applicationId ||
              (_env != null && !_busy && !environments.any((e) => e.id == _env!.id))) {
            _applicationId = bloc.applicationId;
            _reset();
          }
          final read = _env == null ? null : environments.firstWhereOrNull((e) => e.id == _env!.id);
          if (read != null && !identical(read, _env)) _readAgain(read);
          if (!_admin) return _list(environments, l10n);

          return StreamBuilder<List<EnvironmentPolicy>?>(
            stream: _policies!.policiesStream,
            builder: (context, policies) => ListAndPanel(
              list: _list(environments, l10n),
              panel: SidePanel(key: _panel, child: _panelContents(environments, policies, l10n)),
            ),
          );
        },
      ),
    );
  }

  Widget _list(List<Environment> environments, AppLocalizations l10n) {
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 12.0,
      children: [
        SelectionContainer.disabled(
          child: Row(
            spacing: FHSpace.small,
            children: [
              if (_admin)
                FHTestId(
                  'environment-create',
                  child: FilledButton.icon(
                      icon: const Icon(Icons.add), label: Text(l10n.envNew), onPressed: () => _go(null)),
                ),
              // the link can't shrink, so a phone, where it doesn't fit, goes without it
              if (MediaQuery.sizeOf(context).width >= FHWindow.medium)
                Flexible(
                  child: FHExternalLinkWidget(
                    tooltipMessage: l10n.viewDocumentation,
                    link: "https://docs.featurehub.io/featurehub/latest/environments.html",
                    icon: const Icon(Icons.arrow_outward_outlined),
                    label: l10n.environmentsDocumentation,
                  ),
                ),
            ],
          ),
        ),
        Text(_admin ? l10n.envOrderHelp : l10n.envOrderHelpReadOnly,
            style: theme.textTheme.bodyMedium?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
        if (environments.isEmpty) Text(l10n.envNone),
        ReorderableListView.builder(
          shrinkWrap: true,
          physics: const NeverScrollableScrollPhysics(),
          buildDefaultDragHandles: false,
          itemCount: environments.length,
          onReorderItem: (from, to) => _move(environments, from, to, l10n),
          itemBuilder: (context, i) => Padding(
            key: ValueKey(environments[i].id),
            padding: const EdgeInsets.only(bottom: 10.0),
            child: _row(environments, i, l10n),
          ),
        ),
      ],
    );
  }

  Widget _row(List<Environment> environments, int i, AppLocalizations l10n) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final env = environments[i];
    final policy = _policyOf(env);
    final colours = policyColoursOf(context, policy);
    final selected = _open && _env?.id == env.id;

    final contents = Row(
      spacing: 14.0,
      children: [
        Container(
          width: 36.0,
          height: 36.0,
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: colours?.container,
            border: Border.all(color: colours?.strong ?? scheme.outline, width: 2.0),
            borderRadius: FHRadius.small,
          ),
          child: Text('${i + 1}',
              style: theme.textTheme.titleSmall?.copyWith(color: colours?.onContainer ?? scheme.onSurfaceVariant)),
        ),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            spacing: 6.0,
            children: [
              Wrap(
                spacing: 10.0,
                runSpacing: 6.0,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [Text(env.name, style: theme.textTheme.titleMedium), PolicyChip.of(context, policy)],
              ),
              PolicyFacts(policy),
            ],
          ),
        ),
      ],
    );

    return Card(
      margin: EdgeInsets.zero,
      clipBehavior: Clip.antiAlias,
      shape: RoundedRectangleBorder(
        side: BorderSide(color: selected ? scheme.primary : scheme.outlineVariant, width: selected ? 2.0 : 1.0),
        borderRadius: FHRadius.medium,
      ),
      child: !_admin
          ? Padding(padding: const EdgeInsets.all(14.0), child: contents)
          : Row(
              children: [
                ReorderableDragStartListener(
                  index: i,
                  child: MouseRegion(
                    cursor: SystemMouseCursors.grab,
                    child: Padding(
                      padding: const EdgeInsets.fromLTRB(8.0, 20.0, 4.0, 20.0),
                      child: Icon(Icons.drag_indicator, size: 20.0, color: scheme.onSurfaceVariant),
                    ),
                  ),
                ),
                Expanded(
                  child: FHTestId(
                    'environment-open-${env.name}',
                    child: Semantics(
                      button: true,
                      selected: selected,
                      child: InkWell(
                        onTap: () => _go(env),
                        child: Padding(
                            padding: const EdgeInsets.symmetric(horizontal: 8.0, vertical: 14.0), child: contents),
                      ),
                    ),
                  ),
                ),
                IconButton(
                  tooltip: l10n.envMoveUp(env.name),
                  icon: const Icon(Icons.keyboard_arrow_up),
                  onPressed: i == 0 || _busy ? null : () => _move(environments, i, i - 1, l10n),
                ),
                IconButton(
                  tooltip: l10n.envMoveDown(env.name),
                  icon: const Icon(Icons.keyboard_arrow_down),
                  onPressed:
                      i == environments.length - 1 || _busy ? null : () => _move(environments, i, i + 1, l10n),
                ),
              ],
            ),
    );
  }

  Widget _panelContents(
      List<Environment> environments, AsyncSnapshot<List<EnvironmentPolicy>?> policies, AppLocalizations l10n) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;

    if (!_open) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 6.0,
        children: [
          Text(l10n.envPanelIdleTitle, style: theme.textTheme.titleMedium),
          Text(l10n.envPanelIdle,
              style: theme.textTheme.bodyMedium?.copyWith(color: scheme.onSurfaceVariant)),
        ],
      );
    }

    final env = _env;
    final strong = env != null && _policyOf(env)?.deleteWarning == true;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 18.0,
      children: [
        Text(env?.name ?? l10n.envNew, style: theme.textTheme.titleLarge),
        FHTestId(
          'environment-name',
          child: TextField(
            key: ValueKey(env?.id),
            controller: _name,
            autofocus: true,
            decoration: InputDecoration(labelText: l10n.environmentName, hintText: l10n.envNameHint),
            onChanged: (_) => setState(() => _error = null),
            onSubmitted: (_) {
              if (!_editingPolicy && _dirty) _save(environments, l10n);
            },
          ),
        ),
        if (policies.hasError)
          PoliciesFailed(onRetry: () => _policies!.refresh())
        else if (!policies.hasData)
          const LinearProgressIndicator()
        else if (_editingPolicy)
          _editPolicy(l10n)
        else
          _pickPolicy(policies.data!, l10n),
        if (_error != null) PolicyError(_error!),
        if (env != null && _confirming)
          DeleteConfirmation(
            title: l10n.envDeleteTitle(env.name),
            strong: strong,
            deleteLabel: l10n.envDeleteButton,
            onDelete: _busy ? null : () => _delete(env, l10n),
            onKeep: () => setState(() => _confirming = false),
            child: Text(strong ? l10n.envDeleteStrong : l10n.envDeleteOrdinary),
          ),
        if (!_editingPolicy) ...[
          const Divider(height: 1.0),
          SelectionContainer.disabled(
            child: Row(
              children: [
                Expanded(
                  child: Wrap(
                    spacing: FHSpace.small,
                    runSpacing: FHSpace.small,
                    children: [
                      FHTestId(
                        'environment-save',
                        child: FilledButton(
                          onPressed: _busy || !_dirty || !policies.hasData ? null : () => _save(environments, l10n),
                          child: Text(env == null ? l10n.envCreateButton : l10n.envSaveButton),
                        ),
                      ),
                      TextButton(onPressed: _busy ? null : () => setState(_reset), child: Text(l10n.cancel)),
                    ],
                  ),
                ),
                if (env != null)
                  FHTestId(
                    'environment-delete',
                    child: TextButton(
                      style: TextButton.styleFrom(foregroundColor: scheme.error),
                      onPressed: _busy
                          ? null
                          : () => setState(() {
                                _confirming = true;
                                _error = null;
                              }),
                      child: Text(l10n.delete),
                    ),
                  ),
              ],
            ),
          ),
        ],
      ],
    );
  }

  Widget _editPolicy(AppLocalizations l10n) => Container(
        padding: const EdgeInsets.all(FHSpace.medium),
        decoration: BoxDecoration(
            border: Border.all(color: Theme.of(context).colorScheme.outline), borderRadius: FHRadius.medium),
        child: EnvironmentPolicyEditor(
          key: _policyEditor,
          bloc: _policies!,
          policy: _policy,
          saveLabel: _policy == null ? l10n.envPolicyCreateAndUse : l10n.envPolicySave,
          cancelLabel: l10n.envPolicyBack,
          onCancel: () => setState(() {
            _editingPolicy = false;
            _error = null;
          }),
          onSaved: _policySaved,
        ),
      );

  Future<void> _policySaved(EnvironmentPolicy saved) async {
    final changed = _policy != null;
    setState(() {
      if (!changed) _policyId = saved.id;
      _editingPolicy = false;
      _error = null;
      _busy = changed;
    });
    if (!changed) return;
    // changing whether a policy is a production one changes the environments that have it, and so their versions
    try {
      await bloc.refreshEnvironments();
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _openPolicy(EnvironmentPolicy? policy) => setState(() {
        _policyEditor = GlobalKey();
        _editingPolicy = true;
        _policy = policy;
        _confirming = false;
        _error = null;
      });

  Widget _pickPolicy(List<EnvironmentPolicy> policies, AppLocalizations l10n) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    return RadioGroup<String?>(
      groupValue: _policyId,
      onChanged: (id) => setState(() {
        _policyId = id;
        _error = null;
      }),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: FHSpace.small,
        children: [
          Text(l10n.envPolicyPicker, style: theme.textTheme.titleSmall),
          for (final policy in [...policies, null])
            Material(
              color: _policyId == policy?.id ? scheme.surfaceContainerHighest : Colors.transparent,
              shape: RoundedRectangleBorder(
                side: BorderSide(color: _policyId == policy?.id ? scheme.primary : scheme.outlineVariant),
                borderRadius: FHRadius.small,
              ),
              clipBehavior: Clip.antiAlias,
              child: Row(
                children: [
                  Expanded(
                    child: FHTestId(
                      'environment-policy-choice-${policy?.name ?? ''}',
                      child: RadioListTile<String?>(
                        value: policy?.id,
                        contentPadding: const EdgeInsets.symmetric(horizontal: 8.0),
                        title: Align(alignment: Alignment.centerLeft, child: PolicyChip.of(context, policy)),
                        subtitle: Padding(padding: const EdgeInsets.only(top: 6.0), child: PolicyFacts(policy)),
                      ),
                    ),
                  ),
                  if (policy != null)
                    SelectionContainer.disabled(
                      child: FHTestId(
                        'environment-policy-edit-${policy.name}',
                        child: TextButton(
                          onPressed: () => _openPolicy(policy),
                          child: Text(l10n.edit, semanticsLabel: l10n.envPolicyEditNamed(policy.name)),
                        ),
                      ),
                    ),
                ],
              ),
            ),
          Align(
            alignment: Alignment.centerLeft,
            child: SelectionContainer.disabled(
              child: FHTestId(
                'environment-policy-create',
                child: TextButton.icon(
                    icon: const Icon(Icons.add), label: Text(l10n.envPolicyNew), onPressed: () => _openPolicy(null)),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
