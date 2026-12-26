import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/config/route_names.dart';
import 'package:open_admin_app/utils/custom_scroll_behavior.dart';
import 'package:open_admin_app/widget_creator.dart';
import 'package:open_admin_app/widgets/common/fh_label_container.dart';
import 'package:open_admin_app/widgets/common/fh_portfolio_selector.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

class DrawerViewWidget extends StatefulWidget {
  const DrawerViewWidget({super.key});

  @override
  DrawerViewWidgetState createState() => DrawerViewWidgetState();
}

class DrawerViewWidgetState extends State<DrawerViewWidget> {
  @override
  Widget build(BuildContext context) {
    final mrBloc = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    if (MediaQuery.of(context).size.width < 600) {
      mrBloc.menuOpened.add(false);
    } else {
      mrBloc.menuOpened.add(true);
    }

    return StreamBuilder<bool>(
        stream: mrBloc.menuOpened,
        initialData: true,
        builder: (context, snapshot) {
          if (snapshot.data!) {
            return _MenuContainer(
              mrBloc: mrBloc,
            );
          } else {
            return const SizedBox.shrink();
          }
        });
  }
}

class _MenuContainer extends StatelessWidget {
  final ManagementRepositoryClientBloc mrBloc;
  final ScrollController controller = ScrollController();

  _MenuContainer({required this.mrBloc});

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: 260,
      height: MediaQuery.of(context).size.height - kToolbarHeight,
      child: Drawer(
        child: ScrollConfiguration(
          behavior: CustomScrollBehavior(),
          child: SingleChildScrollView(
            physics: const ClampingScrollPhysics(),
            controller: controller,
            child: StreamBuilder<Person>(
                stream: mrBloc.personState.personStream,
                builder: (context, snapshot) {
                  if (!snapshot.hasData || !mrBloc.personState.isLoggedIn) {
                    return const SizedBox.shrink();
                  }
                  return StreamBuilder<String?>(
                      stream: mrBloc.streamValley.globalRefresherStream,
                      builder: (context, snapshot) {
                        return Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            const PortfolioSelectorWidget(),
                            const SizedBox(height: 16),
                            _MenuFeaturesOptionsWidget(mrBloc),
                            StreamBuilder<ReleasedPortfolio?>(
                                stream:
                                    mrBloc.streamValley.currentPortfolioStream,
                                builder: (context, snapshot) {
                                  // print("new released portfolio ${snapshot.data}");
                                  if (snapshot.hasData) {
                                    var rel = snapshot.data!;
                                    if (rel.currentPortfolioOrSuperAdmin) {
                                      return menuForPortfolioAdmin(
                                          context, rel);
                                    }
                                    if (rel.currentPortfolioFeatureCreator ||
                                        rel.currentPortfolioGroupManager ||
                                        rel.currentPortfolioStrategyEditDelete ||
                                        rel.currentPortfolioStrategyEditor) {
                                      return menuForFeatureCreator(
                                          context, rel);
                                    }
                                  }

                                  return SizedBox.shrink();
                                }),
                            if (widgetCreator
                                .canSeeOrganisationMenuDrawer(mrBloc))
                              Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: <Widget>[
                                  Container(
                                    padding: const EdgeInsets.only(
                                        left: 16.0, top: 32.0, bottom: 8.0),
                                    child: Text(
                                      AppLocalizations.of(context)!
                                          .organizationSettings,
                                      style:
                                          Theme.of(context).textTheme.bodySmall,
                                    ),
                                  ),
                                  _SiteAdminOptionsWidget(),
                                  _MenuDivider(),
                                ],
                              )
                          ],
                        );
                      });
                }),
          ),
        ),
      ),
    );
  }

  Widget menuForFeatureCreator(BuildContext context, ReleasedPortfolio rel) {
    final l10n = AppLocalizations.of(context)!;

    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      portfolioSubmenu(context),
      if (rel.currentPortfolioFeatureCreator)
        FHMenuItem(
            name: l10n.featureFilters,
            iconData: Icons.filter_alt_outlined,
            permissionType: PermissionType.any,
            path: '/feature-filters',
            params: {}),
      if (rel.currentPortfolioStrategyEditor ||
          rel.currentPortfolioStrategyEditDelete)
        FHMenuItem(
            name: l10n.portfolioStrategies,
            iconData: Icons.call_split_outlined,
            permissionType: PermissionType.any,
            path: '/portfolio-strategies',
            displayNewLabel: true,
            params: {}),
      if (rel.currentPortfolioGroupManager)
        FHMenuItem(
            name: l10n.groups,
            iconData: Icons.people_outline,
            path: '/groups',
            permissionType: PermissionType.portfolioGroupManager,
            params: {}),
    ]);
  }

  Widget portfolioSubmenu(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(left: 16.0, top: 32.0, bottom: 8.0),
      child: Text(
        AppLocalizations.of(context)!.portfolioSettings,
        style: Theme.of(context).textTheme.bodySmall,
      ),
    );
  }

  Widget menuForPortfolioAdmin(BuildContext context, ReleasedPortfolio rel) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.only(left: 16.0, top: 32.0, bottom: 8.0),
          child: Text(
            AppLocalizations.of(context)!.applicationSettings,
            style: Theme.of(context).textTheme.bodySmall,
          ),
        ),
        _ApplicationSettings(),
        portfolioSubmenu(context),
        _MenuPortfolioAdminOptionsWidget(),
        _MenuDivider(),
      ],
    );
  }
}

