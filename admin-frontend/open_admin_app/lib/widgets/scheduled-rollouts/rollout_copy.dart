import 'dart:async';

import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_notice.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_widgets.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_words.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_match.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_table.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

/// a copy needs a name no longer than this
const longestRolloutName = 120;

/// When the first point of a copy is, unless they say otherwise: when the original's is, if that is still to come.
DateTime firstOfCopy(DateTime? original, DateTime now) =>
    original != null &&
        // it has to be at least a minute off to be enabled
        !original.isBefore(now.add(const Duration(minutes: 2)))
    ? original
    : nextStart(now);

enum _Step { match, review }

/// Copies a scheduled rollout to an environment: what its strategies are there, if that has to be asked, and then a
/// look at what the copy will do before it is made.
class RolloutCopyScreen extends StatefulWidget {
  final ScheduledRolloutsBloc bloc;
  final RolloutCopying copying;
  final DateTime Function() now;

  const RolloutCopyScreen({
    super.key,
    required this.bloc,
    required this.copying,
    this.now = DateTime.now,
  });

  @override
  State<RolloutCopyScreen> createState() => _RolloutCopyScreenState();
}

class _RolloutCopyScreenState extends State<RolloutCopyScreen> {
  late String _to = widget.copying.toEnvironmentId;
  ScheduledRolloutCopyPreview? _preview;
  Object? _failed;
  int _loads = 0;

  /// what each target is there, by its id. Null is to leave it out
  final _matches = <String, String?>{};
  _Step _step = _Step.match;

  final _name = TextEditingController();
  final _first = TextEditingController();
  bool _named = false;
  bool _timed = false;
  bool _creating = false;
  bool _changed = false;
  List<String> _errors = const [];

  /// the original, as it was when last looked at
  late ScheduledRollout _source = widget.copying.source;

  bool get _sameEnvironment => _to == _source.environmentId;

  Environment? _environment(String id) =>
      widget.bloc.environments.firstWhereOrNull((e) => e.id == id);

  String get _toName => _environment(_to)?.name ?? '';
  String get _fromName => _environment(_source.environmentId)?.name ?? '';

  /// each target with the feature it is of
  Iterable<(ScheduledRolloutCopyFeatureValue, ScheduledRolloutCopyTarget)>
  get _targets => [
    for (final f
        in _preview?.featureValues ??
            const <ScheduledRolloutCopyFeatureValue>[])
      for (final t in f.targets) (f, t),
  ];

  bool _isAnswered(ScheduledRolloutCopyTarget t) =>
      _matches.containsKey(t.targetId);

  int get _toChoose =>
      _targets.where((t) => t.$2.needsMatch && !_isAnswered(t.$2)).length;

  bool get _asks => _targets.any((t) => t.$2.needsMatch);

  /// The other one that is matched to the same thing as [target], if there is one: only one of them can be.
  ScheduledRolloutCopyTarget? _clashOf(
    ScheduledRolloutCopyFeatureValue f,
    ScheduledRolloutCopyTarget target,
  ) {
    final ref = _matches[target.targetId];
    if (ref == null) return null;
    return f.targets.firstWhereOrNull(
      (t) =>
          t.needsMatch &&
          t.targetId != target.targetId &&
          t.type == target.type &&
          _matches[t.targetId] == ref,
    );
  }

  /// whether every strategy has been matched or left out, and no two are matched to the same one
  bool get _isMatched =>
      _toChoose == 0 && _targets.every((t) => _clashOf(t.$1, t.$2) == null);

