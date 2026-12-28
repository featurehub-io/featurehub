import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_accent.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/feature-groups/boolean_value_container_widget.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_group_bloc.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_group_strategy_provider.dart';
import 'package:open_admin_app/widgets/feature-groups/features_drop_down.dart';
import 'package:open_admin_app/widgets/feature-groups/json_value_container_widget.dart';
import 'package:open_admin_app/widgets/feature-groups/number_value_container_widget.dart';
import 'package:open_admin_app/widgets/feature-groups/string_value_container_widget.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/individual_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editing_widget.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_impact.dart';
import 'package:openapi_dart_common/openapi.dart';

class FeatureGroupSettingsRoute extends StatefulWidget {
  const FeatureGroupSettingsRoute({super.key});

  @override
  State<FeatureGroupSettingsRoute> createState() =>
      _FeatureGroupSettingsRouteState();
}

class _FeatureGroupSettingsRouteState extends State<FeatureGroupSettingsRoute> {
  @override
  void initState() {
    super.initState();
  }

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<FeatureGroupBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    return Padding(
      padding: const EdgeInsets.all(16.0),
      child: SingleChildScrollView(
        child: Column(children: [
          StreamBuilder<FeatureGroup>(
              stream: bloc.featureGroupStream,
              builder: (context, snapshot) {
                if (snapshot.connectionState == ConnectionState.waiting) {
                  return const FHLoadingIndicator();
                } else if (snapshot.connectionState == ConnectionState.active ||
                    snapshot.connectionState == ConnectionState.done) {
                  if (snapshot.hasError) {
                    return FHLoadingError(error: snapshot.error);
                  } else if (snapshot.hasData) {
                    return Column(
                      children: [
                        Row(
                          children: [
                            FHSelectableText.rich(TextSpan(
                                style: DefaultTextStyle.of(context).style,
                                children: [
                                  TextSpan(
                                    text: l10n.groupPrefix,
                                  ),
                                  TextSpan(
                                    text: snapshot.data!.name,
                                    style: const TextStyle(
                                        fontSize: 14,
                                        fontWeight: FontWeight.bold),
                                  ),
                                ])),
                            const SizedBox(width: 16.0),
                            StreamBuilder<List<Application>>(
                                stream: bloc.featureGroupsBloc
                                    .currentApplicationsStream,
                                builder: (context, snapshot) {
                                  if (snapshot.hasData &&
                                      snapshot.data!.isNotEmpty) {
                                    return FHSelectableText.rich(TextSpan(
                                        style:
                                            DefaultTextStyle.of(context).style,
                                        children: [
                                          TextSpan(
                                            text: AppLocalizations.of(context)!
                                                .applicationPrefix,
                                          ),
                                          TextSpan(
                                            text: snapshot.data
                                                ?.firstWhere((app) =>
                                                    app.id ==
                                                    bloc.applicationId)
                                                .name,
                                            style: const TextStyle(
                                                fontSize: 14,
                                                fontWeight: FontWeight.bold),
                                          ),
                                        ]));
                                  } else {
                                    return const SizedBox.shrink();
                                  }
                                }),
                            const SizedBox(
                              width: 16.0,
                            ),
                            FHSelectableText.rich(TextSpan(
                                style: DefaultTextStyle.of(context).style,
                                children: [
                                  TextSpan(
                                    text: l10n.environmentPrefix,
                                  ),
                                  TextSpan(
                                    text: bloc.featureGroupStream.value
                                        .environmentName,
                                    style: const TextStyle(
                                        fontSize: 14,
                                        fontWeight: FontWeight.bold),
                                  ),
                                ])),
                          ],
                        ),
                        const SizedBox(
                          height: 8.0,
                        ),
                        const FHPageDivider(),
                        const SizedBox(
                          height: 8.0,
                        ),
                        StreamBuilder(
                            stream: bloc.featureGroupsBloc.envRoleTypeStream,
                            builder: (context, snapshot) {
                              if (snapshot.hasData &&
                                  snapshot.data!
                                      .contains(RoleType.CHANGE_VALUE)) {
                                return StreamBuilder<bool>(
                                    stream: bloc.isGroupUpdatedStream,
                                    builder: (context, snapshot) {
                                      if (snapshot.hasData && snapshot.data!) {
                                        return OverflowBar(
                                          alignment: MainAxisAlignment.end,
                                          children: [
                                            FHFlatButtonTransparent(
                                              title: l10n.cancel,
                                              keepCase: true,
                                              onPressed: () {
                                                ManagementRepositoryClientBloc
                                                    .router
                                                    .navigateTo(
                                                        '/feature-groups');
                                              },
                                            ),
                                            FHFlatButtonAccent(
                                              title: l10n.applyAllChanges,
                                              keepCase: true,
                                              onPressed: () async {
                                                if (!await confirmRolloutImpact(
                                                    bloc.featureGroupsBloc
                                                        .mrClient,
                                                    await bloc
                                                        .rolloutImpact())) {
                                                  return;
                                                }
                                                try {
                                                  await bloc
                                                      .saveFeatureGroupUpdates();
                                                } catch (e, s) {
                                                  final locked =
                                                      e is ApiException &&
                                                          e.code == 409;
                                                  await bloc.featureGroupsBloc
                                                      .mrClient
                                                      .dialogError(e, s,
                                                          messageTitle: locked
                                                              ? l10n
                                                                  .featureGroupLockedTitle
                                                              : null,
                                                          messageBody: locked
                                                              ? l10n
                                                                  .featureGroupLockedMessage(
                                                                      e.message ??
                                                                          '')
                                                              : '',
                                                          showDetails: !locked);
                                                  return;
                                                }
                                                bloc.featureGroupsBloc.mrClient
                                                    .addSnackbar(Text(l10n
                                                        .featureGroupSettingsUpdated(
                                                            bloc.featureGroupStream
                                                                .value.name)));
                                              },
                                            )
                                          ],
                                        );
                                      } else {
                                        return const SizedBox.shrink();
                                      }
                                    });
                              } else {
                                return Text(l10n.noPermissions);
                              }
                            }),
                        const SizedBox(height: 32.0),
                        Row(children: [
                          Expanded(
                            child: Container(
                              decoration: BoxDecoration(
                                  border: Border(
                                      right: BorderSide(
                                          color: Theme.of(context)
                                              .colorScheme
                                              .onPrimaryContainer,
                                          width: 0.5))),
                              child: _FeaturesSettings(
                                featureGroup: snapshot.data!,
                                bloc: bloc,
                              ),
                            ),
                          ),
                          Expanded(
                            child: _StrategySettings(
                              featureGroup: snapshot.data!,
                              bloc: bloc,
                            ),
                          )
                        ]),
                      ],
                    );
                  }
                }
                return const SizedBox.shrink();
              }),
        ]),
      ),
    );
  }
}

