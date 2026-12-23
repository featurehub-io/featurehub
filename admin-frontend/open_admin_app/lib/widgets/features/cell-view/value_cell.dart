import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';

import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_tag.dart';
import 'package:open_admin_app/widgets/features/cell-view/flag_colored_on_off_label.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/cell-view/value_not_set_container.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/edit_feature_value_widget.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/features/feature_dashboard_constants.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:side_sheet/side_sheet.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

class ValueCellHolder extends StatelessWidget {
  final FeatureValue? fv;
  final EnvironmentFeatureValues efv;
  final Feature feature;
  final ApplicationFeatureValues afv;

  const ValueCellHolder(
      {super.key,
      this.fv,
      required this.efv,
      required this.feature,
      required this.afv});

  @override
  Widget build(BuildContext context) {
    if (efv.roles.isNotEmpty) {
      return _ValueContainer(feature: feature, fv: fv, efv: efv, afv: afv);
    }
    if ((fv?.id == null) && efv.roles.isEmpty) {
      return const FHTagWidget(text: 'NO ACCESS', state: TagStatus.disabled);
    }
    return const SizedBox.shrink();
  }
}

class _ValueContainer extends StatelessWidget {
  final Feature feature;
  final FeatureValue? fv;
  final EnvironmentFeatureValues efv;
  final ApplicationFeatureValues afv;

  const _ValueContainer(
      {required this.feature,
      required this.fv,
      required this.efv,
      required this.afv});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<PerApplicationFeaturesBloc>(context);
    if (fv != null) {
      // Archived features are read-only; restore them before editing values.
      final isArchived = feature.whenArchived != null;
      return FHTestId('feature-value-${feature.key}-${efv.environmentName}', child: InkWell(
        onTap: isArchived
            ? null
            : () {
                SideSheet.right(
                    sheetColor: Theme.of(context).canvasColor,
                    body: BlocProvider<EditingFeatureValueBloc>.builder(
                        creator: (c, b) =>
                            bloc.perFeatureStateTrackingBloc(feature, fv!, efv),
                        // a container, not an FHTestId: that would merge the whole editor into one element.
                        // Tests wait for the editor by this id, as Flutter versions differ in labelling the sheet
                        builder: (ctx, efvBloc) => Semantics(
                            identifier: 'feature-value-editor',
                            container: true,
                            explicitChildNodes: true,
                            child: EditFeatureValueWidget(
                              bloc: efvBloc,
                            ))),
                    width: MediaQuery.of(context).size.width > 800
                        ? MediaQuery.of(context).size.width * 0.7
                        : MediaQuery.of(context).size.width,
                    context: context);
              },
        child: Padding(
          padding: const EdgeInsets.all(8.0),
          child: Column(
            mainAxisAlignment: MainAxisAlignment.start,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Align(
                alignment: Alignment.topRight,
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  crossAxisAlignment: CrossAxisAlignment.end,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    if (fv!.retired && fv!.retired == true)
                      const RetiredIndicator(),
                    if (fv!.locked) const LockedIndicator(),
                    if (!fv!.locked && !fv!.retired)
                      const SizedBox(height: 14.0)
                  ],
                ),
              ),
              _ValueCard(feature: feature, fv: fv!),
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  if (fv!.rolloutStrategies?.isNotEmpty == true)
                    for (RolloutStrategy rsi in fv!.rolloutStrategies!)
                      _ValueCard(
                        rolloutStrategy: rsi,
                        fv: fv!,
                        feature: feature,
                      ),
                  if (fv!.featureGroupStrategies != null &&
                      fv!.featureGroupStrategies!.isNotEmpty)
                    // group details load after the table is shown, so only
                    // this part of the cell rebuilds when they arrive
                    StreamBuilder<GroupStrategyDetails>(
                      stream: bloc.groupStrategiesStream,
                      initialData: bloc.groupStrategies,
                      builder: (context, snapshot) {
                        final groupDetails =
                            snapshot.data ?? const GroupStrategyDetails();
                        return Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            for (ThinGroupRolloutStrategy rsi
                                in fv!.featureGroupStrategies!)
                              _ValueCard(
                                groupStrategy: rsi,
                                sharedStrategyDetails:
                                    _groupStrategyDetails(groupDetails, rsi),
                                sharedStrategyDetailsLoading: groupDetails
                                    .loading
                                    .contains(rsi.featureGroupId),
                                fv: fv!,
                                feature: feature,
                              ),
                          ],
                        );
                      },
                    ),
                  if (fv?.rolloutStrategyInstances?.isNotEmpty == true)
                    for (RolloutStrategyInstance rsi
                        in fv!.rolloutStrategyInstances!)
                      _ValueCard(
                        applicationStrategy: rsi,
                        sharedStrategyDetails:
                            _applicationStrategyDetails(bloc, rsi),
                        fv: fv!,
                        feature: feature,
                      ),
                  if (fv?.portfolioStrategyInstances?.isNotEmpty == true)
                    for (RolloutStrategyInstance rsi
                        in fv!.portfolioStrategyInstances!)
                      _ValueCard(
                        fv: fv!,
                        feature: feature,
                        portfolioStrategy: rsi,
                        sharedStrategyDetails:
                            _portfolioStrategyDetails(bloc, rsi),
                      )
                ],
              )
            ],
          ),
        ),
      ));
    } else {
      return const NotSetContainer();
    }
  }
}

