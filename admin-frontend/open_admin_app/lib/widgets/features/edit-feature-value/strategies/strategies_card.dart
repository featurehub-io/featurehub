import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_summary.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/add_strategy_panel.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/edit_value_container.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/percentage_override.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/split_edit.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/features/feature-value-page/feature_value_page_bloc.dart';
import 'package:open_admin_app/widgets/features/feature_value_pill.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';
import 'package:open_admin_app/widgets/features/strategy_rule_text.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_never_matches_icon.dart';
import 'package:timeago/timeago.dart' as timeago;

const _percentageWidth = 160.0;

// what the rest of a row takes, with room for a name, when everything is beside each other
const _nameWidth = 300.0;

// of that, what is around the name and between the others
const _rowSpacing = 112.0;

// values that are typed have more of what is left than the name does, as they can be long
const _leastTypedWidth = 180.0;
const _mostTypedWidth = 560.0;
const _typedShare = 0.6;

/// Who gets which value in an environment: every strategy in the order they are checked, a block for each kind, then
/// the default value for whoever is left. A strategy can only be moved within its block.
class StrategiesCard extends StatefulWidget {
  final EditingFeatureValueBloc bloc;

  /// who changed the value last, when that is known
  final FeatureValueUpdate? updated;

  /// whether the values and strategies can be changed
  final bool editable;

  const StrategiesCard({
    super.key,
    required this.bloc,
    this.updated,
    required this.editable,
  });

  @override
  State<StrategiesCard> createState() => _StrategiesCardState();
}

class _StrategiesCardState extends State<StrategiesCard> {
  /// the kind of the strategy being moved
  StrategyTooltipKind? _moving;
  final _defaultKey = GlobalKey();

  /// keeps what is being typed in a row as locking the value changes what the row is in
  final _rowKeys = <(StrategyTooltipKind, String), GlobalKey>{};

