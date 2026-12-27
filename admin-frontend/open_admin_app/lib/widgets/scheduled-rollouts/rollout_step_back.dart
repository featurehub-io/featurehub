import 'dart:async';

import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/widgets/access_tokens/labelled_checkbox.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_track.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

/// one part of a feature, as a step back is told to overwrite it
typedef _Part = ({String targetId, String field});

/// Steps a scheduled rollout back: they move a handle back along its points, see what the server says that would
/// change, and decide about everything that someone has changed or locked since.
class RolloutStepBackScreen extends StatefulWidget {
  /// how long the handle has to be left alone before it is asked what going there would change
  static const settles = Duration(milliseconds: 300);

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

  /// every point in order. The stop before it started is 0, so each is one on from its place here
  late List<DateTime> _points;
  late Set<DateTime> _destinations;
  late int _now;

  /// where the handle is. It starts at now: one that was left incomplete may have been on its way anywhere
  late int _to;
  Timer? _settling;
  ScheduledRolloutStepBackPreview? _preview;
  final _overwrite = <_Part>{};
  final _unlock = <String>{};
  bool _cancel = false;
  List<String> _errors = const [];
  bool _checking = false;
  bool _running = false;
  int _checks = 0;

  ScheduledRollout get _rollout => _latest.rollout;

  bool get _cancelled => _rollout.status == ScheduledRolloutStatus.CANCELLED;

  /// null is before it started
  DateTime? get _toAt => _to == 0 ? null : _points[_to - 1];

  bool _canGoTo(int stop) =>
      stop == 0 || _destinations.contains(_points[stop - 1]);

  @override
  void initState() {
    super.initState();
    _place();
    _to = _now;
    // something it changed may still be left to undo where it is
    if (_canGoTo(_to)) _check();
  }

  @override
  void dispose() {
    _settling?.cancel();
    super.dispose();
  }

  void _place() {
    final at = _rollout.positionAt?.toUtc();
    _destinations = {for (final p in _latest.positions) p.at.toUtc()};
    _points = {
      ..._rollout.points.map((p) => p.toUtc()),
      ..._destinations,
      ?at,
    }.sorted((a, b) => a.compareTo(b));
    _now = at == null ? 0 : _points.indexOf(at) + 1;
  }

  void _forget() {
    _preview = null;
    _overwrite.clear();
    _unlock.clear();
  }

  void _move(int to) {
    _settling?.cancel();
    // whatever was being asked about, it isn't there any more
    _checks++;
    setState(() {
      _to = to;
      _errors = const [];
      _cancel = false;
      _forget();
      _checking = _canGoTo(to);
    });
    if (_checking) _settling = Timer(RolloutStepBackScreen.settles, _check);
  }

  List<String> _reasons(Object e, String otherwise) {
    final reasons = refusalReasons(e);
    return reasons.isEmpty ? [otherwise] : [for (final r in reasons) r.message];
  }