class _StrategySettings extends StatelessWidget {
  final FeatureGroup featureGroup;
  final FeatureGroupBloc bloc;
  const _StrategySettings({required this.featureGroup, required this.bloc});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    bool editable = bloc.featureGroupsBloc.envRoleTypeStream.value
        .contains(RoleType.CHANGE_VALUE);
    return StreamBuilder<GroupRolloutStrategy?>(
        stream: bloc.strategyStream,
        builder: (context, snapshot) {
          if (snapshot.hasData) {
            return Column(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                TextButton.icon(
                    label: Text(snapshot.data!.name),
                    icon: const Icon(Icons.call_split_outlined),
                    onPressed: () => showDialog(
                        context: context,
                        builder: (_) {
                          return AlertDialog(
                              title: Text(editable
                                  ? l10n.editSplitTargetingRules
                                  : l10n.viewSplitTargetingRules),
                              content: BlocProvider.builder(
                                creator: (c, b) {
                                  var rs = snapshot.data!;
                                  return StrategyEditorBloc(rs.toEditing(),
                                      GroupRolloutStrategyProvider(bloc));
                                },
                                builder: (c, b) => StrategyEditingWidget(
                                    bloc: b, editable: true),
                              ));
                        })),
                const SizedBox(height: 8.0),
                if (editable)
                  TextButton.icon(
                    onPressed: () {
                      bloc.removeStrategy(snapshot.data!);
                    },
                    icon: const Icon(
                      Icons.cancel,
                    ),
                    label: Text(l10n.removeStrategy),
                  )
              ],
            );
          } else {
            return TextButton.icon(
                label: Text(l10n.addRolloutStrategy),
                icon: const Icon(Icons.call_split_outlined),
                onPressed: editable
                    ? () => showDialog(
                        context: context,
                        builder: (_) {
                          return AlertDialog(
                              title: Text(editable
                                  ? l10n.editSplitTargetingRules
                                  : l10n.viewSplitTargetingRules),
                              content: BlocProvider.builder(
                                creator: (c, b) => StrategyEditorBloc(
                                    EditingRolloutStrategy.newStrategy(),
                                    GroupRolloutStrategyProvider(bloc)),
                                builder: (c, b) => StrategyEditingWidget(
                                    bloc: b, editable: true),
                              ));
                        })
                    : null);
          }
        });
  }
}