  bool _isKept(ScheduledRolloutCopyTarget t) =>
      t.leftOut == null && (!t.needsMatch || _matches[t.targetId] != null);

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _suggest();
  }

  @override
  void dispose() {
    _name.dispose();
    _first.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    // a slower answer about another environment must not replace this one's
    final load = ++_loads;
    setState(() {
      _preview = null;
      _failed = null;
    });
    try {
      final preview = await widget.bloc.previewCopy(_source, _to);
      // after the preview, so that copying is refused if it changed between the two
      final source = await widget.bloc.reread(_source);
      if (!mounted || load != _loads) return;
      setState(() {
        _source = source;
        _preview = preview;
        // only what they chose that can still be chosen
        final targets = {for (final (_, t) in _targets) t.targetId: t};
        _matches.removeWhere(
          (id, ref) =>
              targets[id]?.needsMatch != true ||
              (ref != null &&
                  !targets[id]!.candidates.any((c) => c.strategyRef == ref)),
        );
        if (!_asks) _step = _Step.review;
        if (!_isMatched) _step = _Step.match;
        _suggest();
      });
    } catch (e) {
      if (mounted && load == _loads) setState(() => _failed = e);
    }
  }

  void _copyTo(String id) {
    if (id == _to || _creating) return;
    _to = id;
    _matches.clear();
    _errors = const [];
    _changed = false;
    _load();
  }

  DateTime? get _firstPoint => [
    for (final (_, t) in _targets)
      if (_isKept(t))
        for (final s in t.steps) s.at,
  ].minOrNull;

  /// what the name and first time start as, until they are typed over
  void _suggest() {
    if (!_named) {
      final name = _sameEnvironment
          ? AppLocalizations.of(context)!.rolloutCopyName(_source.name)
          : _source.name;
      _name.text = name.length > longestRolloutName
          ? name.substring(0, longestRolloutName)
          : name;
    }
    if (!_timed) {
      _first.text = pointText(firstOfCopy(_firstPoint, widget.now()));
    }
  }

  void _choose(ScheduledRolloutCopyTarget t, String? ref) => setState(() {
    _matches[t.targetId] = ref;
    _errors = const [];
    _suggest();
  });

  void _chooseSame() => setState(() {
    for (final (_, t) in _targets) {
      if (_sameThing(t) case final same?) {
        _matches.putIfAbsent(t.targetId, () => same.strategyRef);
      }
    }
    _suggest();
  });

  /// the one with both its name and its rules, if there is only one
  static ScheduledRolloutMatchCandidate? _sameThing(
    ScheduledRolloutCopyTarget t,
  ) => t.needsMatch
      ? t.candidates.where((c) => c.sameName && c.sameRules).singleOrNull
      : null;

  Future<void> _create(DateTime first) async {
    if (_creating) return;
    setState(() {
      _creating = true;
      _changed = false;
      _errors = const [];
    });
    try {
      await widget.bloc.createCopy(
        _source,
        CopyScheduledRollout(
          environmentId: _to,
          revision: _preview!.revision,
          name: _name.text.trim(),
          description: _source.description,
          firstPointAt: first.toUtc(),
          matches: [
            for (final MapEntry(:key, :value) in _matches.entries)
              ScheduledRolloutMatch(targetId: key, strategyRef: value),
          ],
        ),
      );
    } catch (e) {
      if (!mounted) return;
      final reasons = refusalReasons(e);
      // what they would be copying isn't what they were shown
      final changed = reasons.any(
        (r) => r.code == ScheduledRolloutRefusalCode.VERSION,
      );
      setState(() {
        _changed = changed;
        _errors = changed
            ? const []
            : reasons.isEmpty
            ? [AppLocalizations.of(context)!.rolloutActionFailed]
            : [for (final r in reasons) r.message];
      });
      if (changed) _load();
    } finally {
      if (mounted) setState(() => _creating = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.medium,
      children: [
        _environments(l10n),
        if (_failed != null)
          FHLoadingError(error: _failed, onRetry: _load)
        else if (_preview == null)
          const FHLoadingIndicator()
        else ...[
          if (_changed)
            FHNotice(
              title: l10n.rolloutCopyChanged,
              child: Text(l10n.rolloutCopyChangedHelp),
            ),
          if (_asks) _steps(l10n),
          if (_step == _Step.match) ..._matching(l10n) else ..._review(l10n),
        ],
      ],
    );
  }

  Widget _environments(AppLocalizations l10n) {
    final theme = Theme.of(context);
    final from = _environment(_source.environmentId);
    final original = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.extraSmall,
      children: [
        Text(l10n.rolloutCopy, style: theme.textTheme.titleSmall),
        Text(_source.name),
        EnvironmentName(name: _fromName, policy: from?.policy),
        Text(policyText(l10n, from?.policy), style: theme.textTheme.bodySmall),
      ],
    );
    final to = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.small,
      children: [
        Text(l10n.copyTo, style: theme.textTheme.titleSmall),
        RolloutChoices<String>(
          label: l10n.copyTo,
          atLeast: 200.0,
          value: _to,
          onChanged: _creating ? null : _copyTo,
          choices: [
            for (final e in widget.bloc.environments)
              RolloutChoice(
                id: 'rollout-copy-to-${e.name}',
                value: e.id,
                title: EnvironmentName(name: e.name, policy: e.policy),
                subtitle: e.id == _source.environmentId
                    ? l10n.rolloutCopySecond
                    : policyText(l10n, e.policy),
              ),
          ],
        ),
      ],
    );
    return Card(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(FHSpace.medium),
        child: LayoutBuilder(
          builder: (context, size) => size.maxWidth < FHWindow.medium
              ? Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: FHSpace.medium,
                  children: [original, to],
                )
              : Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: FHSpace.large,
                  children: [
                    Expanded(child: original),
                    Expanded(flex: 3, child: to),
                  ],
                ),
        ),
      ),
    );
  }

  Widget _steps(AppLocalizations l10n) {
    final scheme = Theme.of(context).colorScheme;
    return Wrap(
      children: [
        for (final step in _Step.values)
          DecoratedBox(
            decoration: BoxDecoration(
              border: Border(
                bottom: BorderSide(
                  width: 3.0,
                  color: step == _step ? scheme.primary : scheme.outlineVariant,
                ),
              ),
            ),
            child: Semantics(
              selected: step == _step,
              child: FHTestId(
                'rollout-copy-step-${step.name}',
                child: TextButton(
                  onPressed: _creating || (step == _Step.review && !_isMatched)
                      ? null
                      : () => setState(() => _step = step),
                  child: Text(switch (step) {
                    _Step.match when _toChoose > 0 => l10n.copyStepNote(
                      l10n.rolloutCopyMatch,
                      l10n.rolloutCopyToChoose(_toChoose),
                    ),
                    _Step.match => l10n.rolloutCopyMatch,
                    _Step.review => l10n.rolloutCopyReview,
                  }),
                ),
              ),
            ),
          ),
      ],
    );
  }

  List<Widget> _matching(AppLocalizations l10n) {
    final same = _targets.where((t) => _sameThing(t.$2) != null);
    final alreadyMatched = _targets
        .where((t) => !t.$2.needsMatch && t.$2.leftOut == null)
        .length;
    return [
      Wrap(
        spacing: FHSpace.medium,
        runSpacing: FHSpace.small,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          Text(l10n.rolloutCopyMatchHelp(_toName)),
          if (same.isNotEmpty)
            FHTestId(
              'rollout-copy-use-same',
              child: OutlinedButton.icon(
                icon: const Icon(Icons.check),
                label: Text(l10n.rolloutCopyUseSame),
                onPressed: same.every((t) => _isAnswered(t.$2))
                    ? null
                    : _chooseSame,
              ),
            ),
        ],
      ),
      for (final (f, t) in _targets)
        if (t.needsMatch)
          RolloutMatchCard(
            key: ValueKey(t.targetId),
            feature: f.featureName,
            featureKey: f.featureKey,
            target: t,
            from: _fromName,
            to: _toName,
            leaveOutHelp: l10n.rolloutCopyLeaveOutHelp,
            answered: _isAnswered(t),
            answer: _matches[t.targetId],
            problem: switch (_clashOf(f, t)) {
              null => null,
              final other => l10n.rolloutPullChosenTwice(
                other.strategyName ?? '',
              ),
            },
            onAnswer: (ref) => _choose(t, ref),
          ),
      if (alreadyMatched > 0)
        FHNotice(
          kind: FHNoticeKind.info,
          title: l10n.rolloutCopyMatched,
          child: Text(l10n.rolloutCopyMatchedHelp(alreadyMatched)),
        ),
      Wrap(
        spacing: FHSpace.medium,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          _cancel(l10n),
          FHTestId(
            'rollout-copy-next',
            child: FilledButton(
              onPressed: _isMatched
                  ? () => setState(() => _step = _Step.review)
                  : null,
              child: Text(l10n.next),
            ),
          ),
          if (_toChoose > 0) Text(l10n.rolloutCopyNeedsChoices(_toChoose)),
        ],
      ),
    ];
  }

  Widget _cancel(AppLocalizations l10n) => FHFlatButtonTransparent(
    title: l10n.cancel,
    keepCase: true,
    onPressed: widget.bloc.close,
  );

  List<Widget> _review(AppLocalizations l10n) {
    final theme = Theme.of(context);
    final to = _environment(_to);
    final kept = _targets.where((t) => _isKept(t.$2)).toList();
    final leftOut = _targets.where((t) => !_isKept(t.$2)).toList();
    final first = pointFromText(_first.text);
    final hasName = _name.text.trim().isNotEmpty;
    return [
      Card(
        margin: EdgeInsets.zero,
        clipBehavior: Clip.antiAlias,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            PolicyBand(name: _toName, policy: to?.policy),
            Padding(
              padding: const EdgeInsets.all(FHSpace.medium),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: FHSpace.medium,
                children: [
                  Wrap(
                    spacing: FHSpace.medium,
                    runSpacing: FHSpace.medium,
                    children: [
                      SizedBox(
                        width: 360.0,
                        child: FHTestId(
                          'rollout-copy-name',
                          child: TextField(
                            controller: _name,
                            maxLength: longestRolloutName,
                            decoration: InputDecoration(
                              labelText: l10n.rolloutName,
                              errorText: hasName ? null : l10n.rolloutNeedsName,
                            ),
                            onChanged: (_) => setState(() => _named = true),
                          ),
                        ),
                      ),
                      SizedBox(
                        width: 360.0,
                        child: FHTestId(
                          'rollout-copy-first',
                          child: TextField(
                            controller: _first,
                            decoration: InputDecoration(
                              labelText: l10n.rolloutCopyFirst,
                              helperText: l10n.rolloutCopyFirstHelp,
                              helperMaxLines: 3,
                              errorText: first == null
                                  ? l10n.rolloutTimeInvalid
                                  : null,
                              errorMaxLines: 3,
                            ),
                            onChanged: (_) => setState(() => _timed = true),
                          ),
                        ),
                      ),
                    ],
                  ),
                  if (kept.isNotEmpty) _grid(l10n, kept, first),
                ],
              ),
            ),
          ],
        ),
      ),
      if (leftOut.isNotEmpty)
        FHNotice(
          title: kept.isEmpty
              ? l10n.rolloutCopyNothing(_toName)
              : l10n.rolloutCopyLeftOutCount(leftOut.length),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            spacing: FHSpace.extraSmall,
            children: [
              for (final (f, t) in leftOut)
                Text(
                  whyLeftOut(
                    l10n,
                    feature: f.featureName,
                    type: t.type,
                    name: t.strategyName,
                    leftOut: t.leftOut,
                    to: _toName,
                    sameEnvironment: _sameEnvironment,
                  ),
                ),
            ],
          ),
        ),
      if (kept.isNotEmpty) _next(l10n, theme, kept),
      for (final e in _errors)
        Text(e, style: TextStyle(color: theme.colorScheme.error)),
      Wrap(
        spacing: FHSpace.medium,
        children: [
          if (_asks)
            FHTestId(
              'rollout-copy-back',
              child: OutlinedButton(
                onPressed: _creating
                    ? null
                    : () => setState(() => _step = _Step.match),
                child: Text(l10n.copyBack),
              ),
            )
          else
            _cancel(l10n),
          FHTestId(
            'rollout-copy-create',
            child: FilledButton(
              onPressed: _creating || kept.isEmpty || first == null || !hasName
                  ? null
                  : () => _create(first),
              child: Text(l10n.rolloutCopyCreate),
            ),
          ),
        ],
      ),
    ];
  }

  /// what it is called there
  String? _nameThere(ScheduledRolloutCopyTarget t) => t.needsMatch
      ? t.candidates
            .firstWhereOrNull((c) => c.strategyRef == _matches[t.targetId])
            ?.name
      : t.strategyName;

  Widget _grid(
    AppLocalizations l10n,
    List<(ScheduledRolloutCopyFeatureValue, ScheduledRolloutCopyTarget)> kept,
    DateTime? first,
  ) {
    final start = _firstPoint!;
    final move = first == null ? Duration.zero : first.difference(start);
    final points = {
      for (final (_, t) in kept)
        for (final s in t.steps) s.at.toUtc(),
    }.sorted((a, b) => a.compareTo(b));
    return RolloutGrid(
      points: [for (final p in points) Text(pointText(p.add(move)))],
      rows: [
        for (final (f, t) in kept)
          (
            RolloutWhat(
              feature: f.featureName,
              type: t.type,
              name: _nameThere(t),
            ),
            [
              for (final p in points)
                switch (t.steps.firstWhereOrNull(
                  (s) => s.at.isAtSameMomentAs(p),
                )) {
                  null => const SizedBox(),
                  final s => Text(changeWords(l10n, s)),
                },
            ],
          ),
      ],
    );
  }

  Widget _next(
    AppLocalizations l10n,
    ThemeData theme,
    List<(ScheduledRolloutCopyFeatureValue, ScheduledRolloutCopyTarget)> kept,
  ) {
    // it already says that it unlocks these, and so will a copy beside it
    final unlocks = {
      if (_sameEnvironment)
        for (final f in _source.featureValues)
          if (f.unlock) f.featureId,
    };
    final locked = {
      for (final (f, _) in kept)
        if (f.locked && !unlocks.contains(f.featureId)) f.featureName,
    }.toList();
    final editors = [for (final e in _preview!.editors) e.name];
    Widget line(IconData icon, String text) => Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: 12.0,
      children: [
        Icon(icon, size: 20.0, color: theme.colorScheme.onSurfaceVariant),
        Expanded(child: Text(text)),
      ],
    );
    return RolloutPanel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 12.0,
        children: [
          Text(l10n.rolloutCopyNext, style: theme.textTheme.titleMedium),
          line(
            Icons.edit_outlined,
            [
              l10n.rolloutCopyIsDraft,
              if (editors.isNotEmpty)
                l10n.rolloutCopyEditors(listed(l10n, editors)),
            ].join(' '),
          ),
          line(Icons.link, l10n.rolloutCopyStaysLinked(_fromName)),
          if (locked.isNotEmpty)
            line(
              Icons.lock_outline,
              l10n.rolloutCopyLocked(
                locked.length,
                listed(l10n, locked),
                _toName,
              ),
            ),
        ],
      ),
    );
  }
}

