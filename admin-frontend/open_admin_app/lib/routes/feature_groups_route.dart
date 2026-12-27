import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';

import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/widgets/common/application_drop_down.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/feature-groups/environment_drop_down.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_groups_bloc.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_group_card_widget.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_group_update_dialog_widget.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';

class FeatureGroupsRoute extends StatefulWidget {
  final bool createApp;

  const FeatureGroupsRoute({super.key, required this.createApp});

  @override
  FeatureGroupsRouteState createState() => FeatureGroupsRouteState();
}

class FeatureGroupsRouteState extends State<FeatureGroupsRoute> {
  FeatureGroupsBloc? bloc;

  @override
  void initState() {
    super.initState();
    bloc = BlocProvider.of<FeatureGroupsBloc>(context);
  }

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<FeatureGroupsBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView("feature-groups");
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        const SizedBox(height: 8.0),
        Wrap(
          children: [
            FHHeader(
              title: l10n.featureGroups,
              children: [
                FHExternalLinkWidget(
                  tooltipMessage: l10n.viewDocumentation,
                  link:
                      "https://docs.featurehub.io/featurehub/latest/feature-groups.html",
                  icon: const Icon(Icons.arrow_outward_outlined),
                  label: l10n.featureGroupsDocumentation,
                )
              ],
            ),
            StreamBuilder<List<RoleType>>(
                stream: bloc.envRoleTypeStream,
                builder: (context, snapshot) {
                  if (snapshot.data != null &&
                      (snapshot.data!.contains(RoleType.CHANGE_VALUE))) {
                    return FilledButton.icon(
                      icon: const Icon(Icons.add),
                      label: Text(l10n.createFeatureGroup),
                      onPressed: () => {
                        bloc.mrClient.addOverlay((BuildContext context) {
                          return FeatureGroupUpdateDialogWidget(
                            bloc: bloc,
                          );
                        })
                      },
                    );
                  } else {
                    return const SizedBox.shrink();
                  }
                }),
          ],
        ),
        const SizedBox(height: 8.0),
        const FHPageDivider(),
        const SizedBox(height: 8.0),
        _FeatureGroupsCardsList(
          bloc: bloc,
        )
      ],
    );
  }
}

class _FeatureGroupsCardsList extends StatelessWidget {
  final FeatureGroupsBloc bloc;
  const _FeatureGroupsCardsList({required this.bloc});

  @override
  Widget build(BuildContext context) {
    return Column(
      children: [
        StreamBuilder<List<Application>?>(
            stream: bloc.currentApplicationsStream,
            builder: (context, snapshot) {
              if (snapshot.hasData && snapshot.data!.isNotEmpty) {
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Padding(
                      padding: const EdgeInsets.symmetric(
                          vertical: 16.0, horizontal: 8.0),
                      child: Wrap(
                              crossAxisAlignment: WrapCrossAlignment.center,
                        spacing: 16.0,
                        runSpacing: 16.0,
                        children: [
                          ApplicationDropDown(
                              applications: snapshot.data!, bloc: bloc),
                          EnvironmentDropDown(
                            bloc: bloc,
                            envId: bloc.currentEnvId,
                          )
                        ],
                      ),
                    ),
                    const FHPageDivider(),
                    const SizedBox(height: 16.0),
                  ],
                );
              }
              if (snapshot.hasData && snapshot.data!.isEmpty) {
                return StreamBuilder<ReleasedPortfolio?>(
                    stream: bloc.mrClient.streamValley.currentPortfolioStream,
                    builder: (context, snapshot) {
                      if (snapshot.hasData &&
                          snapshot.data!.currentPortfolioOrSuperAdmin) {
                        return Row(
                          children: <Widget>[
                            FHSelectableText(
                                AppLocalizations.of(context)!.noApplicationsInPortfolio,
                                style: Theme.of(context).textTheme.bodySmall),
                          ],
                        );
                      } else {
                        return FHSelectableText(
                            AppLocalizations.of(context)!.noApplicationsAccessMessage,
                            style: Theme.of(context).textTheme.bodySmall);
                      }
                    });
              }
              return const SizedBox.shrink();
            }),
        StreamBuilder<List<FeatureGroupListGroup>>(
            stream: bloc.featureGroupsStream,
            builder: (context, snapshot) {
              if (snapshot.connectionState == ConnectionState.waiting) {
                return const FHLoadingIndicator();
              } else if (snapshot.connectionState == ConnectionState.active ||
                  snapshot.connectionState == ConnectionState.done) {
                if (snapshot.hasError) {
                  return const FHLoadingError();
                } else if (snapshot.hasData && snapshot.data!.isNotEmpty) {
                  return Align(
                    alignment: Alignment.topLeft,
                    child: Wrap(
                      direction: Axis.horizontal,
                      crossAxisAlignment: WrapCrossAlignment.start,
                      children: snapshot.data!
                          .map((featureGroup) => FeatureGroupCard(
                                featureGroup: featureGroup,
                                bloc: bloc,
                              ))
                          .toList(),
                    ),
                  );
                }
              }
              return const SizedBox.shrink();
            }),
      ],
    );
  }
}
