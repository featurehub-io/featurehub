import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_notice.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_draft.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_strategies_bloc.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_widgets.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_words.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';

/// What each strategy gives people in each environment, and what to do where something is locked or there already.
class CopyValuesStep extends StatelessWidget {
  final CopyStrategiesBloc bloc;
  final CopyDraft draft;

  const CopyValuesStep({super.key, required this.bloc, required this.draft});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.medium,
      children: [
        Text(l10n.copyValuesIntro),
        if (draft.refilled case final refilled?)
          Row(
            children: [
              Flexible(child: Text(l10n.copyRefilled(refilled.name))),
              TextButton(
                onPressed: () => bloc.change((d) => d.undoFill()),
                child: Text(l10n.copyUndo),
              ),
            ],
          ),
        SideBySide(
          atLeast: 260.0,
          children: [for (final t in draft.targets) _target(context, t)],
        ),
        for (final f in draft.chosen)
          if (draft.data.strategies(f, draft.source!) case final strategies
              when strategies.isNotEmpty)
            _Block(
              key: ValueKey(f.id),
              title: f.name,
              subtitle: f.name == f.key ? null : f.key,
              notes: [
                for (final t in draft.targets) ?_lock(context, t, [f], f.name),
              ],
              rows: [
                for (final s in strategies)
                  _row(context, f, s, title: s.name, showKind: true),
              ],
            ),
        for (final g in draft.createdGroups)
          _Block(
            key: ValueKey(g.id),
            kind: StrategyTooltipKind.group,
            title: g.name,
            subtitle: l10n.copyGroupWhole,
            notes: [
              for (final t in draft.targets) ...[
                if (draft.createsGroupIn(g, t.id))
                  ?_lock(context, t, draft.membersOf(g), g.name),
                if (draft.groupIn(g, t) case final at
                    when at.sameName && at.leftOut != LeftOut.groupLeft)
                  _Clash(
                    id: '${g.name}-${t.name}',
                    text: at.alike
                        ? l10n.copyClashGroupAlike(t.name, g.name)
                        : l10n.copyClashGroup(t.name, g.name),
                    source: draft.source!.name,
                    answer:
                        draft.answerTo(t.id, g.id) ??
                        (at.alike ? ClashAnswer.keep : null),
                    onAnswer: (a) =>
                        bloc.change((d) => d.answer(t.id, g.id, a)),
                  ),
              ],
            ],
            rows: [
              for (final f in draft.membersOf(g))
                _row(
                  context,
                  f,
                  draft.data.groupStrategy(g, f.id!),
                  title: f.name,
                  showKind: false,
                ),
            ],
          ),
      ],
    );
  }

  Widget _target(BuildContext context, CopyEnvironment target) {
    final l10n = AppLocalizations.of(context)!;
    final locked = draft.chosen
        .where((f) => draft.isLockedThere(f, target))
        .toList();
    final still = locked.where((f) => draft.isLocked(f, target)).toList();
    return EnvironmentCard(
      environment: target,
      children: [
        Text(l10n.copyFillWith, style: Theme.of(context).textTheme.labelMedium),
        const SizedBox(height: FHSpace.extraSmall),
        FHTestId(
          'copy-fill-${target.name}',
          child: FHDropdownButton<FillWith>(
            isExpanded: true,
            value: draft.fillOf(target.id),
            items: [
              for (final fill in FillWith.values)
                DropdownMenuItem(
                  value: fill,
                  child: Text(switch (fill) {
                    FillWith.everyoneGets => l10n.copyFillEveryoneGets,
                    FillWith.empty => l10n.copyFillEmpty,
                    FillWith.sameAsSource => l10n.copyFillSame(
                      draft.source!.name,
                    ),
                  }, overflow: TextOverflow.ellipsis),
                ),
            ],
            onChanged: (fill) {
              if (fill != null) bloc.change((d) => d.fill(target.id, fill));
            },
          ),
        ),
        if (locked.isNotEmpty) ...[
          const SizedBox(height: FHSpace.medium),
          LockNote(
            [
              if (still.isNotEmpty)
                target.canUnlock
                    ? l10n.copyLockedCount(still.length)
                    : l10n.copyLockedNoPermission(still.length),
              if (still.length < locked.length)
                l10n.copyUnlockedCount(locked.length - still.length),
            ].join(' '),
            open: still.isEmpty,
          ),
          if (target.canUnlock)
            FHTestId(
              'copy-unlock-all-${target.name}',
              child: TextButton(
                onPressed: () => bloc.change(
                  (d) => d.unlock(target, locked, still.isNotEmpty),
                ),
                child: Text(
                  still.isEmpty
                      ? l10n.copyKeepLocked
                      : l10n.copyUnlockCount(still.length),
                ),
              ),
            ),
        ],
      ],
    );
  }

  /// the lock some features have in an environment, with what unlocks them, or null if none has one
  Widget? _lock(
    BuildContext context,
    CopyEnvironment target,
    List<Feature> features,
    String name,
  ) {
    final l10n = AppLocalizations.of(context)!;
    final locked = features
        .where((f) => draft.isLockedThere(f, target))
        .toList();
    if (locked.isEmpty) return null;
    final still = locked.where((f) => draft.isLocked(f, target)).toList();
    return Wrap(
      spacing: FHSpace.small,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        LockNote(
          still.isEmpty
              ? l10n.copyUnlockedIn(target.name)
              : features.length == 1
              ? l10n.copyLockedIn(target.name)
              : l10n.copySomeLockedIn(
                  still.length,
                  features.length,
                  target.name,
                ),
          open: still.isEmpty,
        ),
        if (target.canUnlock)
          FHTestId(
            'copy-unlock-$name-${target.name}',
            child: TextButton(
              onPressed: () => bloc.change(
                (d) => d.unlock(target, locked, still.isNotEmpty),
              ),
              child: Text(
                still.isEmpty ? l10n.copyUndo : l10n.copyUnlock(target.name),
              ),
            ),
          ),
      ],
    );
  }

  Widget _row(
    BuildContext context,
    Feature feature,
    SourceStrategy strategy, {
    required String title,
    required bool showKind,
  }) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final source = draft.source!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.small,
      children: [
        Wrap(
          spacing: FHSpace.medium,
          runSpacing: FHSpace.extraSmall,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            if (showKind)
              StrategyLine(
                key: ValueKey('values/${feature.id}/${strategy.id}'),
                strategy: strategy,
                feature: feature,
                more: (_) => [
                  Text(
                    l10n.copyEveryoneElse(
                      source.name,
                      valueWords(
                        l10n,
                        feature.valueType,
                        draft.defaultIn(feature, source),
                      ),
                    ),
                  ),
                ],
              )
            else
              Text(title, style: theme.textTheme.titleSmall),
            Text(
              l10n.copyInSource(
                source.name,
                valueAt(
                  l10n,
                  feature.valueType,
                  strategy.value,
                  showKind ? strategy.percentage : null,
                ),
              ),
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.bodySmall,
            ),
          ],
        ),
        SideBySide(
          atLeast: 260.0,
          children: [
            for (final t in draft.targets)
              _Cell(
                key: ValueKey(draft.keyOf(t, feature, strategy)),
                bloc: bloc,
                draft: draft,
                feature: feature,
                strategy: strategy,
                target: t,
              ),
          ],
        ),
      ],
    );
  }
}