class _FeaturesSettings extends StatelessWidget {
  final FeatureGroup featureGroup;
  final FeatureGroupBloc bloc;
  const _FeaturesSettings({required this.featureGroup, required this.bloc});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    var editable = bloc.featureGroupsBloc.envRoleTypeStream.value
        .contains(RoleType.CHANGE_VALUE);
    return Column(
      mainAxisSize: MainAxisSize.max,
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        Text(l10n.featuresList, style: Theme.of(context).textTheme.titleMedium),
        const SizedBox(height: 16),
        if (editable)
          Row(
            mainAxisAlignment: MainAxisAlignment.start,
            children: [
              StreamBuilder<List<FeatureGroupFeature>>(
                  stream: bloc.availableFeaturesStream,
                  builder: (context, snapshot) {
                    if (snapshot.hasData && snapshot.data!.isNotEmpty) {
                      return Expanded(
                        child: FeaturesDropDown(
                            features: snapshot.data!, bloc: bloc),
                      );
                    } else {
                      return const SizedBox.shrink();
                    }
                  }),
              const SizedBox(
                width: 8.0,
              ),
              TextButton.icon(
                  icon: const Icon(Icons.add),
                  label: Text(l10n.addFeature),
                  onPressed: () => {_addFeatureToGroup(bloc)}),
            ],
          ),
        const SizedBox(height: 8.0),
        StreamBuilder<List<FeatureGroupFeature>>(
            stream: bloc.groupFeaturesStream,
            builder: (context, snapshot) {
              if (snapshot.hasData && snapshot.data!.isNotEmpty) {
                return Column(
                  children: [
                    for (FeatureGroupFeature feature in snapshot.data!)
                      Padding(
                        padding: const EdgeInsets.fromLTRB(6.0, 8.0, 8.0, 8.0),
                        child: Card(
                          elevation: 0,
                          shape: RoundedRectangleBorder(
                            side: BorderSide(
                              color: Theme.of(context).colorScheme.outlineVariant,
                            ),
                            borderRadius:
                                FHRadius.medium,
                          ),
                          child: Padding(
                            padding: const EdgeInsets.all(8.0),
                            child: SizedBox(
                              height: 42,
                              child: Row(
                                mainAxisAlignment:
                                    MainAxisAlignment.spaceBetween,
                                children: [
                                  Row(
                                    children: [
                                      Text(feature.name),
                                      const SizedBox(width: 8.0),
                                      FeatureValueContainer(
                                          bloc: bloc, feature: feature),
                                      if (feature.locked)
                                        Tooltip(
                                            message:
                                                AppLocalizations.of(context)!
                                                    .featureValueLocked,
                                            child: Icon(Icons.lock_outline,
                                                size: 14.0,
                                                color: Theme.of(context)
                                                    .iconTheme
                                                    .color
                                                    ?.withAlpha(204))),
                                    ],
                                  ),
                                  if (editable)
                                    IconButton(
                                        tooltip: AppLocalizations.of(context)!.removeNamed(feature.name),
                                        onPressed: () {
                                          bloc.removeFeatureFromGroup(feature);
                                        },
                                        icon: const Icon(
                                            Icons.delete_forever_sharp),
                                        color: Theme.of(context)
                                            .colorScheme
                                            .primary)
                                ],
                              ),
                            ),
                          ),
                        ),
                      ),
                  ],
                );
              } else {
                return const SizedBox.shrink();
              }
            })
      ],
    );
  }

  void _addFeatureToGroup(FeatureGroupBloc bloc) {
    bloc.addFeatureToGroup();
  }
}

class FeatureValueContainer extends StatelessWidget {
  final FeatureGroupFeature feature;
  final FeatureGroupBloc bloc;

  const FeatureValueContainer(
      {super.key, required this.bloc, required this.feature});

  @override
  Widget build(BuildContext context) {
    final editable = bloc.featureGroupsBloc.envRoleTypeStream.value
        .contains(RoleType.CHANGE_VALUE);
    switch (feature.type) {
      case FeatureValueType.STRING:
        return EditFeatureGroupStringValueContainer(
          editable: editable,
          feature: feature,
          bloc: bloc,
        );
      case FeatureValueType.BOOLEAN:
        return EditFeatureGroupBooleanValueWidget(
          editable: editable,
          feature: feature,
          bloc: bloc,
        );
      case FeatureValueType.NUMBER:
        return EditFeatureGroupNumberValueContainer(
          editable: editable,
          feature: feature,
          bloc: bloc,
        );
      case FeatureValueType.JSON:
        return EditFeatureGroupJsonValueContainer(
          editable: editable,
          feature: feature,
          bloc: bloc,
        );
    }
  }
}