  EditingFeatureValueBloc get bloc => widget.bloc;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final palette = FeaturesPalette.of(context);
    return Card(
      elevation: 0,
      color: palette.card,
      clipBehavior: Clip.antiAlias,
      shape: RoundedRectangleBorder(
        side: BorderSide(color: palette.border),
        borderRadius: FHRadius.medium,
      ),
      // who the strategies are for, once it is known
      child: StreamBuilder<SharedStrategies>(
        stream: bloc.sharedStrategies,
        builder: (context, _) =>
            StreamBuilder<Map<String, GroupRolloutStrategy>>(
              stream: bloc.groupRules,
              builder: (context, _) => LayoutBuilder(
                builder: (context, constraints) =>
                    _content(l10n, palette, constraints.maxWidth),
              ),
            ),
      ),
    );
  }

  Widget _content(AppLocalizations l10n, FeaturesPalette palette, double width) {
    final own = bloc.ownStrategies;
    final application = bloc.applicationInstances;
    final portfolio = bloc.portfolioInstances;
    final groups =
        bloc.featureValue.featureGroupStrategies ?? <ThinGroupRolloutStrategy>[];
    final layout = _RowLayout.of(
      width,
      flag: bloc.feature.valueType == FeatureValueType.BOOLEAN,
      percentages: application.isNotEmpty || portfolio.isNotEmpty,
      groups: groups.isNotEmpty,
    );

    var before = 0;
    Widget block(
      StrategyTooltipKind kind,
      String title,
      List<Widget Function(int number, Widget? handle)> rows,
      List<String> ids,
    ) {
      final first = before + 1;
      before += rows.length;
      return _block(palette, kind, title, rows, ids, first);
    }

    final blocks = [
      block(StrategyTooltipKind.custom, l10n.ownStrategies, [
        for (final s in own)
          (number, handle) => _ownRow(l10n, layout, s, number, handle),
      ], [for (final s in own) s.id ?? s.name]),
      for (final (kind, title, strategies) in [
        (
          StrategyTooltipKind.application,
          l10n.applicationStrategiesUsed,
          application,
        ),
        (
          StrategyTooltipKind.portfolio,
          l10n.portfolioStrategiesUsed,
          portfolio,
        ),
      ])
        block(kind, title, [
          for (final s in strategies)
            (number, handle) =>
                _sharedRow(l10n, layout, kind, s, number, handle),
        ], [for (final s in strategies) s.strategyId]),
      block(StrategyTooltipKind.group, l10n.featureGroupStrategiesUsed, [
        for (final s in groups)
          (number, _) => _groupRow(l10n, palette, layout, s, number),
      ], [for (final s in groups) s.featureGroupId ?? s.name]),
    ];

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Semantics(container: true, child: _heading(l10n, palette)),
        ...blocks,
        _Faded(
          faded: _moving != null,
          child: Container(
            decoration: BoxDecoration(
              color: palette.header,
              border: Border(top: BorderSide(color: palette.border)),
            ),
            // in line with those that have a bar in front
            padding: const EdgeInsets.only(left: 4),
            child: _StrategyRow(
              layout: layout,
              name: before == 0 ? l10n.everyone : l10n.everyoneElse,
              rule: l10n.theDefaultValue,
              value: EditValueContainer(
                key: _defaultKey,
                strBloc: bloc,
                editable: widget.editable,
              ),
            ),
          ),
        ),
        if (widget.editable)
          Container(
            decoration: BoxDecoration(
              border: Border(top: BorderSide(color: palette.border)),
            ),
            padding: const EdgeInsets.all(FHSpace.small),
            child: AddStrategyPanel(bloc: bloc),
          ),
      ],
    );
  }

  Widget _heading(AppLocalizations l10n, FeaturesPalette palette) {
    final muted = Theme.of(context).textTheme.bodySmall?.copyWith(color: palette.muted);
    return Padding(
      padding: const EdgeInsets.all(FHSpace.medium),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: FHSpace.extraSmall,
        children: [
          Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: FHSpace.medium,
            runSpacing: FHSpace.extraSmall,
            children: [
              Text(
                l10n.whoGetsWhat(bloc.environmentFeatureValue.environmentName),
                style: Theme.of(context).textTheme.titleMedium,
              ),
              if (widget.updated case (:final who, :final at))
                Text(
                  l10n.updatedByWhen(who, timeago.format(at.toLocal())),
                  style: muted,
                ),
            ],
          ),
          Text(l10n.whoGetsWhatOrder, style: muted),
        ],
      ),
    );
  }

  Widget _block(
    FeaturesPalette palette,
    StrategyTooltipKind kind,
    String title,
    List<Widget Function(int number, Widget? handle)> rows,
    List<String> ids,
    int first,
  ) {
    if (rows.isEmpty) return const SizedBox.shrink();
    final colour = kind.colour(context);
    final movable = widget.editable && kind != StrategyTooltipKind.group;
    final children = [
      for (final (i, row) in rows.indexed)
        KeyedSubtree(
          key: ValueKey(ids[i]),
          child: KeyedSubtree(
            key: _rowKeys.putIfAbsent((kind, ids[i]), GlobalKey.new),
            child: row(
              first + i,
              movable && rows.length > 1 ? _Handle(index: i) : null,
            ),
          ),
        ),
    ];

    return _Faded(
      key: ValueKey(kind),
      faded: _moving != null && _moving != kind,
      child: Semantics(
        container: true,
        explicitChildNodes: true,
        label: title,
        child: Container(
          decoration: BoxDecoration(
            border: Border(
              top: BorderSide(color: palette.border),
              left: BorderSide(color: colour, width: 4),
            ),
          ),
          padding: const EdgeInsets.only(bottom: FHSpace.extraSmall),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 12, 16, 2),
                child: ExcludeSemantics(
                  child: Text(
                    title,
                    style: Theme.of(context).textTheme.titleSmall?.copyWith(
                      color: colour,
                    ),
                  ),
                ),
              ),
              // the list also lets screen readers move its rows, with or without a handle
              if (movable)
                ReorderableListView(
                  shrinkWrap: true,
                  primary: false,
                  physics: const NeverScrollableScrollPhysics(),
                  buildDefaultDragHandles: false,
                  proxyDecorator: (child, _, _) => Material(
                    color: palette.hover,
                    elevation: 3,
                    child: child,
                  ),
                  onReorderStart: (_) => setState(() => _moving = kind),
                  onReorderEnd: (_) => setState(() => _moving = null),
                  onReorderItem: (from, to) =>
                      bloc.moveStrategy(kind, from, to),
                  children: children,
                )
              else
                Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: children,
                ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _ownRow(
    AppLocalizations l10n,
    _RowLayout layout,
    RolloutStrategy strategy,
    int number,
    Widget? handle,
  ) => _StrategyRow(
    layout: layout,
    handle: handle,
    number: number,
    name: strategy.name,
    warning: StrategyNeverMatchesIcon(attributes: strategy.attributes),
    rule: strategyRuleText(
      l10n,
      percentage: strategy.percentage,
      attributes: strategy.attributes,
    ),
    value: EditValueContainer(
      strBloc: bloc,
      editable: widget.editable,
      rolloutStrategy: strategy,
    ),
    actions: [
      // someone who can't change it can still look
      EditValueStrategyLinkButton(
        editable: widget.editable,
        rolloutStrategy: strategy,
        fvBloc: bloc,
      ),
      if (widget.editable)
        _RemoveButton(
          l10n.deleteNamed(strategy.name),
          () => bloc.removeStrategy(strategy),
        ),
    ],
  );

  Widget _sharedRow(
    AppLocalizations l10n,
    _RowLayout layout,
    StrategyTooltipKind kind,
    RolloutStrategyInstance strategy,
    int number,
    Widget? handle,
  ) {
    final application = kind == StrategyTooltipKind.application;
    final shared = bloc.sharedStrategies.value.find(kind, strategy.strategyId);
    final name = strategy.name ?? shared?.name ?? '';
    return _StrategyRow(
      layout: layout,
      handle: handle,
      number: number,
      name: name,
      warning: StrategyNeverMatchesIcon(attributes: shared?.attributes),
      rule: shared == null
          ? null
          : strategyRuleText(
              l10n,
              // the one set here, which is in its own field, is used instead of the strategy's
              percentage: strategy.percentageOverride == null
                  ? shared.percentage
                  : null,
              attributes: shared.attributes,
              noRules: strategy.percentageOverride == null,
            ),
      percentage: PercentageOverrideWidget(
        strategyInstance: strategy,
        editable: widget.editable,
        onTyping: bloc.setEditorTyping,
        onPercentageOverrideChanged: (_) => application
            ? bloc.updateApplicationStrategyValue()
            : bloc.updatePortfolioStrategyValue(),
      ),
      value: EditValueContainer(
        strBloc: bloc,
        editable: widget.editable,
        applicationRolloutStrategy: application ? strategy : null,
        portfolioRolloutStrategy: application ? null : strategy,
      ),
      actions: [
        if (widget.editable) ...[
          IconButton(
            tooltip: l10n.editNamed(name),
            icon: const Icon(Icons.edit, size: 16),
            onPressed: () => ManagementRepositoryClientBloc.router.navigateTo(
              application
                  ? '/edit-application-strategy'
                  : '/edit-portfolio-strategy',
              params: {
                'id': [strategy.strategyId],
                if (application)
                  'appid': [bloc.applicationId]
                else
                  'pid': [bloc.portfolioId],
              },
            ),
          ),
          _RemoveButton(
            l10n.removeNamed(name),
            () => application
                ? bloc.removeApplicationStrategy(strategy)
                : bloc.removePortfolioStrategy(strategy),
          ),
        ],
      ],
    );
  }

  Widget _groupRow(
    AppLocalizations l10n,
    FeaturesPalette palette,
    _RowLayout layout,
    ThinGroupRolloutStrategy strategy,
    int number,
  ) {
    final group = strategy.featureGroupId;
    final rules = bloc.groupRules.value[group];
    final value = FeatureValuePill.textOf(
      l10n,
      bloc.feature.valueType,
      strategy.value,
    );
    return _StrategyRow(
      layout: layout,
      number: number,
      name: strategy.name,
      rule: rules == null
          ? null
          : strategyRuleText(
              l10n,
              percentage: rules.percentage,
              attributes: rules.attributes,
            ),
      value: Tooltip(
        message: value,
        child: Padding(
          // under the text of the values that can be changed
          padding: const EdgeInsets.only(left: 12),
          child: Text(value, maxLines: 1, overflow: TextOverflow.ellipsis),
        ),
      ),
      actions: [
        if (group != null)
          Flexible(
            child: TextButton(
              onPressed: () async {
                final left = await ManagementRepositoryClientBloc.router
                    .navigateTo(
                      '/edit-feature-group-strategy-values',
                      params: {
                        'appid': [bloc.applicationId],
                        'envid': [bloc.environmentId],
                        'groupid': [group],
                      },
                    );
                if (left) bloc.mrClient.setCurrentEnvId(bloc.environmentId);
              },
              child: Text(l10n.goToGroupSettings, textAlign: TextAlign.center),
            ),
          ),
      ],
    );
  }
}

/// what isn't where the strategy being moved can go
class _Faded extends StatelessWidget {
  final bool faded;
  final Widget child;

  const _Faded({super.key, required this.faded, required this.child});

  @override
  Widget build(BuildContext context) => AnimatedOpacity(
    opacity: faded ? 0.35 : 1,
    duration: const Duration(milliseconds: 150),
    child: child,
  );
}

class _Handle extends StatelessWidget {
  final int index;

  const _Handle({required this.index});

  @override
  Widget build(BuildContext context) => ReorderableDragStartListener(
    index: index,
    child: MouseRegion(
      cursor: SystemMouseCursors.grab,
      child: Tooltip(
        message: AppLocalizations.of(context)!.dragToReorder,
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 10),
          child: Icon(
            Icons.drag_indicator,
            size: 20,
            color: FeaturesPalette.of(context).muted,
          ),
        ),
      ),
    ),
  );
}

