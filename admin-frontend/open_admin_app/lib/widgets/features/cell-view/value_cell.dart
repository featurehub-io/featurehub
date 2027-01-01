import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';

import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_summary.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/cell-view/value_not_set_container.dart';
import 'package:open_admin_app/widgets/features/feature_value_link.dart';
import 'package:open_admin_app/widgets/features/feature_value_pill.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/feature_rollout_badge.dart';

/// A feature's value in one environment, in the features table.
class ValueCellHolder extends StatelessWidget {
  final FeatureValue? fv;
  final EnvironmentFeatureValues efv;
  final Feature feature;
  final ApplicationFeatureValues afv;

  /// lists its strategies without being asked to
  final bool comfortable;

  const ValueCellHolder({
    super.key,
    this.fv,
    required this.efv,
    required this.feature,
    required this.afv,
    this.comfortable = false,
  });

  @override
  Widget build(BuildContext context) {
    final value = fv;
    if (efv.roles.isEmpty) {
      return value?.id == null ? const _NoAccess() : const SizedBox.shrink();
    }
    // every feature has a value in every environment: if one is still missing, the cell shows it as not set rather
    // than offering to edit a value that doesn't exist
    if (value == null) return const NotSetContainer();
    return _ValueContainer(
      feature: feature,
      fv: value,
      efv: efv,
      afv: afv,
      comfortable: comfortable,
    );
  }
}

class _NoAccess extends StatelessWidget {
  const _NoAccess();

  @override
  Widget build(BuildContext context) {
    final muted = FeaturesPalette.of(context).muted;
    return Align(
      alignment: Alignment.topLeft,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(14, 16, 14, 12),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(Icons.block, size: 14, color: muted),
            const SizedBox(width: 6),
            Flexible(
              child: Text(
                AppLocalizations.of(context)!.noAccess,
                style: Theme.of(context).textTheme.bodySmall?.copyWith(color: muted),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _ValueContainer extends StatefulWidget {
  final Feature feature;
  final FeatureValue fv;
  final EnvironmentFeatureValues efv;
  final ApplicationFeatureValues afv;
  final bool comfortable;

  const _ValueContainer({
    required this.feature,
    required this.fv,
    required this.efv,
    required this.afv,
    required this.comfortable,
  });

  @override
  State<_ValueContainer> createState() => _ValueContainerState();
}

class _ValueContainerState extends State<_ValueContainer> {
  bool _expanded = false;

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<PerApplicationFeaturesBloc>(context);
    final fv = widget.fv;
    final feature = widget.feature;
    // Archived features are read-only; restore them before editing values.
    final open = feature.whenArchived != null
        ? null
        : () => openFeatureValue(
            applicationId: widget.afv.applicationId,
            key: feature.key,
            environmentId: widget.efv.environmentId,
          );

    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 10),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          // in the order they are checked, as on the page that edits the value: the default is for whoever is left
          if (fv.featureGroupStrategies?.isNotEmpty == true)
            // group details load after the table is shown, so only this part of the cell rebuilds when they arrive
            StreamBuilder<GroupStrategyDetails>(
              stream: bloc.groupStrategiesStream,
              initialData: bloc.groupStrategies,
              builder: (context, snapshot) => _strategies(
                bloc,
                snapshot.data ?? const GroupStrategyDetails(),
                open,
              ),
            )
          else
            _strategies(bloc, const GroupStrategyDetails(), open),
          FHTestId(
            'feature-value-${feature.key}-${widget.efv.environmentName}',
            child: _DefaultValue(feature: feature, fv: fv, onTap: open),
          ),
          if (fv.id case final id?)
            // loaded after the table is shown, as the groups' details are
            StreamBuilder<Map<String, ScheduledRollout>>(
              stream: bloc.rolloutsStream,
              initialData: bloc.rollouts,
              builder: (context, snapshot) {
                final rollout = snapshot.data?[id];
                return rollout == null
                    ? const SizedBox.shrink()
                    : Padding(
                        padding: const EdgeInsets.fromLTRB(6, 4, 6, 0),
                        child: FeatureRolloutBadge(
                          rollout: rollout,
                          featureValueId: id,
                        ),
                      );
              },
            ),
        ],
      ),
    );
  }

  Widget _strategies(
    PerApplicationFeaturesBloc bloc,
    GroupStrategyDetails groupDetails,
    VoidCallback? open,
  ) {
    final strategies = _strategiesShown(bloc, groupDetails, widget.fv);
    if (strategies.isEmpty) return const SizedBox.shrink();
    return Padding(
      padding: const EdgeInsets.fromLTRB(6, 5, 6, 4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (!widget.comfortable)
            StrategySummary(
              strategies: strategies,
              expanded: _expanded,
              onTap: () => setState(() => _expanded = !_expanded),
            ),
          if (!widget.comfortable && _expanded) const SizedBox(height: 6),
          if (widget.comfortable || _expanded)
            // opens the value as well, though only for the mouse: the value below it is the button
            InkWell(
              excludeFromSemantics: true,
              canRequestFocus: false,
              onTap: open,
              child: StrategyList(
                type: widget.feature.valueType,
                strategies: strategies,
              ),
            ),
        ],
      ),
    );
  }
}

/// The value itself, which opens the page that edits it unless [onTap] is null.
class _DefaultValue extends StatelessWidget {
  final Feature feature;
  final FeatureValue fv;
  final VoidCallback? onTap;

