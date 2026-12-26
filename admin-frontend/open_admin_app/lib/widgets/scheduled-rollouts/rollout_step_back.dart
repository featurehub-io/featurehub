import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/labelled_checkbox.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

/// a point to go back to, or before the first one, and whether to cancel it once there
typedef _Destination = ({DateTime? toAt, bool cancel});

/// Steps a scheduled rollout back: asks where to, shows what the server says that would change, and asks about
/// everything that needs a decision before doing it.
class RolloutStepBackScreen extends StatefulWidget {
  final ScheduledRolloutsBloc bloc;
  final RolloutStepBack stepBack;

  const RolloutStepBackScreen({
    super.key,
    required this.bloc,
    required this.stepBack,
  });

  @override
  State<RolloutStepBackScreen> createState() => _RolloutStepBackScreenState();
}

class _RolloutStepBackScreenState extends State<RolloutStepBackScreen> {
  late RolloutStepBack _latest = widget.stepBack;

  /// Nothing is chosen to start with: one that was left incomplete may have been on its way anywhere.
  _Destination? _to;
  ScheduledRolloutStepBackPreview? _preview;
  final _overwrite = <String>{};
  final _unlock = <String>{};
  List<String> _errors = const [];
  bool _checking = false;
  bool _running = false;
  int _checks = 0;

  ScheduledRollout get _rollout => _latest.rollout;

  bool get _cancelled => _rollout.status == ScheduledRolloutStatus.CANCELLED;

  List<_Destination> get _destinations => [
    for (final p in _latest.positions) (toAt: p.at, cancel: false),
    (toAt: null, cancel: false),
    if (!_cancelled) (toAt: null, cancel: true),
  ];

  List<String> _reasons(Object e, String otherwise) {
    final reasons = refusalReasons(e);
    return reasons.isEmpty ? [otherwise] : [for (final r in reasons) r.message];
  }

  void _choose(_Destination? to) {
    if (to == null || to == _to) return;
    // only what happens afterwards has changed, so what they have ticked still stands
    if (_preview != null && to.toAt == _to?.toAt) {
      return setState(() => _to = to);
    }
    _to = to;
    _errors = const [];
    _check();
  }

  /// Asks what it would change, dropping an answer that comes after another was asked for. What was ticked was about
  /// the answer before, so it is asked again.
  Future<void> _check() async {
    final check = ++_checks;
    setState(() {
      _checking = true;
      _preview = null;
      _overwrite.clear();
      _unlock.clear();
    });
    ScheduledRolloutStepBackPreview? preview;
    Object? failed;
    try {
      preview = await widget.bloc.previewStepBack(_rollout.id, _to?.toAt);
    } catch (e) {
      failed = e;
    }
    if (!mounted || check != _checks) return;
    setState(() {
      _checking = false;
      _preview = preview;
      if (failed != null) {
        _errors = {
          ..._errors,
          ..._reasons(
            failed,
            AppLocalizations.of(context)!.rolloutStepBackCheckFailed,
          ),
        }.toList();
      }
    });
  }

  bool _asksToUnlock(ScheduledRolloutStepBackFeatureValue f) =>
      f.needsUnlock ||
      (f.needsUnlockToOverwrite && _overwrite.contains(f.featureValueId));

  Future<void> _run() async {
    final preview = _preview;
    final to = _to;
    if (_running || preview == null || to == null) return;
    setState(() {
      _running = true;
      _errors = const [];
    });
    try {
      await widget.bloc.runStepBack(
        widget.stepBack,
        ScheduledRolloutStepBack(
          version: preview.version,
          toAt: to.toAt,
          overwriteConflicts: _overwrite.toList(),
          unlock: [
            for (final f in preview.featureValues)
              if (_asksToUnlock(f) && _unlock.contains(f.featureValueId))
                f.featureValueId,
          ],
        ),
        cancel: to.cancel,
      );
    } catch (e) {
      if (!mounted) return;
      _errors = _reasons(e, AppLocalizations.of(context)!.rolloutActionFailed);
      await _refresh();
    }
  }

