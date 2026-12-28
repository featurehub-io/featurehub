import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/api/admin_ui_level.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_info_card.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/application_strategies_dropdown.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/feature_value_updated_by.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/lock_unlock_switch.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/portfolio_strategies_dropdown.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/retire_feature_value_checkbox_widget.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/split_add.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/strategy_card.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/utils/environment_permissions.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_impact.dart';

/// Edits the value of a feature in an environment: the body of the page [FeatureValueRoute].
class EditFeatureValueWidget extends StatefulWidget {
  final EditingFeatureValueBloc bloc;

  /// scrolls with the rest
  final Widget? header;

  /// puts back what is saved
  final VoidCallback onDiscard;

  /// it has started to save, which says whether it was saved once it is known
  final ValueChanged<Future<bool>>? onSaving;
  final VoidCallback onSaved;

  const EditFeatureValueWidget(
      {super.key,
      required this.bloc,
      this.header,
      required this.onDiscard,
      this.onSaving,
      required this.onSaved});

  @override
  State<EditFeatureValueWidget> createState() => _EditFeatureValueWidgetState();
}

// what is wide enough to have the locked and retired status beside the values
const _twoColumnWidth = 900.0;
const _sideColumnWidth = 320.0;

class _EditFeatureValueWidgetState extends State<EditFeatureValueWidget> {
  bool sortToggle = true;
  int sortColumnIndex = 0;
  bool _isHistoryPresent = false;
  bool _saving = false;

  // these keep what is being typed when the page changes between one column and two
  final _valuesKey = GlobalKey();
  final _statusKey = GlobalKey();

