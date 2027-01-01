import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/config/route_names.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/utils/custom_scroll_behavior.dart';
import 'package:open_admin_app/widget_creator.dart';
import 'package:open_admin_app/widgets/common/fh_label_container.dart';
import 'package:open_admin_app/version.dart';

class DrawerViewWidget extends StatefulWidget {
  const DrawerViewWidget({super.key});

  @override
  DrawerViewWidgetState createState() => DrawerViewWidgetState();
}

class DrawerViewWidgetState extends State<DrawerViewWidget> {
  @override
  Widget build(BuildContext context) {
    final mrBloc = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    if (MediaQuery.of(context).size.width < FHWindow.medium) {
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
    // the menu's container, for tests to find its options in: not an FHTestId, which would merge them into one element
    return Semantics(
      identifier: 'side-menu',
      container: true,
      explicitChildNodes: true,
      child: SizedBox(
        width: 260,
        height: MediaQuery.of(context).size.height - kToolbarHeight,
        child: Drawer(
          backgroundColor: Theme.of(context).colorScheme.surface,
          elevation: 0,
          shape: Border(
              right: BorderSide(
                  color: Theme.of(context).colorScheme.outlineVariant)),
          child: StreamBuilder<Person>(
              stream: mrBloc.personState.personStream,
              builder: (context, snapshot) {
                if (!snapshot.hasData || !mrBloc.personState.isLoggedIn) {
                  return const SizedBox.shrink();
                }
                return Column(children: [
                  Expanded(
                    child: ScrollConfiguration(
                      behavior: CustomScrollBehavior(),
                      child: SingleChildScrollView(
                        physics: const ClampingScrollPhysics(),
                        controller: controller,
                        child: StreamBuilder<String?>(
                            stream: mrBloc.streamValley.globalRefresherStream,
                            builder: (context, snapshot) {
                              return StreamBuilder<ReleasedPortfolio?>(
                                  stream: mrBloc
                                      .streamValley.currentPortfolioStream,
                                  builder: (context, snapshot) {
                                    final rel = snapshot.data;
                                    return Column(
                                      crossAxisAlignment:
                                          CrossAxisAlignment.start,
                                      mainAxisSize: MainAxisSize.min,
                                      children: [
                                        _applicationSection(context, rel),
                                        _portfolioSection(context, rel),
                                        if (widgetCreator
                                            .canSeeOrganisationMenuDrawer(
                                                mrBloc))
                                          _organisationSection(context),
                                        const SizedBox(height: 16),
                                      ],
                                    );
                                  });
                            }),
                      ),
                    ),
                  ),
                  widgetCreator.menuFooter(mrBloc),
                ]);
              }),
        ),
      ),
    );
  }

  /// The current application's pages. Its settings are only for portfolio admins and superusers, as before.
  Widget _applicationSection(BuildContext context, ReleasedPortfolio? rel) {
    final l10n = AppLocalizations.of(context)!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        StreamBuilder<ReleasedApplication>(
            stream: mrBloc.streamValley.currentAppStream,
            builder: (context, app) {
              final name = app.data == null || app.data!.isNull()
                  ? null
                  : app.data!.application.name;
              // titled as the application's pages, with which application under it
              return _MenuHeading(l10n.menuApplicationHeading, subject: name);
            }),
        _MenuFeaturesOptionsWidget(mrBloc),
        if (rel != null && rel.currentPortfolioOrSuperAdmin)
          _ApplicationSettings(),
        ...widgetCreator.extraApplicationMenuItems(mrBloc),
      ],
    );
  }

  /// The current portfolio's pages: its applications for everyone, then what the person's portfolio roles allow.
  Widget _portfolioSection(BuildContext context, ReleasedPortfolio? rel) {
    final l10n = AppLocalizations.of(context)!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        _MenuHeading(l10n.menuPortfolioHeading),
        FHMenuItem(
          name: l10n.applications,
          iconData: Icons.apps_outlined,
          path: '/applications',
          params: {},
        ),
        if (rel != null && rel.currentPortfolioOrSuperAdmin)
          _MenuPortfolioAdminOptionsWidget()
        else if (rel != null &&
            (rel.currentPortfolioFeatureCreator ||
                rel.currentPortfolioGroupManager ||
                rel.currentPortfolioStrategyEditDelete ||
                rel.currentPortfolioStrategyEditor))
          menuForFeatureCreator(context, rel),
        ...widgetCreator.extraPortfolioMenuItems(mrBloc),
      ],
    );
  }

  Widget _organisationSection(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        _MenuHeading(l10n.menuOrganizationHeading),
        _SiteAdminOptionsWidget(),
      ],
    );
  }

  Widget menuForFeatureCreator(BuildContext context, ReleasedPortfolio rel) {
    final l10n = AppLocalizations.of(context)!;

    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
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
}