  const _DefaultValue({
    required this.feature,
    required this.fv,
    required this.onTap,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final value = defaultValueOf(feature, fv);
    final text = FeatureValuePill.textOf(l10n, feature.valueType, value);

    return InkWell(
      onTap: onTap,
      borderRadius: FHRadius.small,
      child: Semantics(
        label: [
          if (fv.retired == true) l10n.featureRetired,
          if (fv.locked) l10n.featureLocked,
          l10n.strategyDefault,
          text,
        ].join(' '),
        excludeSemantics: true,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 5),
          child: Row(
            children: [
              Expanded(
                child: Row(
                  children: [
                    const DefaultValueLabel(),
                    const SizedBox(width: 8),
                    Flexible(
                      child: Tooltip(
                        message: feature.valueType == FeatureValueType.BOOLEAN
                            ? ''
                            : text.length > 400
                            ? '${text.characters.take(400)}…'
                            : text,
                        waitDuration: const Duration(milliseconds: 500),
                        child: FeatureValuePill(
                          type: feature.valueType,
                          value: value,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
              if (fv.retired == true) ...[
                const SizedBox(width: 6),
                const RetiredIndicator(),
              ],
              if (fv.locked) ...[
                const SizedBox(width: 6),
                const LockedIndicator(),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

/// The strategies of [fv] in the order they are checked.
List<StrategyShown> _strategiesShown(
  PerApplicationFeaturesBloc bloc,
  GroupStrategyDetails groupDetails,
  FeatureValue fv,
) => [
  for (final rs in fv.rolloutStrategies ?? <RolloutStrategy>[])
    StrategyShown(
      kind: StrategyTooltipKind.custom,
      name: rs.name,
      value: rs.value,
      details: StrategyTooltipDetails(
        percentage: rs.percentage,
        attributes: rs.attributes,
      ),
    ),
  for (final rsi in fv.rolloutStrategyInstances ?? <RolloutStrategyInstance>[])
    StrategyShown(
      kind: StrategyTooltipKind.application,
      name: rsi.name ?? '',
      value: rsi.value,
      details: _applicationStrategyDetails(bloc, rsi),
    ),
  for (final rsi
      in fv.portfolioStrategyInstances ?? <RolloutStrategyInstance>[])
    StrategyShown(
      kind: StrategyTooltipKind.portfolio,
      name: rsi.name ?? '',
      value: rsi.value,
      details: _portfolioStrategyDetails(bloc, rsi),
    ),
  for (final gs in fv.featureGroupStrategies ?? <ThinGroupRolloutStrategy>[])
    StrategyShown(
      kind: StrategyTooltipKind.group,
      name: gs.name,
      value: gs.value,
      details: _groupStrategyDetails(groupDetails, gs),
      loading: groupDetails.loading.contains(gs.featureGroupId),
    ),
];

/// Details of a shared strategy, with the feature value's percentage override
/// taking precedence over the strategy's own percentage. Null if the strategy
/// definition is not known.
StrategyTooltipDetails? _sharedStrategyDetails(
  RolloutStrategyInstance rsi,
  bool found,
  int? percentage,
  List<RolloutStrategyAttribute>? attributes,
) {
  if (!found) {
    return null;
  }
  return StrategyTooltipDetails(
    percentage: rsi.percentageOverride ?? percentage,
    percentageOverridden: rsi.percentageOverride != null,
    attributes: attributes,
  );
}

StrategyTooltipDetails? _groupStrategyDetails(
  GroupStrategyDetails groupDetails,
  ThinGroupRolloutStrategy gs,
) {
  final fgId = gs.featureGroupId;
  final strategy = fgId == null ? null : groupDetails.strategies[fgId];
  if (strategy == null) {
    return null;
  }
  return StrategyTooltipDetails(
    percentage: strategy.percentage,
    attributes: strategy.attributes,
  );
}

StrategyTooltipDetails? _applicationStrategyDetails(
  PerApplicationFeaturesBloc bloc,
  RolloutStrategyInstance rsi,
) {
  final strategy = bloc.applicationStrategy(rsi.strategyId);
  return _sharedStrategyDetails(
    rsi,
    strategy != null,
    strategy?.percentage,
    strategy?.attributes,
  );
}

StrategyTooltipDetails? _portfolioStrategyDetails(
  PerApplicationFeaturesBloc bloc,
  RolloutStrategyInstance rsi,
) {
  final strategy = bloc.portfolioStrategy(rsi.strategyId);
  return _sharedStrategyDetails(
    rsi,
    strategy != null,
    strategy?.percentage,
    strategy?.attributes,
  );
}

class LockedIndicator extends StatelessWidget {
  const LockedIndicator({super.key});

  @override
  Widget build(BuildContext context) => Tooltip(
    message: AppLocalizations.of(context)!.featureLocked,
    child: Icon(
      Icons.lock_outline,
      size: 15,
      color: FeaturesPalette.of(context).lockedText,
    ),
  );
}

class RetiredIndicator extends StatelessWidget {
  const RetiredIndicator({super.key});

  @override
  Widget build(BuildContext context) {
    final palette = FeaturesPalette.of(context);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 1),
      decoration: BoxDecoration(
        color: palette.retiredBack,
        borderRadius: FHRadius.extraSmall,
      ),
      child: Text(
        AppLocalizations.of(context)!.featureRetired,
        style: Theme.of(context).textTheme.labelSmall?.copyWith(
          color: palette.retiredText,
        ),
      ),
    );
  }
}
