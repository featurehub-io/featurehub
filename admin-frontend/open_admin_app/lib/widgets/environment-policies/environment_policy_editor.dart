import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policies_bloc.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/environment-policies/side_panel.dart';
import 'package:openapi_dart_common/openapi.dart';

/// Creates a policy, or edits [policy], within a page. The portfolio's policies must have been read.
class EnvironmentPolicyEditor extends StatefulWidget {
  final EnvironmentPoliciesBloc bloc;
  final EnvironmentPolicy? policy;
  final String saveLabel;
  final String cancelLabel;
  final ValueChanged<EnvironmentPolicy> onSaved;
  final VoidCallback onCancel;

  const EnvironmentPolicyEditor({
    super.key,
    required this.bloc,
    this.policy,
    required this.saveLabel,
    required this.cancelLabel,
    required this.onSaved,
    required this.onCancel,
  });

  @override
  State<EnvironmentPolicyEditor> createState() => EnvironmentPolicyEditorState();
}

class EnvironmentPolicyEditorState extends State<EnvironmentPolicyEditor> {
  late final TextEditingController _name;
  late EnvironmentPolicyColour _colour;
  late bool _locked;
  late bool _retired;
  late bool _ai;
  late bool _deleteWarning;
  late bool _legacyProduction;
  late final CreateEnvironmentPolicy _original;
  String? _error;
  bool _saving = false;

  List<EnvironmentPolicy> get _others =>
      (widget.bloc.policies ?? []).where((p) => p.id != widget.policy?.id).toList();

  /// whether anything here differs from what is saved
  bool get dirty => _draft != _original;

  CreateEnvironmentPolicy get _draft => CreateEnvironmentPolicy(
        name: _name.text.trim(),
        colour: _colour,
        lockDefault: _locked,
        retireDefault: _retired,
        aiChanges: _ai,
        deleteWarning: _deleteWarning,
        legacyProduction: _legacyProduction,
      );

  @override
  void initState() {
    super.initState();
    final p = widget.policy;
    _name = TextEditingController(text: p?.name ?? '');
    // a new one gets the first colour no other policy has, as the server would give it, with slate last
    final used = _others.map((o) => o.colour).toSet();
    _colour = p?.colour ??
        EnvironmentPolicyColour.values
            .firstWhereOrNull((c) => c != EnvironmentPolicyColour.SLATE && !used.contains(c)) ??
        EnvironmentPolicyColour.SLATE;
    _locked = p?.lockDefault ?? false;
    _retired = p?.retireDefault ?? false;
    _ai = p?.aiChanges ?? true;
    _deleteWarning = p?.deleteWarning ?? true;
    _legacyProduction = p?.legacyProduction ?? false;
    _original = _draft;
  }

  @override
  void dispose() {
    _name.dispose();
    super.dispose();
  }

  void _change(VoidCallback change) => setState(() {
        change();
        _error = null;
      });

