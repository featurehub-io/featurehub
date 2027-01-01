import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/percentage_override.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/split_edit.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_never_matches_icon.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/features_palette.dart';

abstract class BaseRolloutStrategyCardWidget extends StatelessWidget {
  final bool editable;
  final EditingFeatureValueBloc? strBloc;
  final Widget editableHolderWidget;

  const BaseRolloutStrategyCardWidget({
    super.key,
    required this.editable,
    required this.strBloc,
    required this.editableHolderWidget,
    Object? cardColour,
  });

  Color cardColor(BuildContext context);

  String? strategyName();

  Widget expandedSection(BuildContext context);

  int numberOfRows() {
    return 1;
  }

  List<Widget> extraColumns(BuildContext context, AppLocalizations l10n) {
    return [];
  }

  /// The inline "rollout at [ n ] %" percentage-override field, shown on
  /// shared-strategy cards (application- and portfolio-level) so the percentage
  /// can be overridden for this individual feature value. Returns null for
  /// cards that don't support an override.
  Widget? percentageOverrideField(BuildContext context) => null;

  Widget serveRow(BuildContext context, AppLocalizations l10n) {
    final percentageField = percentageOverrideField(context);
    return Row(
        mainAxisAlignment: MainAxisAlignment.start,
        crossAxisAlignment: CrossAxisAlignment.center,
        children: <Widget>[
          Expanded(
              flex: 4,
              child: strategyName() == null
                  ? Text(l10n.strategyDefault,
                      style: Theme.of(context)
                          .textTheme
                          .bodySmall!
                          .copyWith(color: FeaturesPalette.of(context).valueText))
                  : Text(strategyName()!,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.labelLarge)),
          Expanded(
              flex: 1,
              child: Text(l10n.strategyServe,
                  style: Theme.of(context).textTheme.bodySmall)),
          Expanded(flex: 4, child: editableHolderWidget),
          if (percentageField != null)
            Expanded(flex: 4, child: percentageField),
          Expanded(flex: 3, child: expandedSection(context))
        ]);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return SizedBox(
      height: numberOfRows() * 50,
      child: InkWell(
        mouseCursor: strategyName() == null ? SystemMouseCursors.grab : null,
        child: Card(
          elevation: 0.0, // if this is not set, then colors are screwed up
          color: cardColor(context),
          child: Padding(
            padding: const EdgeInsets.only(left: 8.0, right: 2.0),
            child: numberOfRows() > 1
                ? Column(
                    children: [
                      serveRow(context, l10n),
                      ...extraColumns(context, l10n)
                    ],
                  )
                : serveRow(context, l10n),
          ),
        ),
      ),
    );
  }
}

class NullRolloutStrategyCardWidget extends BaseRolloutStrategyCardWidget {
  const NullRolloutStrategyCardWidget(
      {super.key, required super.strBloc, required super.editableHolderWidget})
      : super(editable: false);

  @override
  Color cardColor(BuildContext context) {
    return FHColors.of(context).defaultValue.withAlpha(38);
  }

  @override
  String? strategyName() {
    return null;
  }

  @override
  Widget expandedSection(BuildContext context) {
    return SizedBox.shrink();
  }
}

class RolloutStrategyCardWidget extends BaseRolloutStrategyCardWidget {
  final RolloutStrategy strategy;

  const RolloutStrategyCardWidget(
      {super.key,
      required super.editable,
      required super.strBloc,
      required this.strategy,
      required super.editableHolderWidget});

  @override
  Color cardColor(BuildContext context) {
    return FHColors.of(context).rolloutStrategy.withAlpha(38);
  }

  @override
  Widget expandedSection(BuildContext context) {
    final bloc = strBloc!;

    return Row(
      mainAxisAlignment: MainAxisAlignment.end,
      children: [
        StrategyNeverMatchesIcon(attributes: strategy.attributes),
        EditValueStrategyLinkButton(
          editable: editable,
          rolloutStrategy: strategy,
          fvBloc: bloc,
        ),
        if (editable)
          IconButton(
              tooltip: AppLocalizations.of(context)!.deleteNamed(strategy.name),
            mouseCursor: SystemMouseCursors.click,
            icon: const Icon(Icons.delete, size: 16),
            onPressed: () => bloc.removeStrategy(strategy),
          ),
      ],
    );
  }

  @override
  String? strategyName() {
    return strategy.name;
  }
}

class GroupRolloutStrategyCardWidget extends BaseRolloutStrategyCardWidget {
  final ThinGroupRolloutStrategy strategy;

  const GroupRolloutStrategyCardWidget(
      {super.key,
      required super.editable,
      required super.strBloc,
      required this.strategy,
      required super.editableHolderWidget});

