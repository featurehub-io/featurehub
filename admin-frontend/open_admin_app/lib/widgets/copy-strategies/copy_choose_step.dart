import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/access_tokens/labelled_checkbox.dart';
import 'package:open_admin_app/widgets/common/fh_notice.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_draft.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_search.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_strategies_bloc.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_widgets.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_words.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';

/// how many chosen features are listed at first, and with each "Show more"
const _pageOfFeatures = 50;

/// What has been chosen to copy, under a search that adds to it. An application can have hundreds of features, so only
/// those chosen are on the page.
class CopyChooseStep extends StatefulWidget {
  final CopyStrategiesBloc bloc;
  final CopyDraft draft;

  const CopyChooseStep({super.key, required this.bloc, required this.draft});

  @override
  State<CopyChooseStep> createState() => _CopyChooseStepState();
}

class _CopyChooseStepState extends State<CopyChooseStep> {
  int _shown = _pageOfFeatures;

  CopyDraft get draft => widget.draft;

  void _choose(Iterable<Feature> features, bool choose) =>
      widget.bloc.change((d) => d.choose(features.map((f) => f.id!), choose));

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final chosen = draft.chosen;
    final groups = draft.touchedGroups;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        CopySearch(draft: draft, onChoose: _choose),
        const SizedBox(height: FHSpace.large),
        Wrap(
          spacing: FHSpace.medium,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Text(
              l10n.copyChosen(chosen.length),
              style: theme.textTheme.titleMedium,
            ),
            if (chosen.length > 1)
              FHTestId(
                'copy-clear',
                child: TextButton(
                  onPressed: () => _choose(chosen, false),
                  child: Text(l10n.copyRemoveAll),
                ),
              ),
          ],
        ),
        const SizedBox(height: FHSpace.small),
        if (chosen.isEmpty)
          Text(
            draft.data.features.any(draft.canChoose)
                ? l10n.copyChosenHelp
                : l10n.copyNoStrategies(draft.source?.name ?? ''),
          ),
        // first, as one can be in the way of going on
        if (groups.isNotEmpty)
          SideBySide(
            atLeast: 340.0,
            children: [for (final g in groups) _groupChoice(context, g)],
          ),
        for (final f in chosen.take(_shown)) _feature(context, f),
        if (chosen.length > _shown)
          TextButton(
            onPressed: () => setState(() => _shown += _pageOfFeatures),
            child: Text(l10n.copyShowMore(chosen.length - _shown)),
          ),
      ],
    );
  }

  Widget _feature(BuildContext context, Feature feature) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    return Container(
      key: ValueKey(feature.id),
      width: double.infinity,
      padding: const EdgeInsets.symmetric(vertical: FHSpace.small),
      decoration: BoxDecoration(
        border: Border(
          bottom: BorderSide(color: theme.colorScheme.outlineVariant),
        ),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(feature.name, style: theme.textTheme.bodyLarge),
                if (feature.name != feature.key)
                  Text(feature.key, style: theme.textTheme.bodySmall),
                for (final s in draft.toCopy(feature))
                  StrategyLine(
                    key: ValueKey('${feature.id}/${s.id}'),
                    strategy: s,
                    feature: feature,
                    more: (context) => _there(context, feature, s),
                  ),
              ],
            ),
          ),
          FHTestId(
            'copy-remove-${feature.key}',
            child: IconButton(
              icon: const Icon(Icons.close, size: 18.0),
              tooltip: l10n.copyRemove(feature.name),
              onPressed: () => _choose([feature], false),
            ),
          ),
        ],
      ),
    );
  }

  /// what everyone else gets, and what the environments being copied to have now
  List<Widget> _there(
    BuildContext context,
    Feature feature,
    SourceStrategy strategy,
  ) {
    final l10n = AppLocalizations.of(context)!;
    final source = draft.source!;
    final type = feature.valueType;
    return [
      Text(
        l10n.copyEveryoneElse(
          source.name,
          valueWords(l10n, type, draft.defaultIn(feature, source)),
        ),
      ),
      for (final t in draft.targets) ...[
        if (strategy.kind != StrategyTooltipKind.group)
          Text(switch (draft.cell(feature, strategy, t).existing) {
            final had? => l10n.copyThereAlready(
              t.name,
              valueAt(l10n, type, had.value, had.percentage),
            ),
            null when draft.clashes(feature, strategy, t) =>
              l10n.copyThereDifferent(t.name),
            null => l10n.copyNotThere(t.name),
          }),
        if (draft.isLockedThere(feature, t))
          LockNote(l10n.copyLockedIn(t.name)),
      ],
    ];
  }

  Widget _groupChoice(BuildContext context, FeatureGroup group) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final missing = draft.missingFrom(group);
    final creates = draft.createsGroup(group);
    final bloc = widget.bloc;
    final locked = draft.targets
        .where(
          (t) =>
              draft.createsGroupIn(group, t.id) &&
              draft.membersOf(group).any((f) => draft.isLocked(f, t)),
        )
        .map((t) => t.name)
        .toList();
    final content = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.small,
      children: [
        const StrategyKindChip(StrategyTooltipKind.group),
        Text(group.name, style: theme.textTheme.titleSmall),
        if (missing.isNotEmpty) ...[
          Text(
            l10n.copyGroupIncomplete(
              listed(l10n, missing.map((f) => f.name).toList()),
            ),
          ),
          FHTestId(
            'copy-group-complete-${group.name}',
            child: OutlinedButton(
              onPressed: () => _choose(missing, true),
              child: Text(l10n.copyGroupAddRest(missing.length)),
            ),
          ),
        ] else ...[
          Text(l10n.copyGroupAsk),
          CopyChoice<bool>(
            choices: [
              ('copy-group-create-${group.name}', true, l10n.copyGroupCreate),
              ('copy-group-leave-${group.name}', false, l10n.copyGroupLeave),
            ],
            value: creates,
            onChanged: (create) =>
                bloc.change((d) => d.createGroup(group, create)),
          ),
          if (creates == true) ...[
            for (final t in draft.targets)
              LabelledCheckbox(
                testId: 'copy-group-${group.name}-in-${t.name}',
                label: l10n.copyGroupIn(t.name),
                value: draft.createsGroupIn(group, t.id),
                onChanged: (on) =>
                    bloc.change((d) => d.createGroupIn(group, t.id, on)),
              ),
            if (locked.isNotEmpty)
              LockNote(l10n.copyGroupLockedIn(listed(l10n, locked))),
          ],
        ],
      ],
    );
    return missing.isEmpty && creates == null
        ? FHNotice(child: content)
        : Material(
            color: theme.colorScheme.surfaceContainerHighest,
            borderRadius: FHRadius.small,
            child: Container(
              width: double.infinity,
              padding: const EdgeInsets.all(12.0),
              child: content,
            ),
          );
  }
}