/// What a scheduled rollout was copied from, if it still knows.
class RolloutCopiedFrom extends StatelessWidget {
  final ScheduledRollout rollout;

  const RolloutCopiedFrom(this.rollout, {super.key});

  @override
  Widget build(BuildContext context) {
    final from = rollout.upstream;
    if (from == null) return const SizedBox();
    final l10n = AppLocalizations.of(context)!;
    final scheme = Theme.of(context).colorScheme;
    return RolloutTag(
      icon: Icons.link,
      text: switch (from.environmentName) {
        null => l10n.rolloutCopiedFromElsewhere,
        _ when from.environmentId == rollout.environmentId =>
          l10n.rolloutCopiedFrom(from.name ?? ''),
        final name => l10n.rolloutCopiedFrom(name),
      },
      background: scheme.surfaceContainerHighest,
      foreground: scheme.onSurfaceVariant,
    );
  }
}

/// Chooses a scheduled rollout from another environment, to copy to the one being looked at.
class RolloutPickDialog extends StatefulWidget {
  final ScheduledRolloutsBloc bloc;

  const RolloutPickDialog({super.key, required this.bloc});

  @override
  State<RolloutPickDialog> createState() => _RolloutPickDialogState();
}

class _RolloutPickDialogState extends State<RolloutPickDialog> {
  /// any more are found by typing
  static const _most = 20;