  @override
  Color cardColor(BuildContext context) {
    return FHColors.of(context).groupStrategy.withAlpha(38);
  }

  @override
  Widget expandedSection(BuildContext context) {
    final bloc = strBloc!;
    final l10n = AppLocalizations.of(context)!;

    return Row(
      mainAxisAlignment: MainAxisAlignment.end,
      children: [
        IconButton(
          tooltip: l10n.editStrategySettings,
          onPressed: () async {
            final left = await ManagementRepositoryClientBloc.router
                .navigateTo('/edit-feature-group-strategy-values', params: {
              'appid': [bloc.applicationId],
              'envid': [bloc.environmentId],
              'groupid': [strategy.featureGroupId!]
            });
            if (left) bloc.mrClient.setCurrentEnvId(bloc.environmentId);
          },
          icon: const Icon(Icons.arrow_forward, size: 18),
        ),
      ],
    );
  }

  @override
  String? strategyName() {
    return strategy.name;
  }
}

class ApplicationRolloutStrategyCardWidget
    extends BaseRolloutStrategyCardWidget {
  final RolloutStrategyInstance strategyInstance;

  const ApplicationRolloutStrategyCardWidget(
      {super.key,
      required super.editable,
      required super.strBloc,
      required this.strategyInstance,
      required super.editableHolderWidget});

  @override
  Color cardColor(BuildContext context) {
    return FHColors.of(context).applicationStrategy.withAlpha(38);
  }

  @override
  Widget? percentageOverrideField(BuildContext context) {
    return PercentageOverrideWidget(
        onPercentageOverrideChanged: (v) =>
            strBloc!.updateApplicationStrategyValue(),
        onTyping: strBloc!.setEditorTyping,
        strategyInstance: strategyInstance,
        editable: editable);
  }

  @override
  Widget expandedSection(BuildContext context) {
    return Row(
      mainAxisAlignment: MainAxisAlignment.end,
      children: [
        if (editable)
          IconButton(
              tooltip: AppLocalizations.of(context)!.editNamed(strategyInstance.name ?? ''),
              mouseCursor: SystemMouseCursors.click,
              icon: const Icon(Icons.edit, size: 16),
              onPressed: () {
                ManagementRepositoryClientBloc.router
                    .navigateTo('/edit-application-strategy', params: {
                  'id': [strategyInstance.strategyId],
                  'appid': [strBloc!.applicationId]
                });
              }),
        if (editable)
          IconButton(
              tooltip: AppLocalizations.of(context)!.removeNamed(strategyInstance.name ?? ''),
            mouseCursor: SystemMouseCursors.click,
            icon: const Icon(Icons.delete, size: 16),
            onPressed: () =>
                strBloc!.removeApplicationStrategy(strategyInstance),
          ),
      ],
    );
  }

  @override
  String? strategyName() {
    return strategyInstance.name;
  }
}

class PortfolioRolloutStrategyCardWidget extends BaseRolloutStrategyCardWidget {
  final RolloutStrategyInstance strategyInstance;

  const PortfolioRolloutStrategyCardWidget(
      {super.key,
      required super.editable,
      required super.strBloc,
      required this.strategyInstance,
      required super.editableHolderWidget});

  @override
  Color cardColor(BuildContext context) {
    return FHColors.of(context).portfolioStrategy.withAlpha(38);
  }

  @override
  Widget? percentageOverrideField(BuildContext context) {
    return PercentageOverrideWidget(
        onPercentageOverrideChanged: (v) =>
            strBloc!.updatePortfolioStrategyValue(),
        onTyping: strBloc!.setEditorTyping,
        strategyInstance: strategyInstance,
        editable: editable);
  }

  @override
  Widget expandedSection(BuildContext context) {
    return Row(
      mainAxisAlignment: MainAxisAlignment.end,
      children: [
        if (editable)
          IconButton(
              tooltip: AppLocalizations.of(context)!.editNamed(strategyInstance.name ?? ''),
              mouseCursor: SystemMouseCursors.click,
              icon: const Icon(Icons.edit, size: 16),
              onPressed: () {
                ManagementRepositoryClientBloc.router
                    .navigateTo('/edit-portfolio-strategy', params: {
                  'id': [strategyInstance.strategyId],
                  'pid': [strBloc!.portfolioId]
                });
              }),
        if (editable)
          IconButton(
              tooltip: AppLocalizations.of(context)!.removeNamed(strategyInstance.name ?? ''),
            mouseCursor: SystemMouseCursors.click,
            icon: const Icon(Icons.delete, size: 16),
            onPressed: () => strBloc!.removePortfolioStrategy(strategyInstance),
          ),
      ],
    );
  }

  @override
  String? strategyName() {
    return strategyInstance.name;
  }
}
