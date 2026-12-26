import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/config/route_names.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widget_creator.dart';

/// A page of the Admin UI that the search can offer: its name, where it is, and the route that opens it.
class NavPage {
  final String name;
  final String section;
  final IconData icon;
  final String route;
  final Map<String, List<String>> params;

  const NavPage(
      {required this.name,
      required this.section,
      required this.icon,
      required this.route,
      this.params = const {}});
}

/// The pages this person may open now: each is a route the router lets them use (the same check the menu and the
/// route itself make), and a page that needs a server capability is left out when the server doesn't have it.
List<NavPage> navPages(
    BuildContext context, ManagementRepositoryClientBloc client) {
  final l10n = AppLocalizations.of(context)!;
  final caps = client.identityProviders;
  final app = l10n.menuApplicationHeading;
  final portfolio = l10n.menuPortfolioHeading;
  final org = l10n.menuOrganizationHeading;

  final pages = <NavPage>[
    NavPage(
        name: l10n.features,
        section: app,
        icon: Icons.flag_outlined,
        route: routeNameFeatureDashboard),
    NavPage(
        name: l10n.featureGroups,
        section: app,
        icon: Icons.auto_awesome_motion_outlined,
        route: '/feature-groups'),
    if (caps.scheduledRolloutsSupported)
      NavPage(
          name: l10n.scheduledRollouts,
          section: app,
          icon: Icons.schedule_outlined,
          route: '/scheduled-rollouts'),
    NavPage(
        name: l10n.applicationStrategies,
        section: app,
        icon: Icons.call_split_outlined,
        route: '/application-strategies'),
    NavPage(
        name: l10n.apiKeys,
        section: app,
        icon: Icons.key_outlined,
        route: '/api-keys'),
    NavPage(
        name: l10n.environments,
        section: app,
        icon: Icons.list,
        route: '/app-settings',
        params: const {
          'tab': ['environments']
        }),
    NavPage(
        name: l10n.groupPermissions,
        section: app,
        icon: Icons.groups_2_outlined,
        route: '/app-settings',
        params: const {
          'tab': ['group-permissions']
        }),
    NavPage(
        name: l10n.serviceAccountPermissions,
        section: app,
        icon: Icons.checklist_outlined,
        route: '/app-settings',
        params: const {
          'tab': ['service-accounts']
        }),
    if (caps.capabilityWebhooks)
      NavPage(
          name: l10n.integrations,
          section: app,
          icon: Icons.webhook_outlined,
          route: '/app-settings',
          params: const {
            'tab': ['integrations']
          }),
    NavPage(
        name: l10n.applications,
        section: portfolio,
        icon: Icons.apps_outlined,
        route: '/applications'),
    NavPage(
        name: l10n.groups,
        section: portfolio,
        icon: Icons.people_outline,
        route: '/groups'),
    NavPage(
        name: l10n.serviceAccounts,
        section: portfolio,
        icon: Icons.build_outlined,
        route: '/service-accounts'),
    NavPage(
        name: l10n.portfolioStrategies,
        section: portfolio,
        icon: Icons.call_split_outlined,
        route: '/portfolio-strategies'),
    NavPage(
        name: l10n.featureFilters,
        section: portfolio,
        icon: Icons.filter_alt_outlined,
        route: '/feature-filters'),
    NavPage(
        name: l10n.environmentLabels,
        section: portfolio,
        icon: Icons.label_outline,
        route: '/environment-labels'),
    NavPage(
        name: l10n.portfolios,
        section: org,
        icon: Icons.cases_sharp,
        route: '/portfolios'),
    NavPage(
        name: l10n.users,
        section: org,
        icon: Icons.group_add,
        route: '/users'),
    NavPage(
        name: l10n.adminServiceAccounts,
        section: org,
        icon: Icons.api_outlined,
        route: '/admin-service-accounts'),
    if (caps.accessTokensSupported) ...[
      NavPage(
          name: l10n.accessTokens,
          section: org,
          icon: Icons.vpn_key_outlined,
          route: '/organization-access-tokens'),
      NavPage(
          name: l10n.accessTokens,
          section: client.person.name ?? '',
          icon: Icons.vpn_key_outlined,
          route: '/access-tokens'),
    ],
    if (caps.mcpSupported) ...[
      NavPage(
          name: l10n.mcpOrganizationConnections,
          section: org,
          icon: Icons.smart_toy_outlined,
          route: '/organization-ai-assistants'),
      NavPage(
          name: l10n.mcpConnections,
          section: client.person.name ?? '',
          icon: Icons.smart_toy_outlined,
          route: '/ai-assistants'),
    ],
    if (caps.scimSupported)
      NavPage(
          name: l10n.scimMenu,
          section: org,
          icon: Icons.sync_alt,
          route: '/scim'),
    if (caps.systemConfigEnabled)
      NavPage(
          name: l10n.systemConfig,
          section: org,
          icon: Icons.settings_applications_outlined,
          route: '/system-config'),
    ...widgetCreator.extraNavPages(context, client),
  ];

  return pages
      .where((p) => ManagementRepositoryClientBloc.router.canUseRoute(p.route))
      .toList();
}

/// The pages whose name or section contains [query], ignoring case.
List<NavPage> matchingNavPages(List<NavPage> pages, String query) {
  final q = query.trim().toLowerCase();
  if (q.isEmpty) return const [];
  return pages
      .where((p) =>
          p.name.toLowerCase().contains(q) ||
          p.section.toLowerCase().contains(q))
      .toList();
}
