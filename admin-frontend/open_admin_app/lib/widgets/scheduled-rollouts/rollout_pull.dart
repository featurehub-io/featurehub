import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/access_tokens/labelled_checkbox.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_notice.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_dialogs.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_links.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_match.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_pull_plan.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_table.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

/// Whether [error] is because the copy, its original or the link between them isn't as it was shown.
bool _hasMoved(Object error) =>
    (error is ApiException && error.code == 404) ||
    refusalReasons(error)
        .any((r) => r.code == ScheduledRolloutRefusalCode.VERSION);

/// Shows what pulling the changes made to a copy's original would do to the copy, and pulls them.
class RolloutPullScreen extends StatefulWidget {
  final ScheduledRolloutsBloc bloc;
  final RolloutPulling pulling;
  final DateTime Function() now;

  const RolloutPullScreen({
    super.key,
    required this.bloc,
    required this.pulling,
    this.now = DateTime.now,
  });

  @override
  State<RolloutPullScreen> createState() => _RolloutPullScreenState();
}

class _RolloutPullScreenState extends State<RolloutPullScreen> {
  late RolloutPulling _pulling = widget.pulling;

  /// what each new strategy is here, by the original's target. Null is to leave it out
  final _matches = <String, String?>{};
  final _times = <DateTime, DateTime>{};
  bool _spaced = false;

  /// the features to unlock, and whether each is locked again at the end
  final _unlock = <String, bool>{};

  bool _running = false;
  bool _moved = false;
  List<String> _errors = const [];

  ScheduledRollout get _rollout => _pulling.rollout;
  ScheduledRolloutLinked get _original => _pulling.original;
  String get _from => _original.environmentName ?? '';
  String get _to => widget.bloc.environmentOf(_rollout);
  bool get _pauses => _rollout.status == ScheduledRolloutStatus.RUNNING;

  PullPlan get _plan => PullPlan(
    _pulling.preview,
    matches: _matches,
    spaced: _spaced,
    times: _times,
  );

  /// Shows how things are now, with what they chose that can still be chosen.
  Future<void> _reload() async {
    try {
      final latest = await widget.bloc.pullingTo(_rollout.id);
      if (!mounted) return;
      if (latest is! RolloutPulling) {
        return await widget.bloc.showOrClose(_rollout);
      }
      setState(() {
        _pulling = latest;
        final asked = {for (final (_, t) in _plan.asked) t.upstreamTargetId: t};
        _matches.removeWhere(
          (id, ref) =>
              !asked.containsKey(id) ||
              (ref != null &&
                  !asked[id]!.candidates.any((c) => c.strategyRef == ref)),
        );
        _dropTimes();
      });
    } catch (e, s) {
      widget.bloc.mrClient.dialogError(e, s);
    }
  }

  /// Drops the times they chose for points that aren't to come any more, or where they can't be now.
  void _dropTimes() {
    final toCome = {for (final p in _plan.points) ?p.upstreamAt};
    _times.removeWhere((at, _) => !toCome.contains(at));
    while (true) {
      // one that goes back to when it usually is can be in another's way
      final plan = _plan;
      final wrong = plan.points.firstWhereOrNull(
        (p) => _times.containsKey(p.upstreamAt) && !plan.canBeAt(p, p.at),
      );
      if (wrong == null) return;
      _times.remove(wrong.upstreamAt);
    }
  }

  /// Once skipping has been tried. They stay here if it was refused, as there is still something to review.
  Future<void> _skipped(Object? error) async {
    if (!mounted) return;
    if (error == null) return widget.bloc.showOrClose(_rollout);
    if (!_hasMoved(error)) return;
    setState(() => _running = true);
    await _reload();
    if (!mounted) return;
    setState(() {
      _running = false;
      _moved = true;
    });
  }