class _RemoveButton extends StatelessWidget {
  final String tooltip;
  final VoidCallback onPressed;

  const _RemoveButton(this.tooltip, this.onPressed);

  @override
  Widget build(BuildContext context) => IconButton(
    tooltip: tooltip,
    icon: const Icon(Icons.delete, size: 16),
    onPressed: onPressed,
  );
}

/// How the rows are laid out, the same for all of them so that the values are under each other.
class _RowLayout {
  /// whether everything is beside each other, rather than on two lines
  final bool wide;
  final double valueWidth;
  final double actionsWidth;

  const _RowLayout({
    required this.wide,
    required this.valueWidth,
    required this.actionsWidth,
  });

  factory _RowLayout.of(
    double width, {
    required bool flag,
    required bool percentages,
    required bool groups,
  }) {
    final least = flag ? 100.0 : _leastTypedWidth;
    final percentageWidth = percentages ? _percentageWidth : 0.0;
    final needed = _nameWidth + least + percentageWidth;
    // the link to a feature group's settings is on two lines where one doesn't fit
    final actionsWidth = groups && width >= needed + 176 ? 176.0 : 100.0;
    final wide = width >= needed + actionsWidth;
    // on a line of its own it has the whole of that, less where the names start
    final room = wide
        ? (width - _rowSpacing - percentageWidth - actionsWidth) * _typedShare
        : width - _rowSpacing;
    return _RowLayout(
      wide: wide,
      valueWidth: flag ? least : room.clamp(least, _mostTypedWidth),
      actionsWidth: actionsWidth,
    );
  }
}