class _SiteAdminOptionsWidget extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    final client = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    return StreamBuilder<String?>(
        stream: client.streamValley.currentPortfolioIdStream,
        builder: (context, snapshot) {
          final l10n = AppLocalizations.of(context)!;
          List<Widget> menus = [
            FHMenuItem(
                name: l10n.portfolios,
                iconData: Icons.cases_sharp,
                path: '/portfolios',
                permissionType: PermissionType.portfolioadmin,
                params: {}),
            FHMenuItem(
                name: l10n.users,
                permissionType: PermissionType.portfolioadmin,
                iconData: Icons.group_add,
                path: '/users',
                params: {}),
            FHMenuItem(
                name: l10n.adminServiceAccounts,
                permissionType: PermissionType.portfolioadmin,
                iconData: Icons.api_outlined,
                path: '/admin-service-accounts',
                params: {}),
            if (client.identityProviders.accessTokensSupported)
              FHMenuItem(
                  name: l10n.accessTokens,
                  permissionType: PermissionType.superadmin,
                  iconData: Icons.vpn_key_outlined,
                  path: '/organization-access-tokens',
                  params: {}),
            if (client.identityProviders.mcpSupported)
              FHMenuItem(
                  name: l10n.mcpOrganizationConnections,
                  permissionType: PermissionType.superadmin,
                  iconData: Icons.smart_toy_outlined,
                  path: '/organization-ai-assistants',
                  params: {}),
            if (client.identityProviders.scimSupported)
              FHMenuItem(
                  name: l10n.scimMenu,
                  permissionType: PermissionType.superadmin,
                  iconData: Icons.sync_alt,
                  path: '/scim',
                  params: {}),
            if (client.identityProviders.systemConfigEnabled)
              FHMenuItem(
                  name: l10n.systemConfig,
                  permissionType: PermissionType.superadmin,
                  iconData: Icons.settings_applications_outlined,
                  path: '/system-config',
                  params: {}),
          ];
          menus.addAll(widgetCreator.extraGlobalMenuItems(client));
          return Column(children: menus);
        });
  }
}

class _MenuPortfolioAdminOptionsWidget extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Column(children: <Widget>[
      FHMenuItem(
          name: l10n.groups,
          iconData: Icons.people_outline,
          path: '/groups',
          permissionType: PermissionType.portfolioGroupManager,
          params: {}),
      FHMenuItem(
          name: l10n.serviceAccounts,
          iconData: Icons.build_outlined,
          permissionType: PermissionType.portfolioadmin,
          path: '/service-accounts',
          params: {}),
      FHMenuItem(
          name: l10n.portfolioStrategies,
          iconData: Icons.call_split_outlined,
          permissionType: PermissionType.any,
          path: '/portfolio-strategies',
          displayNewLabel: true,
          params: {}),
      FHMenuItem(
          name: l10n.featureFilters,
          iconData: Icons.filter_alt_outlined,
          permissionType: PermissionType.portfolioadmin,
          path: '/feature-filters',
          params: {}),
      FHMenuItem(
          name: l10n.environmentLabels,
          iconData: Icons.label_outline,
          permissionType: PermissionType.portfolioadmin,
          path: '/environment-labels',
          displayNewLabel: true,
          params: {}),
    ]);
  }
}

class _ApplicationSettings extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    var mrClient = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    return StreamBuilder<String?>(
        stream: mrClient.streamValley.currentPortfolioIdStream,
        builder: (context, snapshot) {
          if (snapshot.hasData) {
            final l10n = AppLocalizations.of(context)!;
            return Column(children: <Widget>[
              FHMenuItem(
                  name: l10n.environments,
                  iconData: Icons.list,
                  path: '/app-settings',
                  permissionType: PermissionType.portfolioadmin,
                  params: {
                    'tab': ['environments']
                  }),
              FHMenuItem(
                  name: l10n.groupPermissions,
                  iconData: Icons.groups_2_outlined,
                  path: '/app-settings',
                  permissionType: PermissionType.portfolioadmin,
                  params: {
                    'tab': ['group-permissions']
                  }),
              FHMenuItem(
                  name: l10n.serviceAccountPermissions,
                  iconData: Icons.checklist_outlined,
                  path: '/app-settings',
                  permissionType: PermissionType.portfolioadmin,
                  params: {
                    'tab': ['service-accounts']
                  }),
              if (mrClient.identityProviders.capabilityWebhooks)
                FHMenuItem(
                    name: l10n.integrations,
                    iconData: Icons.webhook_outlined,
                    path: '/app-settings',
                    permissionType: PermissionType.portfolioadmin,
                    params: {
                      'tab': ['integrations']
                    }),
            ]);
          } else {
            return const SizedBox.shrink();
          }
        });
  }
}