  Future<void> _pull({bool pause = false}) async {
    if (_running) return;
    setState(() {
      _running = true;
      _moved = false;
      _errors = const [];
    });
    try {
      await widget.bloc.pull(_rollout, _plan.request(_unlock, pause: pause));
    } catch (e) {
      if (!mounted) return;
      final reasons = refusalReasons(e);
      final moved = _hasMoved(e);
      if (moved) await _reload();
      if (!mounted) return;
      setState(() {
        _moved = moved;
        _errors = moved
            ? const []
            : reasons.isEmpty
            ? [AppLocalizations.of(context)!.rolloutActionFailed]
            : [for (final r in reasons) r.message];
      });
    } finally {
      if (mounted) setState(() => _running = false);
    }
  }

  void _askToPause(AppLocalizations l10n) {
    final client = widget.bloc.mrClient;
    final next = nextChange(_rollout);
    client.addOverlay(
      (_) => RolloutConfirmDialog(
        client: client,
        title: l10n.rolloutPullPauseTitle,
        says: [
          next == null
              ? l10n.rolloutPullPauseHelpNoNext
              : l10n.rolloutPullPauseHelp(pointText(next)),
          l10n.rolloutPullStaysPaused,
        ],
        confirm: l10n.rolloutPullPause,
        // what goes wrong is said on the page, beside what it is about
        onConfirm: () async {
          _pull(pause: true);
        },
      ),
    );
  }

