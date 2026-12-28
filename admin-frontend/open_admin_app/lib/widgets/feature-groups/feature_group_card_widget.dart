import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_groups_bloc.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_impact.dart';
import 'feature_group_delete_dialog_widget.dart';
import 'feature_group_update_dialog_widget.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

class FeatureGroupCard extends StatelessWidget {
  final FeatureGroupListGroup featureGroup;
  final FeatureGroupsBloc bloc;

  const FeatureGroupCard({
    super.key,
    required this.featureGroup,
    required this.bloc,
  });

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.all(8.0),
      child: Card(
        child: InkWell(
          mouseCursor: SystemMouseCursors.click,
          borderRadius: FHRadius.small,
          onTap: () {
            navigateToEditFeatureGroupSettingsPage(bloc, featureGroup, context);
          },
          child: Column(
            children: [
              SizedBox(
                width: 240,
                height: 100,
                child: Padding(
                  padding:
                      const EdgeInsets.only(left: 16.0, bottom: 8, top: 8.0),
                  child: Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Container(
                        constraints: const BoxConstraints(maxWidth: 150),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          mainAxisAlignment: MainAxisAlignment.start,
                          children: [
                            Text(featureGroup.name,
                                maxLines: 2,
                                style: Theme.of(context).textTheme.bodyLarge),
                            const SizedBox(height: 4.0),
                            Text(featureGroup.description,
                                maxLines: 2,
                                overflow: TextOverflow.ellipsis,
                                style: Theme.of(context)
                                    .textTheme
                                    .bodySmall
                                    ?.copyWith(
                                      color: Theme.of(context)
                                          .textTheme
                                          .bodySmall
                                          ?.color
                                          ?.withAlpha(128),
                                    )),
                          ],
                        ),
                      ),
                      StreamBuilder<List<RoleType>>(
                          stream: bloc.envRoleTypeStream,
                          builder: (context, snapshot) {
                            if (snapshot.data != null &&
                                (snapshot.data!
                                        .contains(RoleType.CHANGE_VALUE) ==
                                    true)) {
                              return _PopUpGroupAdminMenu(
                                bloc: bloc,
                                featureGroup: featureGroup,
                              );
                            } else {
                              return const SizedBox();
                            }
                          })
                    ],
                  ),
                ),
              ),
              SizedBox(
                  width: 240,
                  height: 76,
                  child: Padding(
                    padding: const EdgeInsets.only(
                        left: 16.0, bottom: 8, right: 16.0),
                    child: Column(
                      children: [
                        const Divider(),
                        const SizedBox(height: 4.0),
                        FeaturesCounter(
                          counter: featureGroup.features.length,
                          featureGroup: featureGroup,
                        )
                      ],
                    ),
                  ))
            ],
          ),
        ),
      ),
    );
  }
}

class _PopUpGroupAdminMenu extends StatelessWidget {
  final FeatureGroupsBloc bloc;
  final FeatureGroupListGroup featureGroup;
  const _PopUpGroupAdminMenu({required this.bloc, required this.featureGroup});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return PopupMenuButton(
      splashRadius: 20,
      tooltip: l10n.showMore,
      icon: const Icon(
        Icons.more_vert,
        size: 22.0,
      ),
      onSelected: (value) async {
        if (value == 'edit') {
          bloc.mrClient.addOverlay(
              (BuildContext context) => FeatureGroupUpdateDialogWidget(
                    bloc: bloc,
                    featureGroup: featureGroup,
                  ));
        }
        if (value == 'delete') {
          final impact = await RolloutImpactChecker(bloc.mrClient.apiClient)
              .deletingGroup(featureGroup.environmentId, featureGroup.id);
          // they have gone to another page meanwhile
          if (!context.mounted) return;
          bloc.mrClient.addOverlay((BuildContext context) {
            return FeatureGroupDeleteDialogWidget(
              bloc: bloc,
              featureGroup: featureGroup,
              impact: impact,
            );
          });
        }
        if (value == 'manage' && context.mounted) {
          navigateToEditFeatureGroupSettingsPage(bloc, featureGroup, context);
        }
      },
      itemBuilder: (BuildContext context) {
        var items = <PopupMenuItem>[
          PopupMenuItem(
              value: 'manage',
              child: Text(l10n.manageGroup,
                  style: Theme.of(context).textTheme.bodyMedium)),
          PopupMenuItem(
              value: 'edit',
              child: Text(l10n.edit,
                  style: Theme.of(context).textTheme.bodyMedium)),
          PopupMenuItem(
              value: 'delete',
              child: Text(l10n.delete,
                  style: Theme.of(context).textTheme.bodyMedium)),
        ];
        return items;
      },
    );
  }
}

void navigateToEditFeatureGroupSettingsPage(FeatureGroupsBloc bloc,
    FeatureGroupListGroup featureGroup, BuildContext context) {
  ManagementRepositoryClientBloc.router
      .navigateTo('/edit-feature-group-strategy-values', params: {
    'appid': [bloc.appId ?? ""],
    'envid': [bloc.currentEnvId ?? ""],
    'groupid': [featureGroup.id]
  });
}

class FeaturesCounter extends StatelessWidget {
  final int counter;
  final FeatureGroupListGroup featureGroup;
  const FeaturesCounter(
      {super.key, required this.counter, required this.featureGroup});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    var iconSize = 28.0;
    return Row(
      mainAxisAlignment: MainAxisAlignment.spaceBetween,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Stack(
              alignment: Alignment.center,
              children: [
                Container(
                  width: iconSize + 12.0, // Adjust the size as needed
                  height: iconSize + 12.0, // Adjust the size as needed
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    color: Theme.of(context).colorScheme.primary.withAlpha(51),
                  ),
                ),
                Icon(
                  Icons.outlined_flag_rounded,
                  color: Theme.of(context).colorScheme.primary,
                  size: iconSize, // Customize the icon color
                ),
              ],
            ),
            const SizedBox(width: 8.0),
            Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(
                l10n.features,
                style: Theme.of(context).textTheme.labelSmall?.copyWith(
                    color: Theme.of(context)
                        .textTheme
                        .labelSmall
                        ?.color
                        ?.withAlpha(153)),
              ),
              Text(counter.toString(),
                  style: Theme.of(context).textTheme.titleLarge)
            ]),
          ],
        ),
        Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              l10n.strategy,
              style: Theme.of(context).textTheme.labelSmall?.copyWith(
                  color: Theme.of(context)
                      .textTheme
                      .labelSmall
                      ?.color
                      ?.withAlpha(153)),
            ),
            const SizedBox(
              height: 6.0,
            ),
            (featureGroup.features.isNotEmpty && featureGroup.hasStrategy)
                ? Row(children: [
                    Text(l10n.statusActive,
                        style: Theme.of(context)
                            .textTheme
                            .labelMedium
                            ?.copyWith(color: FHColors.of(context).success)),
                    const SizedBox(
                      width: 4.0,
                    ),
                    Icon(Icons.check_circle_outline_rounded,
                        color: FHColors.of(context).success, size: 18.0),
                  ])
                : Text(l10n.notSet),
          ],
        )
      ],
    );
  }
}