class _StrategyRow extends StatefulWidget {
  final _RowLayout layout;

  /// what it is moved by
  final Widget? handle;
  final int? number;
  final String name;
  final Widget? warning;

  /// who it is for, when that is known
  final String? rule;
  final Widget? percentage;
  final Widget value;
  final List<Widget> actions;

  const _StrategyRow({
    required this.layout,
    this.handle,
    this.number,
    required this.name,
    this.warning,
    required this.rule,
    this.percentage,
    required this.value,
    this.actions = const [],
  });

  @override
  State<_StrategyRow> createState() => _StrategyRowState();
}

class _StrategyRowState extends State<_StrategyRow> {
  // these keep what is being typed when the row changes between one line and two
  final _percentage = GlobalKey();
  final _value = GlobalKey();

  @override
  Widget build(BuildContext context) {
    final palette = FeaturesPalette.of(context);
    final layout = widget.layout;

    final who = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: 2,
      children: [
        Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Flexible(
              child: Text(
                widget.name,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(fontWeight: FontWeight.bold),
              ),
            ),
            ?widget.warning,
          ],
        ),
        if (widget.rule case final rule? when rule.isNotEmpty)
          Tooltip(
            message: rule,
            excludeFromSemantics: true,
            waitDuration: const Duration(milliseconds: 500),
            child: Text(
              rule,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: Theme.of(context).textTheme.bodySmall?.copyWith(color: palette.muted),
            ),
          ),
      ],
    );
    final percentage = widget.percentage == null
        ? null
        : KeyedSubtree(key: _percentage, child: widget.percentage!);
    final value = SizedBox(
      width: layout.valueWidth,
      child: KeyedSubtree(key: _value, child: widget.value),
    );
    final start = [
      SizedBox(width: 24, child: widget.handle),
      SizedBox(
        width: 28,
        child: Text(
          widget.number?.toString() ?? '',
          textAlign: TextAlign.center,
          style: TextStyle(color: palette.muted),
        ),
      ),
      const SizedBox(width: FHSpace.small),
      Expanded(child: who),
    ];

    return Semantics(
      container: true,
      explicitChildNodes: true,
      child: Container(
        constraints: const BoxConstraints(minHeight: 60),
        padding: const EdgeInsets.fromLTRB(8, 8, 12, 8),
        child: layout.wide
            ? Row(
                children: [
                  ...start,
                  const SizedBox(width: FHSpace.medium),
                  if (percentage != null)
                    SizedBox(width: _percentageWidth, child: percentage),
                  const SizedBox(width: FHSpace.medium),
                  value,
                  SizedBox(
                    width: layout.actionsWidth,
                    child: Row(
                      mainAxisAlignment: MainAxisAlignment.end,
                      children: widget.actions,
                    ),
                  ),
                ],
              )
            : Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(children: start),
                  const SizedBox(height: FHSpace.small),
                  Padding(
                    padding: const EdgeInsets.only(left: 60),
                    child: Wrap(
                      spacing: FHSpace.small,
                      runSpacing: FHSpace.small,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [
                        value,
                        if (widget.actions.isNotEmpty)
                          Row(
                            mainAxisSize: MainAxisSize.min,
                            children: widget.actions,
                          ),
                        if (percentage != null)
                          SizedBox(width: _percentageWidth, child: percentage),
                      ],
                    ),
                  ),
                ],
              ),
      ),
    );
  }
}