  Future<void> _save(AppLocalizations l10n) async {
    if (_saving) return;
    final draft = _draft;
    if (draft.name.isEmpty) {
      setState(() => _error = l10n.envPolicyNameRequired);
      return;
    }
    if (_others.any((p) => p.name.toLowerCase() == draft.name.toLowerCase())) {
      setState(() => _error = l10n.envPolicyNameTaken(draft.name));
      return;
    }

    setState(() {
      _saving = true;
      _error = null;
    });
    final policy = widget.policy;
    try {
      final saved = policy == null ? await widget.bloc.create(draft) : await widget.bloc.update(policy, draft);
      widget.bloc.mrClient.addSnackbar(
          Text(policy == null ? l10n.envPolicyCreated(saved.name) : l10n.envPolicyUpdated(saved.name)));
      if (mounted) widget.onSaved(saved);
    } catch (e, s) {
      if (e is ApiException && (e.code == 409 || e.code == 404)) {
        // the name is taken, or someone else changed or deleted the policy: which it was shows once they are read again
        final reread = await widget.bloc.refresh();
        final now = widget.bloc.policies?.firstWhereOrNull((p) => p.id == policy?.id);
        if (mounted) {
          setState(() => _error = reread && policy != null && now?.version != policy.version
              ? l10n.envPolicyChangedElsewhere(policy.name)
              : l10n.envPolicyConflict(draft.name));
        }
      } else {
        await widget.bloc.mrClient.dialogError(e, s);
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Widget _heading(String text) => Padding(
        padding: const EdgeInsets.only(bottom: 6.0),
        child: Text(text, style: Theme.of(context).textTheme.titleSmall),
      );

  Widget _help(String text) => Padding(
        padding: const EdgeInsets.only(top: 6.0),
        child: Text(text,
            style: Theme.of(context)
                .textTheme
                .bodySmall
                ?.copyWith(color: Theme.of(context).colorScheme.onSurfaceVariant)),
      );

  Widget _rule(
    String testId,
    String? title,
    String? help,
    bool value,
    ValueChanged<bool> onChanged,
    List<(bool, String, IconData)> choices,
  ) =>
      Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (title != null) _heading(title),
          SelectionContainer.disabled(
            child: SegmentedButton<bool>(
              expandedInsets: EdgeInsets.zero,
              showSelectedIcon: false,
              segments: [
                for (final (choice, label, icon) in choices)
                  ButtonSegment(
                      value: choice, icon: Icon(icon, size: 18.0), label: FHTestId('$testId-$choice', child: Text(label))),
              ],
              selected: {value},
              onSelectionChanged: (s) => _change(() => onChanged(s.single)),
            ),
          ),
          if (help != null) _help(help),
        ],
      );

  Widget _swatch(EnvironmentPolicyColour colour, AppLocalizations l10n) {
    final scheme = Theme.of(context).colorScheme;
    final usedBy = _others.firstWhereOrNull((p) => p.colour == colour);
    final name = policyColourName(colour, l10n);
    final label = usedBy == null ? name : l10n.envPolicyColourUsedBy(name, usedBy.name);
    final selected = _colour == colour;
    return FHTestId(
      'environment-policy-colour-${colour.name}',
      child: Semantics(
        label: label,
        inMutuallyExclusiveGroup: true,
        checked: selected,
        child: Tooltip(
          message: label,
          excludeFromSemantics: true,
          child: InkWell(
            customBorder: const CircleBorder(),
            onTap: () => _change(() => _colour = colour),
            // the ring round the chosen one is drawn in the gap, so nothing moves
            child: Container(
              padding: const EdgeInsets.all(3.0),
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                border: Border.all(width: 2.0, color: selected ? scheme.onSurface : Colors.transparent),
              ),
              child: Container(
                width: 28.0,
                height: 28.0,
                decoration: BoxDecoration(shape: BoxShape.circle, color: FHColors.of(context).policy(colour).strong),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _switch(String testId, String title, String help, bool value, ValueChanged<bool> onChanged) => FHTestId(
        testId,
        child: CheckboxListTile(
          contentPadding: EdgeInsets.zero,
          controlAffinity: ListTileControlAffinity.leading,
          title: Text(title, style: Theme.of(context).textTheme.titleSmall),
          subtitle: Text(help),
          value: value,
          onChanged: (v) => _change(() => onChanged(v == true)),
        ),
      );

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final policy = widget.policy;
    final uses = policy?.environments?.length ?? 0;
    final name = _name.text.trim();

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      spacing: 18.0,
      children: [
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          spacing: FHSpace.medium,
          children: [
            Text(policy == null ? l10n.envPolicyNew : l10n.envPolicyEdit, style: theme.textTheme.titleMedium),
            Flexible(
              child: PolicyChip.named(name.isEmpty ? l10n.envPolicyName : name, FHColors.of(context).policy(_colour)),
            ),
          ],
        ),
        if (policy != null)
          Container(
            width: double.infinity,
            padding: const EdgeInsets.symmetric(horizontal: 12.0, vertical: 10.0),
            decoration:
                BoxDecoration(color: theme.colorScheme.surfaceContainerHighest, borderRadius: FHRadius.small),
            child: Text(uses == 0 ? l10n.envPolicyUnused : l10n.envPolicyImpact(uses)),
          ),
        FHTestId(
          'environment-policy-name',
          child: TextField(
            controller: _name,
            autofocus: true,
            maxLength: 60,
            decoration: InputDecoration(labelText: l10n.envPolicyName, hintText: l10n.envPolicyNameHint),
            onChanged: (_) => _change(() {}),
            onSubmitted: (_) => _save(l10n),
          ),
        ),
        Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            _heading(l10n.envPolicyColourHeading(policyColourName(_colour, l10n))),
            Wrap(
              spacing: 4.0,
              runSpacing: 4.0,
              children: [for (final c in EnvironmentPolicyColour.values) _swatch(c, l10n)],
            ),
          ],
        ),
        _rule('environment-policy-locked', l10n.envPolicyDefaultsTitle, l10n.envPolicyLockHelp, _locked,
            (v) => _locked = v, [
          (false, l10n.envPolicyUnlocked, Icons.lock_open_outlined),
          (true, l10n.envPolicyLocked, Icons.lock),
        ]),
        // under the same heading
        _rule('environment-policy-retired', null, l10n.envPolicyRetireHelp, _retired, (v) => _retired = v, [
          (false, l10n.envPolicyAvailable, Icons.check_circle_outline),
          (true, l10n.envPolicyRetired, Icons.block),
        ]),
        _rule('environment-policy-ai', l10n.envPolicyAiTitle, null, _ai, (v) => _ai = v, [
          (true, l10n.envPolicyAiYes, Icons.smart_toy_outlined),
          (false, l10n.envPolicyAiNo, Icons.do_not_disturb_on_outlined),
        ]),
        Column(
          children: [
            const Divider(height: 1.0),
            _switch('environment-policy-delete-warning', l10n.envPolicyDeleteWarning, l10n.envPolicyDeleteWarningHelp,
                _deleteWarning, (v) => _deleteWarning = v),
            const Divider(height: 1.0),
            _switch('environment-policy-legacy-production', l10n.envPolicyLegacyProduction,
                l10n.envPolicyLegacyProductionHelp, _legacyProduction, (v) => _legacyProduction = v),
            const Divider(height: 1.0),
          ],
        ),
        if (_error != null) PolicyError(_error!),
        SelectionContainer.disabled(
          child: Wrap(
            spacing: FHSpace.small,
            runSpacing: FHSpace.small,
            children: [
              FHTestId('environment-policy-save',
                  child: FilledButton(onPressed: _saving ? null : () => _save(l10n), child: Text(widget.saveLabel))),
              TextButton(onPressed: _saving ? null : widget.onCancel, child: Text(widget.cancelLabel)),
            ],
          ),
        ),
      ],
    );
  }
}

/// Why something in a panel wasn't done, read out by a screen reader when it appears.
class PolicyError extends StatelessWidget {
  final String message;

  const PolicyError(this.message, {super.key});

  @override
  Widget build(BuildContext context) => ScrolledTo(
        child: Semantics(
          liveRegion: true,
          child: Text(message,
              style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: Theme.of(context).colorScheme.error)),
        ),
      );
}