/// Details of a shared strategy, with the feature value's percentage override
/// taking precedence over the strategy's own percentage. Null if the strategy
/// definition is not known.
StrategyTooltipDetails? _sharedStrategyDetails(RolloutStrategyInstance rsi,
    bool found, int? percentage, List<RolloutStrategyAttribute>? attributes) {
  if (!found) {
    return null;
  }
  return StrategyTooltipDetails(
      percentage: rsi.percentageOverride ?? percentage,
      percentageOverridden: rsi.percentageOverride != null,
      attributes: attributes);
}

StrategyTooltipDetails? _groupStrategyDetails(
    GroupStrategyDetails groupDetails, ThinGroupRolloutStrategy gs) {
  final fgId = gs.featureGroupId;
  final strategy = fgId == null ? null : groupDetails.strategies[fgId];
  if (strategy == null) {
    return null;
  }
  return StrategyTooltipDetails(
      percentage: strategy.percentage, attributes: strategy.attributes);
}

StrategyTooltipDetails? _applicationStrategyDetails(
    PerApplicationFeaturesBloc bloc, RolloutStrategyInstance rsi) {
  final strategy = bloc.applicationStrategy(rsi.strategyId);
  return _sharedStrategyDetails(
      rsi, strategy != null, strategy?.percentage, strategy?.attributes);
}

StrategyTooltipDetails? _portfolioStrategyDetails(
    PerApplicationFeaturesBloc bloc, RolloutStrategyInstance rsi) {
  final strategy = bloc.portfolioStrategy(rsi.strategyId);
  return _sharedStrategyDetails(
      rsi, strategy != null, strategy?.percentage, strategy?.attributes);
}

class LockedIndicator extends StatelessWidget {
  const LockedIndicator({
    super.key,
  });

  @override
  Widget build(BuildContext context) {
    var lightTheme = Theme.of(context).brightness == Brightness.light;
    return Tooltip(
        message: "Locked",
        child: Icon(Icons.lock_outline,
            size: 14.0, color: lightTheme ? Colors.black54 : Colors.white70));
  }
}

class RetiredIndicator extends StatelessWidget {
  const RetiredIndicator({super.key});

  @override
  Widget build(BuildContext context) {
    var lightTheme = Theme.of(context).brightness == Brightness.light;
    return Container(
      padding: const EdgeInsets.only(right: 8.0),
      child: Tooltip(
        message: "Retired",
        child: Icon(
          Icons.do_not_disturb,
          size: 14.0,
          color: lightTheme ? Colors.black54 : Colors.white70,
        ),
      ),
    );
  }
}