/// A section heading in the menu, with what it is about (the application's name) under it if it has one. A long name
/// is cut short, with all of it in a tooltip.
class _MenuHeading extends StatelessWidget {
  final String heading;
  final String? subject;

  const _MenuHeading(this.heading, {this.subject});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(left: 24, right: 16, top: 20, bottom: 6),
      child: Semantics(
        header: true,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(heading.toUpperCase(),
                style: theme.textTheme.labelMedium?.copyWith(
                    letterSpacing: 0.9,
                    fontWeight: FontWeight.bold,
                    color: theme.colorScheme.onSurface)),
            if (subject != null)
              Padding(
                padding: const EdgeInsets.only(top: 2),
                child: Tooltip(
                  message: subject!,
                  child: Text(subject!,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: theme.textTheme.bodySmall?.copyWith(
                          fontWeight: FontWeight.bold,
                          color: theme.colorScheme.primary)),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

/// The foot of the menu in open-source FeatureHub: the Admin UI's version, and whether a newer one is out.
class MenuVersionFooter extends StatelessWidget {
  const MenuVersionFooter({super.key});

  @override
  Widget build(BuildContext context) {
    if (appVersion == 'main') return const SizedBox.shrink();
    final theme = Theme.of(context);
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.fromLTRB(24, 8, 16, 16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(AppLocalizations.of(context)!.menuVersion(appVersion),
              style: theme.textTheme.bodySmall),
          widgetCreator.newVersionCheckWidget(),
        ],
      ),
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
                  path: '/organization-ai-agents',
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
          name: l10n.environmentPolicies,
          iconData: Icons.policy_outlined,
          permissionType: PermissionType.portfolioadmin,
          path: '/environment-policies',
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
        if (mrBloc.identityProviders.copyStrategiesSupported)
          FHMenuItem(
            name: l10n.copyStrategies,
            iconData: Icons.copy_all_outlined,
            path: '/copy-strategies',
            params: {},
            displayNewLabel: true,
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
      borderRadius: FHRadius.small,
      onTap: () {
        if (menuOkForThisUser) {
          // a click lets go of the focus, or a field of the page it opens that wants the focus from the start wouldn't
          // get it. Enter keeps it, so that someone using the keyboard carries on from here
          if (HardwareKeyboard.instance.logicalKeysPressed.isEmpty) {
            FocusManager.instance.primaryFocus?.unfocus();
          }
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
            final scheme = Theme.of(context).colorScheme;
            return Container(
              margin: const EdgeInsets.symmetric(horizontal: 12, vertical: 1),
              // less on the right, so the longest names fit beside their icon
              padding: const EdgeInsets.fromLTRB(11, 6, 7, 6),
              decoration: BoxDecoration(
                color: selected ? scheme.secondaryContainer : null,
                borderRadius: FHRadius.small,
                // the background alone is hard to tell from the menu's
                border: Border.all(
                    color: selected ? scheme.primary : Colors.transparent),
              ),
              child: Row(
                children: <Widget>[
                  Icon(
                    iconData,
                    size: iconSize ?? 18.0,
                    color: selected
                        ? scheme.onSecondaryContainer
                        : scheme.onSurfaceVariant,
                  ),
                  const SizedBox(width: 8),
                  Flexible(
                    child: Text(name,
                        overflow: TextOverflow.ellipsis,
                        style: Theme.of(context).textTheme.bodyMedium!.copyWith(
                              color:
                                  selected ? scheme.onSecondaryContainer : null,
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