class _MenuFeaturesOptionsWidget extends StatelessWidget {
  final ManagementRepositoryClientBloc mrBloc;

  const _MenuFeaturesOptionsWidget(this.mrBloc);

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Column(
      children: [
        FHMenuItem(
          name: l10n.applications,
          iconData: Icons.apps_outlined,
          path: '/applications',
          params: {},
        ),
        FHMenuItem(
          name: l10n.features,
          iconData: Icons.flag_outlined,
          path: routeNameFeatureDashboard,
          params: {},
        ),
        FHMenuItem(
          name: l10n.featureGroups,
          iconData: Icons.auto_awesome_motion_outlined,
          path: 'feature-groups',
          params: {},
        ),
        if (mrBloc.identityProviders.scheduledRolloutsSupported)
          FHMenuItem(
            name: l10n.scheduledRollouts,
            iconData: Icons.schedule_outlined,
            path: '/scheduled-rollouts',
            params: {},
          ),
        FHMenuItem(
          name: l10n.applicationStrategies,
          iconData: Icons.call_split_outlined,
          path: 'application-strategies',
          params: {},
        ),
        FHMenuItem(
          name: l10n.apiKeys,
          iconData: Icons.key_outlined,
          path: '/api-keys',
          params: {},
        )
      ],
    );
  }
}

class FHMenuItem extends StatelessWidget {
  final String name;
  final IconData iconData;
  final double? iconSize;
  final String path;
  final Map<String, List<String>> params;
  final PermissionType permissionType;
  final bool displayNewLabel;

  const FHMenuItem(
      {super.key,
      required this.name,
      required this.iconData,
      required this.path,
      required this.params,
      this.permissionType = PermissionType.regular,
      this.iconSize,
      this.displayNewLabel = false});

  bool equalsParams(Map<String, List<String>> snapParams) {
    final p1 = snapParams;
    final p2 = params;

    // the p2 keys are the keys _we_ care about, the other keys in the list like
    // 'id' or 'service-name' can be there and don't impact the match.
    return p2.keys
        .every((p2Key) => const ListEquality().equals(p1[p2Key], p2[p2Key]));
  }

  @override
  Widget build(BuildContext context) {
    final menuOkForThisUser =
        ManagementRepositoryClientBloc.router.canUseRoute(path);

    if (!menuOkForThisUser) {
      return const SizedBox.shrink();
    }

    return InkWell(
      canRequestFocus: false,
      onTap: () {
        if (menuOkForThisUser) {
          ManagementRepositoryClientBloc.router
              .navigateTo(path, params: params);
        }
      },
      child: StreamBuilder<RouteChange?>(
          stream: BlocProvider.of<ManagementRepositoryClientBloc>(context)
              .routeCurrentStream,
          builder: (context, snapshot) {
            if (!snapshot.hasData) {
              return const SizedBox.shrink();
            }

            final selected = snapshot.data!.route == path &&
                equalsParams(snapshot.data!.params);
            return Container(
              padding: const EdgeInsets.fromLTRB(16, 12, 0, 12),
              color: selected
                  ? Theme.of(context).colorScheme.tertiaryContainer
                  : null,
              child: Row(
                children: <Widget>[
                  Icon(
                    iconData,
                    size: iconSize ?? 18.0,
                  ),
                  Padding(
                    padding: const EdgeInsets.only(left: 12.0),
                    child: Text(' $name',
                        style: Theme.of(context).textTheme.bodyMedium!.copyWith(
                              fontWeight: selected
                                  ? FontWeight.bold
                                  : FontWeight.normal,
                            )),
                  ),
                  if (displayNewLabel)
                    FHLabelContainer(
                      text: "NEW",
                      color: FHColors.of(context).successContainer,
                      textColor: FHColors.of(context).onSuccessContainer,
                      margin: const EdgeInsets.symmetric(horizontal: 8.0),
                    )
                ],
              ),
            );
          }),
    );
  }
}

class _MenuDivider extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    return Container(
        padding: const EdgeInsets.only(top: 16.0),
        decoration: BoxDecoration(
            border: Border(
                bottom: BorderSide(
                    color: Theme.of(context).colorScheme.outlineVariant,
                    width: 0.5))));
  }
}
