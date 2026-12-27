import 'package:open_admin_app/config/build_flavour.dart';
import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:logging/logging.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/config/route_handlers.dart';
import 'package:open_admin_app/config/route_names.dart';

final _log = Logger('Routes');

class Routes {
  static FHRouter configureRoutes(ManagementRepositoryClientBloc mrBloc) {
    // no particular permission of any kind is required for this, but if you use NONE it is a no-where slot
    routeSlotMappings[RouteSlot.maintenance] = RouteSlotMapping(
        routePermission: RouteSlot.maintenance,
        acceptablePermissionTypes: [PermissionType.none],
        initialRoute: '/maintenance');

    routeSlotMappings[RouteSlot.nowhere] = RouteSlotMapping(
        routePermission: RouteSlot.nowhere,
        acceptablePermissionTypes: [PermissionType.none],
        initialRoute: '/404');

    routeSlotMappings[RouteSlot.loading] = RouteSlotMapping(
        routePermission: RouteSlot.loading,
        acceptablePermissionTypes: [PermissionType.any],
        initialRoute: '/loading');

    routeSlotMappings[RouteSlot.login] = RouteSlotMapping(
        routePermission: RouteSlot.login,
        acceptablePermissionTypes: [PermissionType.login, PermissionType.any],
        initialRoute: '/login');

    // where saasBuild leaves the /setup route out (below), that build maps this slot to a route of its own
    routeSlotMappings[RouteSlot.setup] = RouteSlotMapping(
        routePermission: RouteSlot.setup,
        acceptablePermissionTypes: [PermissionType.setup, PermissionType.any],
        initialRoute: '/setup');

    routeSlotMappings[RouteSlot.portfolio] = RouteSlotMapping(
        routePermission: RouteSlot.portfolio,
        acceptablePermissionTypes: [
          PermissionType.personal,
          PermissionType.any,
          PermissionType.portfolioadmin,
          PermissionType.portfolioadminFeatureCreator,
          PermissionType.portfolioGroupManager,
          PermissionType.superadmin,
          PermissionType.regular,
          PermissionType.extra1,
          PermissionType.extra2,
          PermissionType.extra3,
        ],
        initialRoute: '/applications');

    final router = FHRouter(
        mrBloc: mrBloc,
        notFoundHandler: Handler(handlerFunc: (context, params) {
          _log.severe('request for route not found');
          final mrBloc =
              BlocProvider.of<ManagementRepositoryClientBloc>(context);
          mrBloc.customError(messageTitle: 'Oops, page not found');
          return Container();
        }));

    router.define('/404',
        handler: handleRouteChangeRequest(routeCreator.notFound),
        routeSlots: [RouteSlot.nowhere],
        permissionType: PermissionType.any,
        wrapInScaffold: false);
    router.define('/maintenance',
        handler: handleRouteChangeRequest(routeCreator.maintenance),
        routeSlots: [RouteSlot.maintenance],
        permissionType: PermissionType.any,
        wrapInScaffold: false);
    // Public routes (public URL's also need ot be added to array above)
    router.define('/forgot-password',
        handler: handleRouteChangeRequest(routeCreator.forgotPassword),
        routeSlots: [RouteSlot.login],
        permissionType: PermissionType.login,
        wrapInScaffold: false);
    // registering from an invitation and the first-run setup both set a password, which the SaaS build never does
    if (!saasBuild) {
      router.define('/register-url',
          handler: handleRouteChangeRequest(routeCreator.registerUrl),
          routeSlots: [RouteSlot.login],
          permissionType: PermissionType.login,
          wrapInScaffold: false);
      router.define('/setup',
          handler: handleRouteChangeRequest(routeCreator.setup),
          routeSlots: [RouteSlot.setup],
          permissionType: PermissionType.setup,
          wrapInScaffold: false);
    }
    router.define("/oauth2-failure",
        handler: handleRouteChangeRequest(routeCreator.oauth2Fail),
        routeSlots: [RouteSlot.login],
        permissionType: PermissionType.any,
        wrapInScaffold: false);
    router.define('/login',
        handler: handleRouteChangeRequest(routeCreator.login),
        routeSlots: [RouteSlot.login],
        permissionType: PermissionType.login,
        wrapInScaffold: false);
    // main app routes
    router.define('/',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.root),
        wrapInScaffold: false);
    router.define('',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.root),
        wrapInScaffold: false);
    router.define('/applications',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.apps));
    router.define('/application-strategies',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.applicationStrategies));
    router.define('/create-application-strategy',
        routeSlots: [RouteSlot.portfolio],
        handler:
            handleRouteChangeRequest(routeCreator.createApplicationStrategy));
    router.define('/edit-application-strategy',
        routeSlots: [RouteSlot.portfolio],
        handler:
            handleRouteChangeRequest(routeCreator.editApplicationStrategy));
    router.define('/portfolio-strategies',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.portfolioStrategies));
    router.define('/create-portfolio-strategy',
        routeSlots: [RouteSlot.portfolio],
        handler:
            handleRouteChangeRequest(routeCreator.createPortfolioStrategy));
    router.define('/edit-portfolio-strategy',
        routeSlots: [RouteSlot.portfolio],
        handler:
            handleRouteChangeRequest(routeCreator.editPortfolioStrategy));
    router.define('/feature-groups',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.featureGroups));
    router.define('/scheduled-rollouts',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.scheduledRollouts));
    router.define('/copy-strategies',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.copyStrategies));
    router.define('/edit-feature-group-strategy-values',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(
            routeCreator.editFeatureGroupStrategyValues));
    // NEVER EVER use /features as that is reserved for use by the Edge app
    router.define(routeNameFeatureDashboard,
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.featureStatus));
    router.define(routeNameFeatureValues,
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.featureValues));

    router.define('/api-keys',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.serviceEnvsHandler));

    //Admin routes
    router.define('/create-user',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.createUser),
        permissionType: PermissionType.portfolioadmin);
    router.define('/create-admin-api-key',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.createAdminApiKey),
        permissionType: PermissionType.portfolioadmin);
    router.define('/portfolios',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.portfolios),
        permissionType: PermissionType.superadmin);
    router.define('/app-settings',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.manageApp),
        permissionType: PermissionType.portfolioadmin);
    router.define('/groups',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.group),
        permissionType: PermissionType.portfolioGroupManager);
    router.define('/service-accounts',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.serviceAccount),
        permissionType: PermissionType.portfolioadmin);
    router.define('/feature-filters',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.featureFilters),
        permissionType: PermissionType.portfolioadminFeatureCreator);
    // portfolio admins and superusers only, as only they may change the policies or see which environments have each
    router.define('/environment-policies',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.environmentPolicies),
        permissionType: PermissionType.portfolioadmin);
    router.define('/manage-user',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.manageUser),
        permissionType: PermissionType.portfolioadmin);
    router.define('/edit-admin-service-account',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.editAdminApiKey),
        permissionType: PermissionType.portfolioadmin);
    router.define('/users',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.users),
        permissionType: PermissionType.portfolioadmin);
    router.define('/admin-service-accounts',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.adminServiceAccount),
        permissionType: PermissionType.portfolioadmin);
    router.define('/access-tokens',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.accessTokens),
        permissionType: PermissionType.personal);
    router.define('/ai-assistants',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.aiAssistants),
        permissionType: PermissionType.personal);
    router.define('/organization-ai-assistants',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.organizationAiAssistants),
        permissionType: PermissionType.superadmin);
    router.define('/organization-access-tokens',
        routeSlots: [RouteSlot.portfolio],
        handler:
            handleRouteChangeRequest(routeCreator.organizationAccessTokens),
        permissionType: PermissionType.superadmin);
    router.define('/scim',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.scim),
        permissionType: PermissionType.superadmin);
    router.define('/system-config',
        routeSlots: [RouteSlot.portfolio],
        handler: handleRouteChangeRequest(routeCreator.systemConfig),
        permissionType: PermissionType.superadmin);

    return router;
  }
}