  void _changeTime(AppLocalizations l10n, PulledPoint point) =>
      widget.bloc.mrClient.addOverlay(
        (_) => PointDialog(
          client: widget.bloc.mrClient,
          title: l10n.rolloutPullMovePointOf(point.number!),
          confirm: l10n.rolloutMovePoint,
          initial: point.at,
          onPoint: (at) {
            if (!_plan.canBeAt(point, at)) return l10n.rolloutTimeTaken;
            setState(() => _times[point.upstreamAt!] = at);
            return null;
          },
        ),
      );

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final plan = _plan;
    final cant = _cant(l10n);
    final toChoose = plan.toChoose;
    final canPull =
        takesChanges(_rollout.status) && _rollout.archivedAt == null;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.medium,
      children: [
        _header(l10n, theme),
        if (_moved)
          FHNotice(
            title: l10n.rolloutPullMoved,
            child: Text(l10n.rolloutPullMovedHelp),
          ),
        if (cant.isNotEmpty)
          FHNotice(
            title: l10n.rolloutPullCant(cant.length),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: FHSpace.extraSmall,
              children: [for (final c in cant) Text(c)],
            ),
          ),
        if (plan.asked.isNotEmpty) Text(l10n.rolloutPullMatchHelp(_from, _to)),
        for (final (f, t) in plan.asked)
          RolloutMatchCard(
            key: ValueKey(t.upstreamTargetId),
            feature: f.featureName,
            featureKey: f.featureKey,
            target: ScheduledRolloutCopyTarget(
              targetId: t.upstreamTargetId!,
              type: t.type,
              strategyName: t.strategyName,
              needsMatch: true,
              candidates: t.candidates,
              rules: t.rules,
              steps: [for (final s in t.steps) ?s.after ?? s.notPulled],
            ),
            from: _from,
            to: _to,
            leaveOutHelp: l10n.rolloutPullLeaveOutHelp,
            answered: plan.isAnswered(t),
            answer: _matches[t.upstreamTargetId],
            problem: switch (plan.clashOf(f, t)) {
              null => null,
              final other => l10n.rolloutPullChosenTwice(
                other.strategyName ?? '',
              ),
            },
            onAnswer: (ref) => setState(() {
              _matches[t.upstreamTargetId!] = ref;
              _errors = const [];
            }),
          ),
        if (plan.changesNothing && plan.toChoose == 0)
          FHNotice(kind: FHNoticeKind.info, title: l10n.rolloutPullNoChange),
        if (plan.points.isNotEmpty) _after(l10n, theme, plan),
        if (plan.canSpace) _spacing(l10n, theme),
        if (plan.newlyLocked.isNotEmpty) _locked(l10n, theme, plan),
        Text(
          canPull
              ? [
                  l10n.rolloutPullStays,
                  switch (_rollout.status) {
                    ScheduledRolloutStatus.DRAFT => l10n.rolloutPullStaysDraft,
                    ScheduledRolloutStatus.SCHEDULED =>
                      l10n.rolloutPullStaysScheduled,
                    ScheduledRolloutStatus.CANCELLED =>
                      l10n.rolloutPullStaysCancelled,
                    ScheduledRolloutStatus.RUNNING =>
                      '${l10n.rolloutPullPausesFirst} ${l10n.rolloutPullStaysPaused}',
                    _ => l10n.rolloutPullStaysPaused,
                  },
                ].join(' ')
              : l10n.rolloutPullNotNow,
        ),
        for (final e in _errors)
          Text(e, style: TextStyle(color: theme.colorScheme.error)),
        Wrap(
          spacing: FHSpace.small,
          runSpacing: FHSpace.small,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            FHFlatButtonTransparent(
              title: l10n.cancel,
              keepCase: true,
              onPressed: () => widget.bloc.showOrClose(_rollout),
            ),
            FHTestId(
              'rollout-pull-skip',
              child: OutlinedButton(
                onPressed: _running
                    ? null
                    : () => askToSkip(
                        l10n,
                        widget.bloc,
                        _rollout,
                        _pulling.preview.upstreamRevision,
                        onTried: _skipped,
                        closesOn: _hasMoved,
                      ),
                child: Text(l10n.rolloutPullSkip),
              ),
            ),
            FHTestId(
              'rollout-pull-ok',
              child: FilledButton(
                onPressed:
                    _running ||
                        !canPull ||
                        toChoose > 0 ||
                        plan.hasClash ||
                        plan.points.any((p) => !plan.fits(p)) ||
                        !plan.hasPoints
                    ? null
                    : _pauses
                    ? () => _askToPause(l10n)
                    : _pull,
                child: Text(_pauses ? l10n.rolloutPullPause : l10n.rolloutPull),
              ),
            ),
            if (toChoose > 0) Text(l10n.rolloutCopyNeedsChoices(toChoose)),
          ],
        ),
      ],
    );
  }

  Widget _header(AppLocalizations l10n, ThemeData theme) {
    EnvironmentPolicy? policy(String? id) =>
        widget.bloc.environments.firstWhereOrNull((e) => e.id == id)?.policy;
    final by = _original.whoUpdated?.name;
    final at = _original.whenUpdated;
    return Wrap(
      spacing: 12.0,
      runSpacing: FHSpace.small,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        Text(_rollout.name, style: theme.textTheme.titleMedium),
        EnvironmentName(name: _from, policy: policy(_original.environmentId)),
        const ExcludeSemantics(child: Icon(Icons.arrow_forward, size: 16.0)),
        EnvironmentName(name: _to, policy: policy(_rollout.environmentId)),
        if (by != null && at != null)
          Text(
            l10n.rolloutPullUpdated(by, pointText(at)),
            style: theme.textTheme.bodySmall,
          ),
      ],
    );
  }

  /// why each change that can't be pulled can't be
  List<String> _cant(AppLocalizations l10n) {
    final points = _pulling.preview.points;
    // the copy's own points are numbered as it has them
    final numbers = {for (final p in _plan.points) p.index: p.numberWas};
    final said = <String>[];
    for (final (f, t) in _plan.targets) {
      final what =
          '${f.featureName}, ${targetWords(l10n, t.type, t.strategyName)}';
      if (t.leftOut != null &&
          t.leftOut != ScheduledRolloutLeftOutReason.ALREADY_APPLIED) {
        said.add(
          whyLeftOut(
            l10n,
            feature: f.featureName,
            type: t.type,
            name: t.strategyName,
            leftOut: t.leftOut,
            to: _to,
            sameEnvironment: _original.environmentId == _rollout.environmentId,
          ),
        );
        continue;
      }
      // they don't want any of it
      if (_plan.isAnswered(t) && _matches[t.upstreamTargetId] == null) continue;
      for (final s in t.steps) {
        final notPulled = s.notPulled;
        if (notPulled == null) continue;
        final wanted = changeWords(l10n, notPulled);
        said.add(switch ((points[s.point].state, s.before)) {
          (ScheduledRolloutPullPointState.TOO_LATE, _) =>
            l10n.rolloutPullTooLate(what, _from, wanted),
          (_, null) => l10n.rolloutPullAppliedWithout(
            what,
            numbers[s.point]!,
            _from,
            wanted,
          ),
          (_, final before?) => l10n.rolloutPullApplied(
            what,
            numbers[s.point]!,
            changeWords(l10n, before),
            _from,
            wanted,
          ),
        });
      }
    }
    return said;
  }

  Widget _after(AppLocalizations l10n, ThemeData theme, PullPlan plan) =>
      RolloutPanel(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: FHSpace.small,
          children: [
            Wrap(
              spacing: FHSpace.medium,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Text(
                  l10n.rolloutPullAfter(_to),
                  style: theme.textTheme.titleMedium,
                ),
                Text(l10n.rolloutPullMarked, style: theme.textTheme.bodySmall),
              ],
            ),
            RolloutGrid(
              headingHeight: 128.0,
              rowHeight: 88.0,
              points: [
                for (final p in plan.points) _heading(l10n, theme, plan, p),
              ],
              rows: [
                for (final r in plan.rows)
                  (
                    Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        RolloutWhat(
                          feature: r.feature.featureName,
                          type: r.type,
                          name: r.name,
                        ),
                        if (r.change != ScheduledRolloutPullChange.KEPT)
                          Text(
                            r.change == ScheduledRolloutPullChange.NEW_
                                ? l10n.rolloutPullNewRow
                                : l10n.rolloutPullRemovedRow,
                            style: theme.textTheme.bodySmall,
                          ),
                      ],
                    ),
                    [
                      for (final p in plan.points)
                        switch (r.cells[p.index]) {
                          null => const SizedBox(),
                          final c => _Changed(
                            was: c.before == null
                                ? null
                                : changeWords(l10n, c.before!),
                            now: c.after == null
                                ? null
                                : changeWords(l10n, c.after!),
                            quiet: p.isApplied,
                          ),
                        },
                    ],
                  ),
              ],
            ),
          ],
        ),
      );

  Widget _heading(
    AppLocalizations l10n,
    ThemeData theme,
    PullPlan plan,
    PulledPoint p,
  ) {
    final problem = plan.isTooEarly(p)
        ? l10n.rolloutPullTooEarly
        : !plan.fits(p)
        ? l10n.rolloutPullSameTime
        : p.isToCome && !p.at.isAfter(widget.now())
        ? l10n.rolloutPullGone
        : null;
    return Column(
      mainAxisAlignment: MainAxisAlignment.center,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        _Changed(
          was: p.was == null || p.isRemoved
              ? (p.isRemoved ? pointText(p.at) : null)
              : pointText(p.was!),
          now: p.isRemoved ? null : pointText(p.at),
          quiet: p.isApplied,
          // a new point says that it is
          marksNew: false,
        ),
        Text(
          p.isRemoved
              ? l10n.rolloutPullPointRemoved(p.numberWas!)
              : p.isApplied
              ? l10n.rolloutPullPointApplied(p.number!)
              : p.numberWas == null || p.numberWas == p.number
              ? l10n.rolloutPointNumber(p.number!)
              : l10n.rolloutPullPointWas(p.number!, p.numberWas!),
          style: theme.textTheme.bodySmall,
        ),
        if (problem != null)
          Text(
            problem,
            style: theme.textTheme.bodySmall?.copyWith(
              color: theme.colorScheme.error,
            ),
          ),
        if (p.isToCome)
          Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              if (p.isNew)
                Padding(
                  padding: const EdgeInsets.only(right: FHSpace.extraSmall),
                  child: RolloutTag(
                    icon: Icons.add,
                    text: l10n.rolloutPullNewPoint,
                    background: theme.colorScheme.primaryContainer,
                    foreground: theme.colorScheme.onPrimaryContainer,
                  ),
                ),
              Semantics(
                label: l10n.rolloutPullMovePointOf(p.number!),
                excludeSemantics: true,
                button: true,
                onTap: _running ? null : () => _changeTime(l10n, p),
                child: TextButton(
                  style: TextButton.styleFrom(
                    // in line with what is above it
                    padding: EdgeInsets.only(
                      left: p.isNew ? 8.0 : 0.0,
                      right: 8.0,
                    ),
                  ),
                  onPressed: _running ? null : () => _changeTime(l10n, p),
                  child: Text(l10n.rolloutPullMovePoint),
                ),
              ),
            ],
          ),
      ],
    );
  }

  Widget _spacing(AppLocalizations l10n, ThemeData theme) => RolloutPanel(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.small,
      children: [
        Text(l10n.rolloutPullTimes, style: theme.textTheme.titleMedium),
        RolloutChoices<bool>(
          label: l10n.rolloutPullTimes,
          atLeast: 260.0,
          value: _spaced,
          onChanged: _running
              ? null
              : (spaced) => setState(() {
                  _spaced = spaced;
                  _times.clear();
                }),
          choices: [
            RolloutChoice(
              id: 'rollout-pull-times-keep',
              value: false,
              title: Text(l10n.rolloutPullKeepTimes(_to)),
              subtitle: l10n.rolloutPullKeepTimesHelp(_from),
            ),
            RolloutChoice(
              id: 'rollout-pull-times-space',
              value: true,
              title: Text(l10n.rolloutPullSpace(_from)),
              subtitle: l10n.rolloutPullSpaceHelp,
            ),
          ],
        ),
      ],
    ),
  );

  Widget _locked(AppLocalizations l10n, ThemeData theme, PullPlan plan) =>
      RolloutPanel(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(l10n.rolloutPullLocked, style: theme.textTheme.titleMedium),
            Text(l10n.rolloutPullLockedHelp(_to)),
            for (final f in plan.newlyLocked) ...[
              LabelledCheckbox(
                testId: 'rollout-pull-unlock-${f.featureKey}',
                label: l10n.rolloutUnlock(f.featureName),
                value: _unlock.containsKey(f.featureValueId),
                onChanged: (on) => setState(
                  () => on
                      ? _unlock[f.featureValueId!] = true
                      : _unlock.remove(f.featureValueId),
                ),
              ),
              if (_unlock[f.featureValueId] case final relock?)
                Padding(
                  padding: const EdgeInsets.only(left: FHSpace.large),
                  child: LabelledCheckbox(
                    testId: 'rollout-pull-relock-${f.featureKey}',
                    label: l10n.rolloutRelock,
                    value: relock,
                    onChanged: (on) =>
                        setState(() => _unlock[f.featureValueId!] = on),
                  ),
                ),
            ],
          ],
        ),
      );
}