  Future<void> _save(AppLocalizations l10n) async {
    final bloc = widget.bloc;
    final mrClient = bloc.mrClient;

    setState(() => _saving = true);
    final goAhead =
        await confirmRolloutImpact(mrClient, await bloc.rolloutImpact());
    // the page may have been left meanwhile, with what was changed on it given up
    if (!mounted) return;
    if (!goAhead) return setState(() => _saving = false);

    final saved = Completer<bool>();
    widget.onSaving?.call(saved.future);
    try {
      await bloc.saveFeatureValueUpdates();
    } catch (e, s) {
      saved.complete(false);
      // what was changed stays on the page. If it was refused as this page is too old, a message asks for a reload
      if (mrClient.adminUiLevelCheck.current == AdminUiReload.notNeeded) {
        await mrClient.dialogError(e, s);
      }
      if (mounted) setState(() => _saving = false);
      return;
    }

    saved.complete(true);
    mrClient.addSnackbar(Text(l10n.featureValueUpdated(
        bloc.feature.name.toUpperCase(),
        bloc.environmentFeatureValue.environmentName.toUpperCase())));
    if (mounted) widget.onSaved();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;

    return StreamBuilder<FeatureValue>(
        stream: widget.bloc.currentFv,
        initialData: widget.bloc.currentFv.valueOrNull,
        builder: (context, featureValueLatest) {
          if (!featureValueLatest.hasData) return const SizedBox.shrink();
          final roles = widget.bloc.environmentFeatureValue.roles;
          final canChangeValue = roles.canSetValue;
          final locked = featureValueLatest.data!.locked;
          final editable = !locked && canChangeValue;

          return Column(
            children: [
              Expanded(
                child: LayoutBuilder(builder: (context, constraints) {
                  final values = Column(
                    key: _valuesKey,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      if (locked) _lockedBanner(l10n),
                      _defaultValueCard(l10n),
                      _strategiesCard(
                          l10n, canChangeValue, editable, featureValueLatest),
                    ],
                  );
                  final status = Column(
                    key: _statusKey,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      _lockedCard(l10n),
                      _retiredCard(l10n, !locked && roles.canRetire),
                    ],
                  );
                  return SingleChildScrollView(
                      child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                        if (widget.header != null) widget.header!,
                        if (constraints.maxWidth >= _twoColumnWidth)
                          Row(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Expanded(child: values),
                              SizedBox(width: _sideColumnWidth, child: status),
                            ],
                          )
                        else ...[
                          status,
                          values,
                        ],
                        _historySection(l10n),
                        const SizedBox(height: 24.0),
                      ]));
                }),
              ),
              _unsavedBar(l10n),
            ],
          );
        });
  }

  Widget _unsavedBar(AppLocalizations l10n) {
    final roles = widget.bloc.environmentFeatureValue.roles;
    final canSave = roles.canSetValue ||
        roles.canRetire ||
        roles.contains(RoleType.LOCK) ||
        roles.contains(RoleType.UNLOCK);

    return StreamBuilder<bool>(
        stream: widget.bloc.isFeatureValueUpdatedStream,
        builder: (context, snapshot) {
          if (snapshot.data != true || !canSave) return const SizedBox.shrink();
          final palette = FeaturesPalette.of(context);
          return Container(
            decoration: BoxDecoration(
                color: palette.lockedBack,
                border: Border(top: BorderSide(color: palette.border))),
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
            child: Row(children: [
              Expanded(
                  child: Text(l10n.unsavedChanges,
                      style: TextStyle(
                          color: palette.lockedText,
                          fontWeight: FontWeight.w600))),
              const SizedBox(width: 8),
              FHTestId('feature-value-cancel',
                  child: TextButton(
                      onPressed: _saving ? null : widget.onDiscard,
                      child: Text(l10n.discardChanges))),
              const SizedBox(width: 8),
              FHTestId('feature-value-save',
                  child: FilledButton(
                      onPressed: _saving || !widget.bloc.isValid
                          ? null
                          : () => _save(l10n),
                      child: Text(l10n.save))),
            ]),
          );
        });
  }

  Widget _card(Widget child) => Card(
        elevation: 0,
        color: FeaturesPalette.of(context).card,
        shape: RoundedRectangleBorder(
            side: BorderSide(color: FeaturesPalette.of(context).border),
            borderRadius: FHRadius.medium),
        child: Padding(padding: const EdgeInsets.all(16.0), child: child),
      );

  Widget _heading(String text, {String? info}) => Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(child: Text(text, style: _headingStyle)),
          if (info != null) ...[
            const SizedBox(width: 4.0),
            FHInfoCardWidget(message: info),
          ],
        ],
      );

  TextStyle get _headingStyle => Theme.of(context)
      .textTheme
      .titleSmall!
      .copyWith(fontWeight: FontWeight.w600);

  Widget _lockedBanner(AppLocalizations l10n) {
    final palette = FeaturesPalette.of(context);
    return Container(
      margin: const EdgeInsets.fromLTRB(4, 4, 4, 4),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
          color: palette.lockedBack, borderRadius: FHRadius.medium),
      child: Row(children: [
        Icon(Icons.lock_outline, size: 18, color: palette.lockedText),
        const SizedBox(width: 8),
        Expanded(
            child: Text(l10n.lockedValueBanner,
                style: TextStyle(color: palette.lockedText))),
      ]),
    );
  }

  Widget _lockedCard(AppLocalizations l10n) => _card(Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _heading(l10n.lockedStatus, info: l10n.lockedStatusInfo),
          const SizedBox(height: 8.0),
          LockUnlockSwitch(
            environmentFeatureValue: widget.bloc.environmentFeatureValue,
            fvBloc: widget.bloc,
          ),
        ],
      ));

  Widget _retiredCard(AppLocalizations l10n, bool editable) => _card(Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _heading(l10n.retiredStatus, info: l10n.retiredStatusInfo),
          RetireFeatureValueCheckboxWidget(
              environmentFeatureValue: widget.bloc.environmentFeatureValue,
              fvBloc: widget.bloc,
              editable: editable,
              retired: widget.bloc.currentFeatureValue.retired == true),
          const SizedBox(height: 8.0),
          FeatureValueUpdatedByCell(strBloc: widget.bloc),
        ],
      ));

  Widget _defaultValueCard(AppLocalizations l10n) => _card(Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _heading(l10n.defaultValue),
          const SizedBox(height: 8.0),
          StrategyCard(
              strBloc: widget.bloc,
              featureValueType: widget.bloc.feature.valueType),
        ],
      ));

  /// the strategies, in the order they are checked
  Widget _strategiesCard(AppLocalizations l10n, bool canChangeValue,
      bool editable, AsyncSnapshot<FeatureValue> featureValueLatest) {
    final groupStrategies =
        featureValueLatest.data!.featureGroupStrategies ?? [];

    return _card(Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          spacing: 8.0,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            _heading(l10n.strategyVariations,
                info: l10n.strategyVariationsInfo),
            if (editable) AddStrategyButton(bloc: widget.bloc),
          ],
        ),
        StreamBuilder<List<RolloutStrategy>>(
            stream: widget.bloc.strategies,
            builder: (context, strategiesLatest) {
              final strategies = strategiesLatest.data ?? [];
              if (strategies.isEmpty) return Text(l10n.noStrategiesSet);
              return buildReorderableListView([
                for (final strategy in strategies)
                  StrategyCard(
                      key: ValueKey(strategy.id ?? strategy.name),
                      strBloc: widget.bloc,
                      rolloutStrategy: strategy,
                      featureValueType: widget.bloc.feature.valueType),
              ], featureValueLatest, canChangeValue, widget.bloc,
                  strategiesLatest: strategiesLatest);
            }),
        const SizedBox(height: 24.0),
        ...applicationStrategies(
            l10n, canChangeValue, editable, featureValueLatest),
        const SizedBox(height: 24.0),
        ...portfolioStrategies(
            l10n, canChangeValue, editable, featureValueLatest),
        const SizedBox(height: 24.0),
        _heading(l10n.groupStrategyVariations,
            info: l10n.groupStrategyVariationsInfo),
        if (groupStrategies.isEmpty) Text(l10n.noGroupStrategiesSet),
        for (var groupStrategy in groupStrategies)
          StrategyCard(
              groupRolloutStrategy: groupStrategy,
              strBloc: widget.bloc,
              featureValueType: widget.bloc.feature.valueType),
      ],
    ));
  }

  Widget _historySection(AppLocalizations l10n) => Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          TextButton(
              onPressed: () {
                if (_isHistoryPresent) {
                  widget.bloc.clearHistory();
                } else {
                  widget.bloc.getHistory();
                }
                setState(() => _isHistoryPresent = !_isHistoryPresent);
              },
              child: Text(
                  _isHistoryPresent ? l10n.hideHistory : l10n.showHistory)),
          history(l10n),
        ],
      );

  StreamBuilder<FeatureHistoryItem?> history(AppLocalizations l10n) {
    return StreamBuilder<FeatureHistoryItem?>(
        stream: widget.bloc.featureHistoryListSource,
        builder: (context, snapshot) {
          if (snapshot.hasData) {
            FeatureHistoryItem item = snapshot.data!;
            return Column(
              crossAxisAlignment:
              CrossAxisAlignment.start,
              children: [
                Padding(
                  padding: const EdgeInsets.all(8.0),
                  child: Text(l10n.showingLast20,
                      style:
                      Theme.of(context).textTheme.bodySmall),
                ),
                Card(
                    child: SingleChildScrollView(
                      scrollDirection: Axis.horizontal,
                      child: SelectionArea(
                        child: DataTable(
                          dataRowMinHeight: 36,
                          dataRowMaxHeight: double.infinity,
                          showCheckboxColumn: false,
                          sortAscending: sortToggle,
                          sortColumnIndex: sortColumnIndex,
                          columns: [
                            DataColumn(
                                label: Text(l10n.historyColumnTimestamp),
                                onSort:
                                    (columnIndex, ascending) {
                                  onSortColumn(
                                      snapshot.data!.history,
                                      columnIndex,
                                      ascending);
                                }),
                            DataColumn(
                                label: Text(l10n.historyColumnName),
                                onSort:
                                    (columnIndex, ascending) {
                                  onSortColumn(
                                      snapshot.data!.history,
                                      columnIndex,
                                      ascending);
                                }),
                            DataColumn(
                                label: Text(l10n.historyColumnEmail),
                                onSort:
                                    (columnIndex, ascending) {
                                  onSortColumn(
                                      snapshot.data!.history,
                                      columnIndex,
                                      ascending);
                                }),
                            DataColumn(
                              label: Text(l10n.historyColumnType),
                              onSort:
                                  (columnIndex, ascending) {
                                onSortColumn(
                                    snapshot.data!.history,
                                    columnIndex,
                                    ascending);
                              },
                            ),
                            DataColumn(
                              label: Text(l10n.historyColumnDefaultValue),
                              onSort:
                                  (columnIndex, ascending) {
                                onSortColumn(
                                    snapshot.data!.history,
                                    columnIndex,
                                    ascending);
                              },
                            ),
                            DataColumn(
                              label: Text(l10n.historyColumnLocked),
                              onSort:
                                  (columnIndex, ascending) {
                                onSortColumn(
                                    snapshot.data!.history,
                                    columnIndex,
                                    ascending);
                              },
                            ),
                            DataColumn(
                              label: Text(l10n.historyColumnRetired),
                              onSort:
                                  (columnIndex, ascending) {
                                onSortColumn(
                                    snapshot.data!.history,
                                    columnIndex,
                                    ascending);
                              },
                            ),
                            DataColumn(
                              label: Text(l10n.historyColumnRolloutStrategies),
                            ),
                          ],
                          rows: [
                            for (FeatureHistoryValue value
                            in item.history)
                              DataRow(cells: [
                                DataCell(Text(DateFormat(
                                    'yyyy-MM-dd HH:mm:ss')
                                    .format(value.when_))),
                                DataCell(
                                  Text(value.who.name),
                                ),
                                DataCell(
                                  Text(value.who.type ==
                                      PersonType.person
                                      ? value.who.email ?? ''
                                      : ''),
                                ),
                                DataCell(Text(
                                    value.who.type ==
                                        PersonType.person
                                        ? l10n.historyTypeUser
                                        : l10n.historyTypeServiceAccount)),
                                DataCell(ConstrainedBox(
                                  constraints:
                                  const BoxConstraints(
                                      maxWidth: 300),
                                  child: Text(
                                      value.value.toString()),
                                )),
                                DataCell(Text(value.locked
                                    ? "true"
                                    : 'false')),
                                DataCell(Text(value.retired
                                    ? "true"
                                    : 'false')),
                                DataCell(Column(
                                  mainAxisAlignment:
                                  MainAxisAlignment.start,
                                  crossAxisAlignment:
                                  CrossAxisAlignment
                                      .start,
                                  children: [
                                    for (var i in value
                                        .rolloutStrategies)
                                      ConstrainedBox(
                                        constraints:
                                        const BoxConstraints(
                                            maxWidth:
                                            500),
                                        child: Wrap(
                                          crossAxisAlignment:
                                          WrapCrossAlignment
                                              .center,
                                          children: [
                                            Text(
                                                '${i.name} = ${i.value}'),
                                            TextButton(
                                                onPressed: () =>
                                                    showDialog(
                                                        context:
                                                        context,
                                                        builder:
                                                            (_) {
                                                          return AlertDialog(
                                                              content: Column(
                                                                crossAxisAlignment: CrossAxisAlignment.start,
                                                                mainAxisSize: MainAxisSize.min,
                                                                children: [
                                                                  Text(
                                                                    l10n.strategyRules,
                                                                    style: Theme.of(context).textTheme.titleLarge,
                                                                  ),
                                                                  if (i.attributes != null) FHSelectableText('${i.attributes?.join("\n")}'),
                                                                  const SizedBox(
                                                                    height: 16.0,
                                                                  ),
                                                                  if (i.percentage != null)
                                                                    Text(
                                                                      l10n.percentageRollout,
                                                                      style: Theme.of(context).textTheme.titleLarge,
                                                                    ),
                                                                  if (i.percentage != null) Text('${i.percentage! / 10000}'),
                                                                ],
                                                              ),
                                                              actions: <Widget>[
                                                                FHFlatButton(
                                                                  title: l10n.ok,
                                                                  onPressed: () {
                                                                    Navigator.pop(context);
                                                                  },
                                                                )
                                                              ]);
                                                        }),
                                                child:
                                                Text(
                                                    l10n.moreDetails))
                                          ],
                                        ),
                                      )
                                  ],
                                )),
                              ])
                          ],
                        ),
                      ),
                    ))
              ],
            );
          } else {
            return const SizedBox.shrink();
          }
        });
  }

  List<Widget> applicationStrategies(AppLocalizations l10n, bool canChangeValue, bool editable, AsyncSnapshot<FeatureValue> featureValueLatest) {
    return [
      _heading(l10n.applicationStrategyVariations,
          info:
                  '${l10n.applicationStrategyVariationsInfo}\n\n${l10n.applicationStrategyOverrideInfo}'),
      StreamBuilder<
          List<RolloutStrategyInstance>>(
          stream:
          widget.bloc.applicationStrategies,
          builder: (context, snapshot) {
            if (snapshot.hasData &&
                snapshot.data != null &&
                snapshot.data!.isNotEmpty) {
              final strategyWidgets = snapshot.data!
                  .map((strategy) => StrategyCard(
                      key: ValueKey(strategy.strategyId),
                      strBloc: widget.bloc,
                      applicationRolloutStrategy: strategy,
                      featureValueType: widget.bloc.feature.valueType))
                  .toList();
              return buildReorderableListView(
                  strategyWidgets,
                  featureValueLatest,
                  canChangeValue,
                  widget.bloc,
                  appStrategiesLatest:
                  snapshot);
            }
            return Text(
                l10n.noApplicationStrategiesSet);
          }),
      if (editable)
        TextButton(
            onPressed: () => widget.bloc
                .getApplicationStrategies(),
            child: Text(
                l10n.showAvailableAppStrategies)),
      StreamBuilder<
          List<
              ListApplicationRolloutStrategyItem>>(
          stream: widget.bloc
              .availableApplicationStrategies,
          builder: (context, snapshot) {
            if (snapshot.hasData &&
                snapshot.data != null &&
                snapshot.data!.isNotEmpty) {
              return Row(
                mainAxisAlignment:
                MainAxisAlignment.start,
                children: [
                  ApplicationStrategiesDropDown(
                    strategies: snapshot.data!,
                    bloc: widget.bloc,
                  ),
                  const SizedBox(
                    width: 8.0,
                  ),
                  TextButton.icon(
                      icon:
                      const Icon(Icons.add),
                      label: Text(
                          l10n.addApplicationStrategy),
                      onPressed: () => {
                        widget.bloc
                            .addApplicationStrategy()
                      }),
                ],
              );
            } else {
              return const SizedBox.shrink();
            }
          })
    ];
  }

  List<Widget> portfolioStrategies(AppLocalizations l10n, bool canChangeValue, bool editable, AsyncSnapshot<FeatureValue> featureValueLatest) {
    return [
      _heading(l10n.portfolioStrategyVariations,
          info:
                  '${l10n.portfolioStrategyVariationsInfo}\n\n${l10n.portfolioStrategyOverrideInfo}'),
      StreamBuilder<
          List<RolloutStrategyInstance>>(
          stream:
          widget.bloc.portfolioStrategies,
          builder: (context, snapshot) {
            if (snapshot.hasData &&
                snapshot.data != null &&
                snapshot.data!.isNotEmpty) {
              final strategyWidgets = snapshot.data!
                  .map((strategy) => StrategyCard(
                      key: ValueKey(strategy.strategyId),
                      strBloc: widget.bloc,
                      portfolioRolloutStrategy: strategy,
                      featureValueType: widget.bloc.feature.valueType))
                  .toList();
              return buildReorderableListView(
                  strategyWidgets,
                  featureValueLatest,
                  canChangeValue,
                  widget.bloc,
                  portfolioStrategiesLatest:
                  snapshot);
            }
            return Text(
                l10n.noPortfolioStrategiesSet);
          }),
      if (editable)
        TextButton(
            onPressed: () => widget.bloc
                .getPortfolioStrategies(),
            child: Text(
                l10n.showAvailablePortfolioStrategies)),
      StreamBuilder<
          List<
              ListPortfolioRolloutStrategyItem>>(
          stream: widget.bloc
              .availablePortfolioStrategies,
          builder: (context, snapshot) {
            if (snapshot.hasData &&
                snapshot.data != null &&
                snapshot.data!.isNotEmpty) {
              return Row(
                mainAxisAlignment:
                MainAxisAlignment.start,
                children: [
                  PortfolioStrategiesDropDown(
                    strategies: snapshot.data!,
                    bloc: widget.bloc,
                  ),
                  const SizedBox(
                    width: 8.0,
                  ),
                  TextButton.icon(
                      icon:
                      const Icon(Icons.add),
                      label: Text(
                          l10n.addPortfolioStrategy),
                      onPressed: () => {
                        widget.bloc
                            .addPortfolioStrategy()
                      }),
                ],
              );
            } else {
              return const SizedBox.shrink();
            }
          })
    ];
  }

  ReorderableListView buildReorderableListView(
      List<Widget> widgets,
      AsyncSnapshot<FeatureValue> featureValueLatest,
      bool canChangeValue,
      EditingFeatureValueBloc bloc,
      {AsyncSnapshot<List<RolloutStrategy>>? strategiesLatest,
      AsyncSnapshot<List<RolloutStrategyInstance>>? appStrategiesLatest,
      AsyncSnapshot<List<RolloutStrategyInstance>>? portfolioStrategiesLatest
      }) {
    return ReorderableListView(
      shrinkWrap: true,
      buildDefaultDragHandles: false,
      children: <Widget>[
        for (Widget wid in widgets)
          ReorderableDragStartListener(
              key: wid.key!,
              enabled: !featureValueLatest.data!.locked && canChangeValue,
              index: widgets.indexOf(wid),
              child: wid)
      ],
      // newIndex is the item's place once it has been taken out of the list
      onReorderItem: (int oldIndex, int newIndex) {
        if (strategiesLatest != null) {
          final items = strategiesLatest.data![oldIndex];

          strategiesLatest.data!
            ..removeWhere((element) => element.id == items.id)
            ..insert(newIndex, items);

          widget.bloc.updateStrategyValue();
        } else if (appStrategiesLatest != null) {
          final items = appStrategiesLatest.data![oldIndex];

          appStrategiesLatest.data!
            ..removeWhere((element) => element.strategyId == items.strategyId)
            ..insert(newIndex, items);

          widget.bloc.updateApplicationStrategyValue();
        } else if (portfolioStrategiesLatest != null) {
          final items = portfolioStrategiesLatest.data![oldIndex];
          portfolioStrategiesLatest.data!
              ..removeWhere((el) => el.strategyId == items.strategyId)
              ..insert(newIndex, items);
          widget.bloc.updatePortfolioStrategyValue();
        }
      },
    );
  }

  void onSortColumn(List<FeatureHistoryValue> featureHistoryValue,
      int columnIndex, bool ascending) {
    setState(() {
      if (columnIndex == 0) {
        if (ascending) {
          featureHistoryValue.sort((a, b) {
            return a.when_.compareTo(b.when_);
          });
        } else {
          featureHistoryValue.sort((a, b) {
            return b.when_.compareTo(a.when_);
          });
        }
      }
      if (columnIndex == 1) {
        if (ascending) {
          featureHistoryValue.sort((a, b) =>
              a.who.name.toLowerCase().compareTo(b.who.name.toLowerCase()));
        } else {
          featureHistoryValue.sort((a, b) =>
              b.who.name.toLowerCase().compareTo(a.who.name.toLowerCase()));
        }
      }
      if (columnIndex == 2) {
        if (ascending) {
          featureHistoryValue.sort((a, b) =>
              a.who.email!.toLowerCase().compareTo(b.who.email!.toLowerCase()));
        } else {
          featureHistoryValue.sort((a, b) =>
              b.who.email!.toLowerCase().compareTo(a.who.email!.toLowerCase()));
        }
      }
      if (columnIndex == 3) {
        if (ascending) {
          featureHistoryValue.sort((a, b) => a.who.type
              .toString()
              .toLowerCase()
              .compareTo(b.who.type.toString().toLowerCase()));
        } else {
          featureHistoryValue.sort((a, b) => b.who.type
              .toString()
              .toLowerCase()
              .compareTo(a.who.type.toString().toLowerCase()));
        }
      }
      if (columnIndex == 4) {
        if (ascending) {
          featureHistoryValue.sort((a, b) => a.value
              .toString()
              .toLowerCase()
              .compareTo(b.value.toString().toLowerCase()));
        } else {
          featureHistoryValue.sort((a, b) => b.value
              .toString()
              .toLowerCase()
              .compareTo(a.value.toString().toLowerCase()));
        }
      }
      if (columnIndex == 5) {
        if (ascending) {
          featureHistoryValue.sort((a, b) =>
              a.locked.toString().compareTo(b.locked.toString().toLowerCase()));
        } else {
          featureHistoryValue.sort((a, b) =>
              b.locked.toString().compareTo(a.locked.toString().toLowerCase()));
        }
      }
      if (columnIndex == 6) {
        if (ascending) {
          featureHistoryValue.sort((a, b) => a.retired
              .toString()
              .compareTo(b.retired.toString().toLowerCase()));
        } else {
          featureHistoryValue.sort((a, b) => b.retired
              .toString()
              .compareTo(a.retired.toString().toLowerCase()));
        }
      }
      if (sortColumnIndex == columnIndex) {
        sortToggle = !sortToggle;
      }
      sortColumnIndex = columnIndex;
    });
  }
}
