import 'dart:convert';

import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:flutter/widgets.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/config/route_names.dart';

typedef HandlerFunc = Widget Function(
    BuildContext context, Map<String, List<String>> params);

class RouteChange {
  Map<String, List<String>> params;
  String route;

  /// takes the place of the current entry in the browser's history rather than adding one
  final bool replace;

  /// the page that asked to be replaced, if that isn't [route] itself. Nothing happens if it has been left since.
  final String? replacing;

  RouteChange(this.route, {this.params = const {}, this.replace = false})
      : replacing = null;

  /// Goes from the page [from] to [route] as if [from] had never been opened, so that Back doesn't return to it.
  RouteChange.redirect(String from, this.route, {this.params = const {}})
      : replace = true,
        replacing = from;

  static RouteChange fromJson(String json) {
    final j = jsonDecode(json);

    return RouteChange(
      j['route'].toString(),
      params: Map<String, List<String>>.from(j['params'].map((k, v) =>
          MapEntry<String, List<String>>(k.toString(), List<String>.from(v)))),
    );
  }

  String toJson() {
    return jsonEncode({'route': route, 'params': params});
  }

  @override
  String toString() {
    return 'route: $route - params $params';
  }
}

class Handler {
  HandlerFunc handlerFunc;

  Handler({required this.handlerFunc});
}

enum TransitionType { fadeIn, material }

// these have to have entries in routeSlotMappings otherwise they cannot be routed to
enum PermissionType {
  superadmin,
  portfolioadmin,
  portfolioadminFeatureCreator,
  // portfolio admins, and people with the group member manager role in the current portfolio
  portfolioGroupManager,
  regular,
  personal,
  any, // RouteSlot.loading
  none, // RouteSlot.nowhere
  login,
  setup,
  extra1,
  extra2,
  extra3
}

// we need to track what states we can be in, what permission types routes have to have, and what the initial route you should have when you are in i

enum RouteSlot {
  loading,
  setup,
  login,
  personal,
  portfolio,
  nowhere,
  maintenance
}

class RouteSlotMapping {
  final RouteSlot routePermission;
  final List<PermissionType> acceptablePermissionTypes;
  final String initialRoute;

  RouteSlotMapping(
      {required this.routePermission,
      required this.acceptablePermissionTypes,
      required this.initialRoute});
}

Map<RouteSlot, RouteSlotMapping> routeSlotMappings = {};

class RouterRoute {
  String route;
  Handler handler;
  PermissionType permissionType;
  bool wrapInScaffold;

  RouterRoute(this.route, this.handler,
      {this.permissionType = PermissionType.regular,
      this.wrapInScaffold = true});
}

typedef PermissionCheckHandler = bool Function(
    RouteChange route, ManagementRepositoryClientBloc bloc,
    {List<PermissionType> autoFailPermissions});

PermissionCheckHandler? permissionCheckHandler;

class FHRouter {
  final Handler notFoundHandler;
  final ManagementRepositoryClientBloc mrBloc;
  final Map<String, RouterRoute> handlers = {};
  final Map<RouteSlot, List<RouterRoute>> validRoutesForSlot = {};

  /// set by a page that can hold unsaved changes, for as long as it is open: asks whether the page may be left for
  /// another address, which can be one of its own
  Future<bool> Function(String route, Map<String, List<String?>> params)?
      leaveCheck;

  Future<bool> mayLeave(String route,
          {Map<String, List<String?>> params = const {}}) async =>
      await leaveCheck?.call(route, params) ?? true;

  FHRouter({required this.mrBloc, required this.notFoundHandler}) {
    permissionCheckHandler = _hasRoutePermissions;
  }

  void define(String route,
      {required Handler handler,
      required List<RouteSlot> routeSlots,
      bool wrapInScaffold = true,
      TransitionType transitionType = TransitionType.material,
      PermissionType permissionType = PermissionType.regular}) {
    final newRoute = RouterRoute(route, handler,
        permissionType: permissionType, wrapInScaffold: wrapInScaffold);
    handlers[route] = newRoute;
    for (var slot in routeSlots) {
      final routes = validRoutesForSlot[slot] ?? [];
      routes.add(newRoute);
      validRoutesForSlot[slot] = routes;
    }
  }