  /// Asks what it would change, dropping an answer that comes after another was asked for. What was chosen was about
  /// the answer before, so it is asked again.
  Future<void> _check() async {
    final check = ++_checks;
    setState(() {
      _checking = true;
      _forget();
    });
    ScheduledRolloutStepBackPreview? preview;
    Object? failed;
    try {
      preview = await widget.bloc.previewStepBack(_rollout.id, _toAt);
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

  _Part _part(ScheduledRolloutStepBackItem item) =>
      (targetId: item.targetId ?? '', field: item.field);

  /// whether there is a choice to make: someone's change can already be what it would be overwritten with
  bool _asksToOverwrite(ScheduledRolloutStepBackItem item) =>
      item.result == ScheduledRolloutResult.UNDO_CONFLICT &&
      item.toIfOverwritten != item.to;

  bool _overwrites(ScheduledRolloutStepBackItem item) =>
      _asksToOverwrite(item) && _overwrite.contains(_part(item));

  Object? _becomes(ScheduledRolloutStepBackItem item) =>
      _overwrites(item) ? item.toIfOverwritten : item.to;

  bool _asksToUnlock(ScheduledRolloutStepBackFeatureValue f) =>
      f.needsUnlock ||
      (f.needsUnlockToOverwrite &&
          f.items.any((i) => _overwrites(i) && _becomes(i) != i.current));

  /// one that is locked is left as it is, all of it, until they say to unlock it
  bool _staysLocked(ScheduledRolloutStepBackFeatureValue f) =>
      _asksToUnlock(f) && !_unlock.contains(f.featureValueId);

  bool _changes(
    ScheduledRolloutStepBackFeatureValue f,
    ScheduledRolloutStepBackItem item,
  ) =>
      item.result != ScheduledRolloutResult.SKIPPED_ORPHANED &&
      item.result != ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED &&
      _becomes(item) != item.current &&
      !_staysLocked(f);

  Future<void> _run() async {
    final preview = _preview;
    if (_running || preview == null) return;
    setState(() {
      _running = true;
      _errors = const [];
    });
    final items = preview.featureValues.expand((f) => f.items);
    try {
      await widget.bloc.runStepBack(
        widget.stepBack,
        ScheduledRolloutStepBack(
          version: preview.version,
          toAt: _toAt,
          overwriteConflicts: [
            for (final i in items.where(_overwrites))
              ScheduledRolloutStepBackOverwrite(
                targetId: i.targetId!,
                field: i.field,
              ),
          ],
          unlock: [
            for (final f in preview.featureValues)
              if (_asksToUnlock(f) && !_staysLocked(f)) f.featureValueId,
          ],
        ),
        cancel: _cancel,
      );
    } catch (e) {
      if (!mounted) return;
      _errors = _reasons(e, AppLocalizations.of(context)!.rolloutActionFailed);
      await _refresh();
    }
  }

  /// It may have changed, or got part of the way, so they decide again from how it is now.
  Future<void> _refresh() async {
    final toAt = _toAt;
    try {
      final latest = await widget.bloc.stepBackOf(_rollout.id);
      if (!mounted) return;
      _latest = latest;
      _place();
      final there = toAt == null ? 0 : _points.indexOf(toAt) + 1;
      _to = toAt == null || (there > 0 && _canGoTo(there)) ? there : _now;
      if (_to != 0 || _cancelled) _cancel = false;
    } catch (_) {
      // checking again says what is wrong
    }
    if (!mounted) return;
    _running = false;
    if (_canGoTo(_to)) return _check();
    setState(_forget);
  }

  String _name(AppLocalizations l10n, int stop) =>
      stop == 0 ? l10n.rolloutBeforeStart : l10n.rolloutPointNumber(stop);

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final preview = _preview;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        _status(l10n, theme),
        RolloutProblems(_rollout),
        const SizedBox(height: 16.0),
        _Panel(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(l10n.rolloutStepBackDrag, style: theme.textTheme.bodySmall),
              const SizedBox(height: 16.0),
              _track(l10n),
            ],
          ),
        ),
        const SizedBox(height: 16.0),
        for (final e in _errors)
          Padding(
            padding: const EdgeInsets.only(bottom: 8.0),
            child: Text(e, style: TextStyle(color: theme.colorScheme.error)),
          ),
        if (_checking)
          const FHLoadingIndicator()
        else if (preview == null && _canGoTo(_to))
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
          _table(l10n, theme, preview),
        const SizedBox(height: 16.0),
        _footer(l10n, preview),
      ],
    );
  }

  Widget _status(AppLocalizations l10n, ThemeData theme) {
    final paused = _rollout.status == ScheduledRolloutStatus.PAUSED;
    return Wrap(
      spacing: 16.0,
      runSpacing: 8.0,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        RolloutStatusIcon(_rollout),
        FHTestId(
          'rollout-step-back-status',
          child: Text(
            paused
                ? l10n.rolloutPausedToStepBack
                : rolloutStatusText(l10n, _rollout),
            style: theme.textTheme.titleMedium,
          ),
        ),
        Text(_latest.environment, style: theme.textTheme.bodyMedium),
        FHTestId(
          'rollout-step-back-stop',
          child: OutlinedButton(
            onPressed: _running ? null : widget.bloc.close,
            child: Text(l10n.rolloutStopSteppingBack),
          ),
        ),
        if (paused)
          Text(
            l10n.rolloutStopSteppingBackHelp,
            style: theme.textTheme.bodySmall,
          ),
      ],
    );
  }

  Widget _track(AppLocalizations l10n) {
    // the slider can ask about these once there are others
    final points = _points;
    return RolloutTrack(
      testId: 'rollout-step-back-to',
      index: _to,
      now: _now.toDouble(),
      nowLabel: l10n.rolloutNow,
      undoes: true,
      says: (i) => l10n.rolloutStepBackHandle(switch (i) {
        0 => l10n.rolloutBeforeStart,
        _ => l10n.rolloutPointOf(i, points.length, pointText(points[i - 1])),
      }),
      onChanged: _running ? null : _move,
      stops: [
        for (var i = 0; i <= _points.length; i++)
          RolloutStop(
            _name(l10n, i),
            at: i == 0 ? null : pointText(_points[i - 1]),
            // it can always be put back to now
            enabled: i == _now || _canGoTo(i),
            note: i > _now
                ? l10n.rolloutNotReached
                : !_canGoTo(i)
                ? l10n.rolloutPassedOver
                : i == _to
                ? l10n.rolloutStepBackToHere
                : null,
          ),
      ],
    );
  }

  Widget _table(
    AppLocalizations l10n,
    ThemeData theme,
    ScheduledRolloutStepBackPreview preview,
  ) {
    final found = preview.featureValues;
    final values = found
        .expand((f) => f.items)
        .where((i) => i.targetId != null)
        .toList();
    final changed = values
        .where((i) => i.result == ScheduledRolloutResult.UNDO_CONFLICT)
        .length;
    final heading = theme.textTheme.bodySmall;
    final line = BorderSide(color: theme.colorScheme.outlineVariant);
    return _Panel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Wrap(
            spacing: 16.0,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              Text(
                _to == 0
                    ? l10n.rolloutStepBackStartChanges
                    : l10n.rolloutStepBackChanges(_name(l10n, _to)),
                style: theme.textTheme.titleMedium,
              ),
              Text(
                [
                  l10n.rolloutStepBackSummary(found.length, values.length),
                  if (changed > 0) l10n.rolloutStepBackSince(changed),
                ].join(' · '),
                style: heading,
              ),
            ],
          ),
          const SizedBox(height: 8.0),
          LayoutBuilder(
            builder: (context, constraints) => SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              child: SizedBox(
                width: constraints.maxWidth < 900 ? 900 : constraints.maxWidth,
                child: Table(
                  columnWidths: const {
                    0: FlexColumnWidth(2),
                    1: FlexColumnWidth(2),
                    2: FlexColumnWidth(3),
                    3: FlexColumnWidth(2),
                    4: FlexColumnWidth(5),
                  },
                  border: TableBorder(horizontalInside: line),
                  defaultVerticalAlignment: TableCellVerticalAlignment.middle,
                  children: [
                    TableRow(
                      children: [
                        for (final h in [
                          l10n.rolloutColumnFeature,
                          l10n.rolloutColumnWhat,
                          l10n.rolloutNow,
                          _to == 0
                              ? l10n.rolloutBeforeStart
                              : l10n.rolloutColumnAt(_name(l10n, _to)),
                          l10n.rolloutColumnResult,
                        ])
                          _Cell(Text(h, style: heading)),
                      ],
                    ),
                    for (final f in found)
                      for (final item in f.items) _row(l10n, theme, f, item),
                  ],
                ),
              ),
            ),
          ),
          for (final f in found)
            if (f.items.any(
              (i) =>
                  i.result == ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED,
            ))
              Padding(
                padding: const EdgeInsets.only(top: 8.0),
                child: Text(l10n.rolloutStepBackArchived(f.featureKey)),
              ),
        ],
      ),
    );
  }

  String _text(
    AppLocalizations l10n,
    ScheduledRolloutStepBackItem item,
    Object? value,
  ) => switch ((item.field, value)) {
    ('lock', final v) => v == true ? l10n.rolloutLocked : l10n.rolloutUnlocked,
    ('percentage', final num v) => percentText(v.toInt()),
    ('percentage', _) => l10n.rolloutOwnPercentage,
    (_, final v) => valueText(l10n, v),
  };

  TableRow _row(
    AppLocalizations l10n,
    ThemeData theme,
    ScheduledRolloutStepBackFeatureValue f,
    ScheduledRolloutStepBackItem item,
  ) {
    final conflict = item.result == ScheduledRolloutResult.UNDO_CONFLICT;
    final gone = item.result == ScheduledRolloutResult.SKIPPED_ORPHANED;
    final type = item.type;
    final what = type == null
        ? l10n.rolloutStepBackLock
        : targetWords(l10n, type, item.strategyName);
    return TableRow(
      key: ValueKey((f.featureValueId, _part(item))),
      decoration: BoxDecoration(
        color: conflict
            ? (theme.extension<FHColors>() ??
                      (theme.brightness == Brightness.dark
                          ? FHColors.dark
                          : FHColors.light))
                  .warning
                  .withValues(alpha: 0.10)
            : null,
      ),
      children: [
        _Cell(Text(f.featureKey)),
        _Cell(Text(what)),
        _Cell(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (!gone)
                Text(
                  _text(l10n, item, item.current),
                  style: conflict
                      ? const TextStyle(fontWeight: FontWeight.bold)
                      : null,
                ),
              if (conflict)
                Text(_changedBy(l10n, item), style: theme.textTheme.bodySmall),
            ],
          ),
        ),
        _Cell(
          Text(
            _text(l10n, item, switch (item.result) {
              ScheduledRolloutResult.UNDO_CONFLICT => item.toIfOverwritten,
              _ => item.to,
            }),
          ),
        ),
        _Cell(
          type == null
              ? _lockResult(l10n, theme, f, item)
              : _asksToOverwrite(item)
              ? _choice(l10n, theme, f, item, what)
              : _result(l10n, f, item),
        ),
      ],
    );
  }

  String _changedBy(AppLocalizations l10n, ScheduledRolloutStepBackItem item) {
    final by = item.changedBy?.name;
    final at = item.changedAt;
    final set = _text(l10n, item, item.set_);
    if (by == null || at == null) return l10n.rolloutStepBackChangedSince(set);
    // it has set it again since they did
    return item.current == item.set_
        ? l10n.rolloutStepBackChangedBetween(by, pointText(at))
        : l10n.rolloutStepBackChangedAfter(by, pointText(at), set);
  }

  Widget _result(
    AppLocalizations l10n,
    ScheduledRolloutStepBackFeatureValue f,
    ScheduledRolloutStepBackItem item,
  ) {
    final changes = _changes(f, item);
    return Text(switch (item.result) {
      ScheduledRolloutResult.SKIPPED_ORPHANED =>
        l10n.rolloutStepBackStrategyGone,
      ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED =>
        l10n.rolloutStepBackIsArchived,
      _ when changes => l10n.rolloutStepBackGoesBack(
        _text(l10n, item, _becomes(item)),
      ),
      _ when _becomes(item) == item.current => l10n.rolloutStepBackNoChange,
      _ => l10n.rolloutStepBackIsLocked,
    }, style: changes ? const TextStyle(fontWeight: FontWeight.bold) : null);
  }

  Widget _choice(
    AppLocalizations l10n,
    ThemeData theme,
    ScheduledRolloutStepBackFeatureValue f,
    ScheduledRolloutStepBackItem item,
    String what,
  ) {
    Widget says(String words) => ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 180),
      child: Text(words, maxLines: 1, overflow: TextOverflow.ellipsis),
    );
    final kept = _text(l10n, item, item.to);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Semantics(
          container: true,
          explicitChildNodes: true,
          label: l10n.rolloutStepBackChoiceOf(what, f.featureKey),
          child: SegmentedButton<bool>(
            showSelectedIcon: false,
            segments: [
              ButtonSegment(
                value: false,
                label: says(
                  item.to == item.current
                      ? l10n.rolloutStepBackKeep(kept)
                      : l10n.rolloutStepBackPutBack(kept),
                ),
              ),
              ButtonSegment(
                value: true,
                label: says(
                  l10n.rolloutStepBackOverwriteWith(
                    _text(l10n, item, item.toIfOverwritten),
                  ),
                ),
              ),
            ],
            selected: {_overwrites(item)},
            onSelectionChanged: _running
                ? null
                : (chosen) => setState(
                    () => chosen.single
                        ? _overwrite.add(_part(item))
                        : _overwrite.remove(_part(item)),
                  ),
          ),
        ),
        if (f.needsUnlockToOverwrite && item.toIfOverwritten != item.current)
          Padding(
            padding: const EdgeInsets.only(top: 4.0),
            child: Text(
              l10n.rolloutStepBackNeedsUnlock,
              style: theme.textTheme.bodySmall,
            ),
          ),
      ],
    );
  }

  Widget _lockResult(
    AppLocalizations l10n,
    ThemeData theme,
    ScheduledRolloutStepBackFeatureValue f,
    ScheduledRolloutStepBackItem item,
  ) {
    if (!_asksToUnlock(f)) return _result(l10n, f, item);
    final id = f.featureValueId;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        LabelledCheckbox(
          testId: 'rollout-step-back-unlock-${f.featureKey}',
          label: l10n.rolloutStepBackUnlock(f.featureKey),
          value: _unlock.contains(id),
          onChanged: (on) {
            if (_running) return;
            setState(() => on ? _unlock.add(id) : _unlock.remove(id));
          },
        ),
        if (!_unlock.contains(id))
          Text(
            l10n.rolloutStepBackUnlockHelp,
            style: theme.textTheme.bodySmall?.copyWith(
              color: theme.colorScheme.error,
            ),
          ),
      ],
    );
  }

  Widget _footer(
    AppLocalizations l10n,
    ScheduledRolloutStepBackPreview? preview,
  ) {
    final found = preview?.featureValues ?? const [];
    final count = [
      for (final f in found) ...f.items.where((i) => _changes(f, i)),
    ].length;
    final conflicts = found
        .expand((f) => f.items)
        .where(_asksToOverwrite)
        .toList();
    final environment = _latest.environment;
    return _Panel(
      child: Wrap(
        spacing: 16.0,
        runSpacing: 8.0,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          if (preview != null)
            Text(
              _cancelled
                  ? l10n.rolloutStepBackFooterCancelled(environment)
                  : _cancel
                  ? l10n.rolloutStepBackFooterCancels(environment)
                  : _to == 0
                  ? l10n.rolloutStepBackFooterStart(environment)
                  : l10n.rolloutStepBackFooterPoint(
                      environment,
                      _name(l10n, _to),
                    ),
            ),
          if (conflicts.isNotEmpty)
            FHTestId(
              'rollout-step-back-overwrite-all',
              child: OutlinedButton(
                onPressed: _running || conflicts.every(_overwrites)
                    ? null
                    : () => setState(
                        () => _overwrite.addAll(conflicts.map(_part)),
                      ),
                child: Text(l10n.rolloutStepBackOverwriteAll),
              ),
            ),
          if (preview != null && _to == 0 && !_cancelled)
            LabelledCheckbox(
              testId: 'rollout-step-back-cancel',
              label: l10n.rolloutStepBackThenCancel,
              value: _cancel,
              onChanged: (on) {
                if (!_running) setState(() => _cancel = on);
              },
            ),
          FHTestId(
            'rollout-step-back-ok',
            child: FilledButton(
              onPressed: _running || preview == null ? null : _run,
              child: Text(
                preview == null
                    ? l10n.rolloutStepBack
                    : _to == 0
                    ? l10n.rolloutStepBackDoStart(count)
                    : l10n.rolloutStepBackDo(_name(l10n, _to), count),
              ),
            ),
          ),
          if (_running)
            const SizedBox.square(
              dimension: 24.0,
              child: CircularProgressIndicator(strokeWidth: 2.0),
            ),
        ],
      ),
    );
  }
}

class _Panel extends StatelessWidget {
  final Widget child;

  const _Panel({required this.child});

  @override
  Widget build(BuildContext context) => Container(
    width: double.infinity,
    padding: const EdgeInsets.all(16.0),
    decoration: BoxDecoration(
      border: Border.all(color: Theme.of(context).colorScheme.outlineVariant),
      borderRadius: BorderRadius.circular(8.0),
    ),
    child: child,
  );
}

class _Cell extends StatelessWidget {
  final Widget child;

  const _Cell(this.child);

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.symmetric(horizontal: 8.0, vertical: 12.0),
    child: child,
  );
}