  List<ScheduledRollout>? _found;
  Object? _failed;
  String _text = '';
  ScheduledRollout? _chosen;
  late final String _to = widget.bloc.environmentId!;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() => _failed = null);
    try {
      final found = await widget.bloc.inOtherEnvironments();
      if (mounted) setState(() => _found = found);
    } catch (e) {
      if (mounted) setState(() => _failed = e);
    }
  }

  void _copy(ScheduledRollout chosen) {
    final client = widget.bloc.mrClient;
    client.removeOverlay();
    widget.bloc
        .copy(chosen, to: _to)
        .catchError((Object e, StackTrace s) => client.dialogError(e, s));
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final environments = {for (final e in widget.bloc.environments) e.id: e};
    final to = environments[_to]?.name ?? '';
    final text = _text.trim().toLowerCase();
    final matching = [
      for (final r in _found ?? const <ScheduledRollout>[])
        if (r.name.toLowerCase().contains(text) ||
            r.featureValues.any(
              (f) => f.featureKey.toLowerCase().contains(text),
            ))
          r,
    ];
    final chosen = matching.contains(_chosen) ? _chosen : null;
    return FHAlertDialog(
      title: Text(l10n.rolloutCopyPickTitle(to)),
      actions: [
        FHFlatButtonTransparent(
          title: l10n.cancel,
          keepCase: true,
          onPressed: widget.bloc.mrClient.removeOverlay,
        ),
        FHTestId(
          'rollout-pick-ok',
          child: FilledButton(
            onPressed: chosen == null ? null : () => _copy(chosen),
            child: Text(l10n.rolloutCopyContinue),
          ),
        ),
      ],
      content: SizedBox(
        width: 520.0,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: 12.0,
          children: [
            Text(l10n.rolloutCopyPickHelp(to)),
            if (_failed != null)
              FHLoadingError(error: _failed, onRetry: _load)
            else if (_found == null)
              const FHLoadingIndicator()
            else if (_found!.isEmpty)
              Text(l10n.rolloutCopyPickNone)
            else ...[
              FHTestId(
                'rollout-pick-find',
                child: TextField(
                  autofocus: true,
                  decoration: InputDecoration(
                    labelText: l10n.rolloutCopyPickFind,
                    helperText: l10n.rolloutCopyPickFindHelp,
                    helperMaxLines: 2,
                  ),
                  onChanged: (v) => setState(() => _text = v),
                ),
              ),
              if (matching.isEmpty) Text(l10n.rolloutCopyPickNoMatch),
              RolloutChoices<String>(
                label: l10n.rolloutCopyPickFind,
                value: chosen?.id,
                onChanged: (id) => setState(
                  () => _chosen = matching.firstWhere((r) => r.id == id),
                ),
                choices: [
                  for (final r in matching.take(_most))
                    RolloutChoice(
                      id: 'rollout-pick-${r.name}',
                      value: r.id,
                      title: Wrap(
                        spacing: FHSpace.small,
                        children: [
                          Text(r.name),
                          EnvironmentName(
                            name: environments[r.environmentId]?.name ?? '',
                            policy: environments[r.environmentId]?.policy,
                          ),
                        ],
                      ),
                      subtitle: [
                        r.featureValues.map((f) => f.featureKey).join(', '),
                        [
                          rolloutStatusText(l10n, r),
                          if (r.owner?.name case final owner?)
                            l10n.rolloutOwnedBy(owner),
                        ].join(' · '),
                      ].join('\n'),
                    ),
                ],
              ),
              if (matching.length > _most)
                Text(l10n.rolloutCopyPickMore(matching.length - _most)),
            ],
          ],
        ),
      ),
    );
  }
}