  // this specifically matches the SLOTS (i.e. sections of the apps) to their collection of routes
  // e.g. /applications is in the portfolio slot, login is in the login slot. If we are in a route that
  // doesn't belong to the slot we are in, we should change to the "initial" route of that slot.
  bool isRouteInSlot(String route, RouteSlot slot) {
    final sRoute = standardizeRoute(route);

    // its a valid route if it is a route in this slot or in the "no-where" slot
    return (validRoutesForSlot[slot] ?? [])
            .any((router) => router.route == sRoute) ||
        (validRoutesForSlot[RouteSlot.nowhere] ?? [])
            .any((router) => router.route == sRoute);
  }

  HandlerFunc getRoute(String route) {
    route = standardizeRoute(route);
    final f = handlers[route];

    return (f == null) ? notFoundHandler.handlerFunc : f.handler.handlerFunc;
  }

  String standardizeRoute(String route) {
    if (route == '/') {
      route = '/feature-dashboard';
    }

    return route;
  }

  // we don't want to store this as it may change, so always ask the route
  PermissionType permissionForRoute(String route) {
    return handlers[route]?.permissionType ?? PermissionType.regular;
  }

  RouterRoute forNamedRoute(String requestedRouteName, RouteSlot slot) {
    if (ManagementRepositoryClientBloc.router.handlers
        .containsKey(requestedRouteName)) {
      final route =
          ManagementRepositoryClientBloc.router.handlers[requestedRouteName]!;
      final slotPerm = routeSlotMappings[slot]!;

      if (slotPerm.acceptablePermissionTypes.contains(route.permissionType)) {
        return route;
      }

      return ManagementRepositoryClientBloc
          .router.handlers[slotPerm.initialRoute]!;
    }

    // otherwise we are using the 404 route
    return ManagementRepositoryClientBloc.router.handlers['/404']!;
  }

  bool _hasRoutePermissions(
      RouteChange route, ManagementRepositoryClientBloc bloc,
      {List<PermissionType> autoFailPermissions = const []}) {
    final perm = permissionForRoute(route.route);

    if (autoFailPermissions.contains(perm)) {
      return false;
    }

    if (perm == PermissionType.any) {
      return true;
    }

    bool superuser = bloc.userIsSuperAdmin;
    bool portfolioAdmin = bloc.userIsCurrentPortfolioAdmin;
    bool isLoggedIn = bloc.isLoggedIn;

    if (perm == PermissionType.login && !isLoggedIn) {
      return true;
    }

    if (perm != PermissionType.login && perm != PermissionType.setup) {
      if (superuser == true) {
        return true;
      }

      if (perm == PermissionType.portfolioadmin && portfolioAdmin == true) {
        return true;
      }

      if (perm == PermissionType.portfolioadminFeatureCreator) {
        return portfolioAdmin == true ||
            bloc.streamValley.currentPortfolio.currentPortfolioFeatureCreator;
      }

      if (perm == PermissionType.portfolioGroupManager) {
        return portfolioAdmin == true ||
            bloc.streamValley.currentPortfolio.currentPortfolioGroupManager;
      }

      return perm == PermissionType.regular || perm == PermissionType.personal;
    }

    return false;
  }

  /// Goes to [route], unless the person chooses to stay on the page they are on. Says whether it went.
  Future<bool> navigateRoute(String route,
      {Map<String, List<String>>? params}) async {
    if (leaveCheck != null &&
        !await mayLeave(route, params: params ?? const {})) {
      return false;
    }
    _navigate(route, params);
    return true;
  }

  void _navigate(String route, Map<String, List<String>>? params) {
    final rc = RouteChange(route, params: params ?? const {});

    if (permissionCheckHandler!(rc, mrBloc)) {
      mrBloc.swapRoutes(rc);
    } else {
      mrBloc.swapRoutes(defaultRoute());
    }
  }

  Future<bool> navigateTo(String route, {Map<String, List<String>>? params}) =>
      navigateRoute(route, params: params);

  RouteChange defaultRoute() {
    return RouteChange(routeNameFeatureDashboard, params: {});
  }

  bool canUseRoute(String routeName,
      {List<PermissionType> autoFailPermissions = const []}) {
    final rc = RouteChange(routeName);
    return permissionCheckHandler!(rc, mrBloc,
        autoFailPermissions: autoFailPermissions);
  }

  bool routeExists(String routeName) {
    return routeName != '/404' && handlers[routeName] != null;
  }
}