/// A feature or feature group, with its strategies or features.
class _Block extends StatelessWidget {
  final StrategyTooltipKind? kind;
  final String title;
  final String? subtitle;
  final List<Widget> notes;
  final List<Widget> rows;

  const _Block({
    super.key,
    this.kind,
    required this.title,
    required this.subtitle,
    required this.notes,
    required this.rows,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Card(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(FHSpace.medium),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if (kind != null) StrategyKindChip(kind!),
            Text(title, style: theme.textTheme.titleMedium),
            if (subtitle != null)
              Text(subtitle!, style: theme.textTheme.bodySmall),
            for (final n in notes)
              Padding(
                padding: const EdgeInsets.only(top: FHSpace.small),
                child: n,
              ),
            for (final r in rows) ...[const Divider(height: 32.0), r],
          ],
        ),
      ),
    );
  }
}

/// Another of the same name is there: whether to keep it, or add this one as well. It is never replaced.
class _Clash extends StatelessWidget {
  final String id;
  final String text;
  final String source;
  final ClashAnswer? answer;
  final ValueChanged<ClashAnswer> onAnswer;

  const _Clash({
    required this.id,
    required this.text,
    required this.source,
    required this.answer,
    required this.onAnswer,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final content = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.small,
      children: [
        Text(text),
        CopyChoice<ClashAnswer>(
          choices: [
            ('copy-keep-$id', ClashAnswer.keep, l10n.copyClashKeep),
            ('copy-add-$id', ClashAnswer.add, l10n.copyClashAdd(source)),
          ],
          value: answer,
          onChanged: onAnswer,
        ),
      ],
    );
    return answer == null ? FHNotice(child: content) : content;
  }
}

/// What one strategy gives in one environment.
class _Cell extends StatelessWidget {
  final CopyStrategiesBloc bloc;
  final CopyDraft draft;
  final Feature feature;
  final SourceStrategy strategy;
  final CopyEnvironment target;

  const _Cell({
    super.key,
    required this.bloc,
    required this.draft,
    required this.feature,
    required this.strategy,
    required this.target,
  });