/// What something was, struck out, above what it will be. What stays the same is only shown once.
class _Changed extends StatelessWidget {
  final String? was;
  final String? now;

  /// it has been done, so it is only there to show where the rest comes from
  final bool quiet;

  /// whether something that wasn't there before is marked
  final bool marksNew;

  const _Changed({
    required this.was,
    required this.now,
    required this.quiet,
    this.marksNew = true,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final faint = theme.textTheme.bodyMedium?.copyWith(
      color: scheme.onSurfaceVariant,
    );
    final was = this.was;
    final now = this.now;
    if (was == now || (was == null && !marksNew)) {
      return Text(now ?? '', style: quiet ? faint : theme.textTheme.bodyMedium);
    }
    return Semantics(
      label: now == null
          ? l10n.rolloutPullWas(was!)
          : was == null
          ? l10n.rolloutPullIsNew(now)
          : l10n.rolloutPullWasNow(now, was),
      excludeSemantics: true,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        mainAxisAlignment: MainAxisAlignment.center,
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 2.0,
        children: [
          if (was != null)
            Text(
              was,
              overflow: TextOverflow.ellipsis,
              style: faint?.copyWith(decoration: TextDecoration.lineThrough),
            ),
          if (now != null)
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 6.0),
              decoration: BoxDecoration(
                color: scheme.primaryContainer,
                borderRadius: FHRadius.small,
              ),
              child: Text(
                now,
                overflow: TextOverflow.ellipsis,
                style: theme.textTheme.bodyMedium?.copyWith(
                  color: scheme.onPrimaryContainer,
                  fontWeight: FontWeight.w500,
                ),
              ),
            ),
        ],
      ),
    );
  }
}