  /// It may have changed, or got part of the way, so they decide again from how it is now.
  Future<void> _refresh() async {
    try {
      final latest = await widget.bloc.stepBackOf(_rollout.id);
      if (!mounted) return;
      _latest = latest;
      if (!_destinations.contains(_to)) _to = null;
    } catch (_) {
      // checking again says what is wrong
    }
    if (!mounted) return;
    _running = false;
    if (_to != null) return _check();
    setState(() => _preview = null);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final preview = _preview;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          _cancelled
              ? l10n.rolloutStepBackHelpCancelled
              : _to?.cancel == true
              ? l10n.rolloutStepBackHelpCancels
              : l10n.rolloutStepBackHelp,
        ),
        RolloutProblems(_rollout),
        const SizedBox(height: 16.0),
        Wrap(
          spacing: 16.0,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Text(l10n.rolloutStepBackTo, style: theme.textTheme.titleMedium),
            FHTestId(
              'rollout-step-back-to',
              child: DropdownButton<_Destination>(
                value: _to,
                hint: Text(l10n.rolloutStepBackChoose),
                items: [
                  for (final to in _destinations)
                    DropdownMenuItem(value: to, child: Text(_name(l10n, to))),
                ],
                onChanged: _running ? null : _choose,
              ),
            ),
          ],
        ),
        const SizedBox(height: 16.0),
        for (final e in _errors)
          Padding(
            padding: const EdgeInsets.only(bottom: 8.0),
            child: Text(e, style: TextStyle(color: theme.colorScheme.error)),
          ),
        if (_checking)
          const FHLoadingIndicator()
        else if (preview == null && _to != null)
          FHTestId(
            'rollout-step-back-check',
            child: OutlinedButton(
              onPressed: _running
                  ? null
                  : () {
                      setState(() => _errors = const []);
                      _refresh();
                    },
              child: Text(l10n.rolloutStepBackCheckAgain),
            ),
          )
        else if (preview != null && preview.featureValues.isEmpty)
          Text(l10n.rolloutStepBackNothing)
        else if (preview != null)
          Wrap(
            spacing: 16.0,
            runSpacing: 16.0,
            children: [
              for (final f in preview.featureValues) _feature(l10n, theme, f),
            ],
          ),
        const SizedBox(height: 24.0),
        Row(
          children: [
            FHFlatButtonTransparent(
              title: l10n.cancel,
              keepCase: true,
              onPressed: widget.bloc.close,
            ),
            const SizedBox(width: 16.0),
            FHTestId(
              'rollout-step-back-ok',
              child: FilledButton(
                onPressed: _running || preview == null ? null : _run,
                child: Text(
                  _to?.cancel == true
                      ? l10n.rolloutStepBackAndCancel
                      : l10n.rolloutStepBack,
                ),
              ),
            ),
            if (_running) ...[
              const SizedBox(width: 16.0),
              const SizedBox.square(
                dimension: 24.0,
                child: CircularProgressIndicator(strokeWidth: 2.0),
              ),
            ],
          ],
        ),
      ],
    );
  }

  String _name(AppLocalizations l10n, _Destination to) {
    if (to.toAt case final at?) {
      return at == _rollout.positionAt
          ? l10n.rolloutStepBackHere(pointText(at))
          : pointText(at);
    }
    return to.cancel
        ? l10n.rolloutStepBackStartCancel
        : l10n.rolloutStepBackStart;
  }

  Widget _feature(
    AppLocalizations l10n,
    ThemeData theme,
    ScheduledRolloutStepBackFeatureValue f,
  ) {
    final id = f.featureValueId;
    final name = f.featureKey;
    final overwriting = _overwrite.contains(id);
    final by = f.changedSinceBy?.name;
    void tick(Set<String> ticked, bool on) {
      if (_running) return;
      setState(() => on ? ticked.add(id) : ticked.remove(id));
    }

    return Container(
      key: ValueKey(id),
      width: 480,
      padding: const EdgeInsets.all(16.0),
      decoration: BoxDecoration(
        border: Border.all(color: theme.colorScheme.outlineVariant),
        borderRadius: BorderRadius.circular(8.0),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(name, style: theme.textTheme.titleSmall),
          const SizedBox(height: 8.0),
          if (f.items.any(
            (i) => i.result == ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED,
          ))
            Text(l10n.rolloutStepBackArchived(name))
          else
            for (final item in f.items)
              _Item(item: item, overwriting: overwriting),
          if (by != null)
            Text(
              l10n.rolloutStepBackChangedBy(by),
              style: theme.textTheme.bodySmall,
            ),
          if (f.items.any(
            (i) => i.result == ScheduledRolloutResult.UNDO_CONFLICT,
          ))
            LabelledCheckbox(
              testId: 'rollout-step-back-overwrite-$name',
              label: l10n.rolloutStepBackOverwrite(name),
              value: overwriting,
              onChanged: (on) => tick(_overwrite, on),
            ),
          if (_asksToUnlock(f)) ...[
            LabelledCheckbox(
              testId: 'rollout-step-back-unlock-$name',
              label: l10n.rolloutStepBackUnlock(name),
              value: _unlock.contains(id),
              onChanged: (on) => tick(_unlock, on),
            ),
            if (!_unlock.contains(id))
              Text(
                l10n.rolloutStepBackUnlockHelp,
                style: theme.textTheme.bodySmall?.copyWith(
                  color: theme.colorScheme.error,
                ),
              ),
          ],
        ],
      ),
    );
  }
}

/// one part of a feature, and what it goes back to
class _Item extends StatelessWidget {
  final ScheduledRolloutStepBackItem item;
  final bool overwriting;

  const _Item({required this.item, required this.overwriting});

  String _text(AppLocalizations l10n, Object? value) => switch ((
    item.field,
    value,
  )) {
    ('lock', final v) => v == true ? l10n.rolloutLocked : l10n.rolloutUnlocked,
    ('percentage', final num v) => percentText(v.toInt()),
    ('percentage', _) => l10n.rolloutOwnPercentage,
    (_, final v) => valueText(l10n, v),
  };

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final type = item.type;
    final name = type == null
        ? l10n.rolloutStepBackLock
        : targetWords(l10n, type, item.strategyName);
    final conflict = item.result == ScheduledRolloutResult.UNDO_CONFLICT;
    final from = _text(l10n, item.current);
    final to = _text(
      l10n,
      conflict && overwriting ? item.toIfOverwritten : item.to,
    );
    return Padding(
      padding: const EdgeInsets.only(bottom: 8.0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          // read as one, or a screen reader says a value without what it is of
          MergeSemantics(
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(child: Text(name)),
                const SizedBox(width: 8.0),
                Expanded(
                  child: Text(
                    item.result == ScheduledRolloutResult.SKIPPED_ORPHANED
                        ? l10n.rolloutStepBackStrategyGone
                        : from == to
                        ? l10n.rolloutStepBackStays(from)
                        : l10n.rolloutStepBackBecomes(from, to),
                    textAlign: TextAlign.end,
                    style: const TextStyle(fontWeight: FontWeight.bold),
                  ),
                ),
              ],
            ),
          ),
          if (conflict)
            Text(
              l10n.rolloutStepBackConflict(_text(l10n, item.set_)),
              style: theme.textTheme.bodySmall?.copyWith(
                color: theme.colorScheme.error,
              ),
            ),
        ],
      ),
    );
  }
}