class _ValueCard extends StatelessWidget {
  final FeatureValue fv;
  final Feature feature;
  final RolloutStrategy? rolloutStrategy;
  final ThinGroupRolloutStrategy? groupStrategy;
  final RolloutStrategyInstance? applicationStrategy;
  final RolloutStrategyInstance? portfolioStrategy;
  final StrategyTooltipDetails? sharedStrategyDetails;

  /// true while [sharedStrategyDetails] is still being fetched
  final bool sharedStrategyDetailsLoading;

  const _ValueCard(
      {required this.fv,
      required this.feature,
      this.rolloutStrategy,
      this.groupStrategy,
      this.applicationStrategy,
      this.portfolioStrategy,
      this.sharedStrategyDetails,
      this.sharedStrategyDetailsLoading = false});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    var displayValue = _findDisplayValue();
    var lightTheme = Theme.of(context).brightness == Brightness.light;
    return Padding(
      padding: const EdgeInsets.only(top: strategyCardPadding),
      child: Container(
        height: strategyCardHeight,
        decoration: BoxDecoration(
          color: lightTheme ? Colors.white70 : Colors.black12,
          borderRadius: const BorderRadius.all(Radius.circular(4.0)),
          border: Border.all(
            color: Colors.black12,
            width: 0.5,
          ),
        ),
        child: Row(
          mainAxisAlignment: MainAxisAlignment.start,
          mainAxisSize: MainAxisSize.max,
          children: [
            Flexible(
              fit: FlexFit.tight,
              child: Container(
                decoration: BoxDecoration(
                  color: rolloutStrategy != null
                      ? strategyTextColor.withAlpha(38)
                      : groupStrategy != null
                          ? groupStrategyTextColor.withAlpha(38)
                          : applicationStrategy != null
                              ? applicationStrategyTextColor.withAlpha(38)
                              : portfolioStrategy != null
                                  ? portfolioStrategyTextColor.withAlpha(38)
                                  : defaultTextColor.withAlpha(38),
                  borderRadius: const BorderRadius.only(
                      topLeft: Radius.circular(4.0),
                      bottomLeft: Radius.circular(4.0)),
                ),
                child: rolloutStrategy != null
                    ? StrategyTooltip(
                        name: rolloutStrategy!.name,
                        kind: StrategyTooltipKind.custom,
                        accent: strategyTextColor,
                        details: StrategyTooltipDetails(
                            percentage: rolloutStrategy!.percentage,
                            attributes: rolloutStrategy!.attributes),
                        child: Padding(
                          padding: const EdgeInsets.all(4.0),
                          child: Text(
                            rolloutStrategy!.name,
                            overflow: TextOverflow.ellipsis,
                            maxLines: 1,
                            style: Theme.of(context)
                                .textTheme
                                .labelLarge!
                                .copyWith(
                                    color: strategyTextColor,
                                    // fontWeight: FontWeight.bold,
                                    letterSpacing: 0.9),
                          ),
                        ),
                      )
                    : groupStrategy != null
                        ? StrategyTooltip(
                            name: groupStrategy!.name,
                            kind: StrategyTooltipKind.group,
                            accent: groupStrategyTextColor,
                            details: sharedStrategyDetails,
                            loading: sharedStrategyDetailsLoading,
                            child: Padding(
                              padding: const EdgeInsets.all(4.0),
                              child: Text(
                                groupStrategy!.name,
                                overflow: TextOverflow.ellipsis,
                                maxLines: 1,
                                style: Theme.of(context)
                                    .textTheme
                                    .labelLarge!
                                    .copyWith(
                                        color: groupStrategyTextColor,
                                        // fontWeight: FontWeight.bold,
                                        letterSpacing: 0.9),
                              ),
                            ),
                          )
                        : applicationStrategy != null
                            ? StrategyTooltip(
                                name: applicationStrategy!.name ?? '',
                                kind: StrategyTooltipKind.application,
                                accent: applicationStrategyTextColor,
                                details: sharedStrategyDetails,
                                child: Padding(
                                  padding: const EdgeInsets.all(4.0),
                                  child: Text(
                                    applicationStrategy!.name!,
                                    overflow: TextOverflow.ellipsis,
                                    maxLines: 1,
                                    style: Theme.of(context)
                                        .textTheme
                                        .labelLarge!
                                        .copyWith(
                                            color: applicationStrategyTextColor,
                                            // fontWeight: FontWeight.bold,
                                            letterSpacing: 0.9),
                                  ),
                                ),
                              )
                            : portfolioStrategy != null
                                ? StrategyTooltip(
                                    name: portfolioStrategy!.name ?? '',
                                    kind: StrategyTooltipKind.portfolio,
                                    accent: portfolioStrategyTextColor,
                                    details: sharedStrategyDetails,
                                    child: Padding(
                                      padding: const EdgeInsets.all(4.0),
                                      child: Text(
                                        portfolioStrategy!.name!,
                                        overflow: TextOverflow.ellipsis,
                                        maxLines: 1,
                                        style: Theme.of(context)
                                            .textTheme
                                            .labelLarge!
                                            .copyWith(
                                                color:
                                                    portfolioStrategyTextColor,
                                                // fontWeight: FontWeight.bold,
                                                letterSpacing: 0.9),
                                      ),
                                    ),
                                  )
                                : Padding(
                                    padding: const EdgeInsets.all(4.0),
                                    child: Text('default',
                                        style: Theme.of(context)
                                            .textTheme
                                            .labelLarge!
                                            .copyWith(color: defaultTextColor)),
                                  ),
              ),
            ),
            const SizedBox(width: 4.0),
            feature.valueType == FeatureValueType.BOOLEAN
                ? Flexible(
                    fit: FlexFit.tight,
                    child: FlagOnOffColoredIndicator(on: _findBooleanValue()),
                  )
                : Flexible(
                    fit: FlexFit.tight,
                    child: Text(
                        displayValue.isEmpty ? l10n.notSet : displayValue,
                        overflow: TextOverflow.ellipsis,
                        maxLines: 1,
                        style: displayValue.isEmpty
                            ? Theme.of(context).textTheme.bodyMedium
                            : Theme.of(context)
                                .textTheme
                                .bodyMedium
                                ?.copyWith(color: const Color(0xff11C8B5))),
                  ),
          ],
        ),
      ),
    );
  }

  /// boolean features are never null
  bool _findBooleanValue() {
    if (rolloutStrategy != null) return rolloutStrategy!.value as bool;
    if (groupStrategy != null) return groupStrategy!.value as bool;
    if (applicationStrategy != null) return applicationStrategy!.value as bool;
    if (portfolioStrategy != null) return portfolioStrategy!.value as bool;
    return fv.value;
  }

  String _findDisplayValue() {
    if (rolloutStrategy == null &&
        groupStrategy == null &&
        applicationStrategy == null &&
        portfolioStrategy == null) {
      return _getDefaultFeatureValue();
    } else if (rolloutStrategy != null && rolloutStrategy!.value != null) {
      return rolloutStrategy!.value.toString();
    } else if (groupStrategy != null && groupStrategy!.value != null) {
      return groupStrategy!.value.toString();
    } else if (applicationStrategy != null &&
        applicationStrategy!.value != null) {
      return applicationStrategy!.value.toString();
    } else if (portfolioStrategy != null && portfolioStrategy!.value != null) {
      return portfolioStrategy!.value.toString();
    } else {
      return '';
    }
  }

  String _getDefaultFeatureValue() {
    switch (feature.valueType) {
      case FeatureValueType.STRING:
        return fv.valueString ?? '';
      case FeatureValueType.NUMBER:
        return fv.valueNumber?.toString() ?? '';
      case FeatureValueType.BOOLEAN:
        return ''; // shouldn't happen
      case FeatureValueType.JSON:
        return fv.valueJson?.replaceAll('\n', '') ?? '';
    }
  }
}