  bool get _isGroup => strategy.kind == StrategyTooltipKind.group;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final cell = draft.cell(feature, strategy, target);
    final id = '${feature.key}-${strategy.name}-${target.name}';
    final colours = policyColoursOf(context, target.policy);
    return Container(
      padding: const EdgeInsets.all(12.0),
      decoration: BoxDecoration(
        border: Border.all(color: theme.colorScheme.outlineVariant),
        borderRadius: FHRadius.small,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 12.0,
        children: [
          EnvironmentName(
            name: target.name,
            policy: target.policy,
            style: theme.textTheme.labelLarge?.copyWith(
              color: colours?.onContainer == null
                  ? null
                  : theme.colorScheme.onSurface,
            ),
          ),
          if (!_isGroup && draft.clashes(feature, strategy, target))
            if (cell.leftOut != LeftOut.locked &&
                cell.leftOut != LeftOut.skipped)
              _Clash(
                id: id,
                text: l10n.copyClashStrategy(target.name, strategy.name),
                source: draft.source!.name,
                answer: draft.answerFor(feature, strategy, target),
                onAnswer: (a) => bloc.change(
                  (d) => d.answerClash(feature, strategy, target, a),
                ),
              ),
          if (cell.editable) ..._edit(context, cell, id),
          if (!cell.editable && cell.leftOut != LeftOut.clash)
            isLock(cell.leftOut!)
                ? LockNote(leftOutWords(l10n, cell.leftOut!, target.name))
                : Text(
                    leftOutWords(l10n, cell.leftOut!, target.name),
                    style: theme.textTheme.bodySmall,
                  ),
          if (!_isGroup &&
              cell.existing == null &&
              (cell.copied || cell.leftOut == LeftOut.skipped))
            FHTestId(
              'copy-skip-$id',
              child: TextButton(
                onPressed: () =>
                    bloc.change((d) => d.leaveOut(cell.key, cell.copied)),
                child: Text(cell.copied ? l10n.copySkip : l10n.copyUnskip),
              ),
            ),
        ],
      ),
    );
  }

  List<Widget> _edit(BuildContext context, CopyCell cell, String id) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final of = l10n.copyCellOf(feature.name, strategy.name, target.name);
    final problem = cell.problem;
    final percentageProblem =
        problem == CellProblem.notAPercentage || problem == CellProblem.over100;
    return [
      if (cell.type == FeatureValueType.BOOLEAN)
        CopyChoice<bool>(
          choices: [
            ('copy-off-$id', false, l10n.featureOff),
            ('copy-on-$id', true, l10n.featureOn),
          ],
          value: cell.value == true,
          onChanged: (on) => bloc.change((d) => d.setValue(cell.key, on)),
        )
      else
        FHTestId(
          'copy-value-$id',
          child: _DraftField(
            text: cell.valueText,
            hint: valueWords(l10n, cell.type, cell.value),
            label: l10n.copyValue,
            semantics: l10n.copyValueFor(of),
            error: problem != null && !percentageProblem
                ? problemWords(l10n, problem)
                : null,
            lines: cell.type == FeatureValueType.NUMBER ? 1 : 5,
            onChanged: (text) => bloc.change((d) => d.setValue(cell.key, text)),
          ),
        ),
      if (cell.hasPercentage)
        FHTestId(
          'copy-percentage-$id',
          child: _DraftField(
            text: cell.percentageText,
            label: l10n.rolloutPercentage,
            semantics: l10n.copyPercentageFor(of),
            error: percentageProblem ? problemWords(l10n, problem!) : null,
            suffix: '%',
            onChanged: (text) =>
                bloc.change((d) => d.setPercentage(cell.key, text)),
          ),
        ),
      if (problem == null)
        Text(
          noteOn(l10n, cell, target.name),
          style: theme.textTheme.bodySmall?.copyWith(
            fontWeight: cell.changesWhatPeopleSee ? FontWeight.bold : null,
          ),
        ),
    ];
  }
}

/// A field that shows what the draft has, which changes other than by typing when everything is filled in again.
class _DraftField extends StatefulWidget {
  final String text;
  final String label;
  final String semantics;

  /// shown while there is no text
  final String? hint;
  final String? error;
  final String? suffix;
  final int lines;
  final ValueChanged<String> onChanged;

  const _DraftField({
    required this.text,
    required this.label,
    required this.semantics,
    required this.onChanged,
    this.hint,
    this.error,
    this.suffix,
    this.lines = 1,
  });

  @override
  State<_DraftField> createState() => _DraftFieldState();
}

class _DraftFieldState extends State<_DraftField> {
  late final _text = TextEditingController(text: widget.text);

  @override
  void didUpdateWidget(_DraftField old) {
    super.didUpdateWidget(old);
    if (widget.text != _text.text) _text.text = widget.text;
  }

  @override
  void dispose() {
    _text.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => TextField(
    controller: _text,
    minLines: 1,
    maxLines: widget.lines,
    decoration: InputDecoration(
      isDense: true,
      label: Text(widget.label, semanticsLabel: widget.semantics),
      floatingLabelBehavior: FloatingLabelBehavior.always,
      hintText: widget.hint,
      errorText: widget.error,
      errorMaxLines: 3,
      suffixText: widget.suffix,
    ),
    onChanged: widget.onChanged,
  );
}
