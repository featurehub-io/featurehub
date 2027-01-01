import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/routes/loading_route.dart';
import 'package:open_admin_app/widgets/common/fh_scaffold.dart';

const String routeSetupApp = 'setup';
const String routeLoginApp = 'login';

class FHRoutePath {
  final String _routeName;
  Map<String, List<String>> params;

  FHRoutePath(String routeName, {this.params = const {}})
      : _routeName = routeName.startsWith('/') ? routeName : '/$routeName';

  String get routeName => _routeName;

  RouteInformation make() {
    // encoded, as a value can be what someone typed (a search) and hold & or =
    final p = params.entries
        .map((e) =>
            '${Uri.encodeQueryComponent(e.key)}=${e.value.map(Uri.encodeQueryComponent).join(',')}')
        .join('&');
    return RouteInformation(
        uri: Uri.parse(_routeName + (p.isNotEmpty ? '?$p' : '')));
  }

  @override
  String toString() {
    return 'FHRoutePath{_routeName: $_routeName, params: $params}';
  }
}

class RouteWrapperWidget extends StatelessWidget {
  final Widget child;
  const RouteWrapperWidget({super.key, required this.child});

  @override
  Widget build(BuildContext context) {
    return FHScaffoldWidget(
        bodyMainAxisAlignment: MainAxisAlignment.center, body: child);
  }
}

class FHRouteDelegate extends RouterDelegate<FHRoutePath>
    with ChangeNotifier, PopNavigatorRouterDelegateMixin<FHRoutePath> {
  final GlobalKey<NavigatorState> _navigatorKey;
  final ManagementRepositoryClientBloc bloc;
  FHRoutePath _path;
  RouteSlot _currentSlot = RouteSlot.loading;
  FHRoutePath? _stashedRoutePath;
  late StreamSubscription<RouteChange?> _routeChangeSubscription;
  late StreamSubscription<RouteSlot> _siteInitialisedSubscription;

  late StreamSubscription<String?> _globalRefreshListener;

  @override
  FHRoutePath get currentConfiguration {
    return _path;
  }

  @override
  void dispose() {
    super.dispose();
    _globalRefreshListener.cancel();
    _routeChangeSubscription.cancel();
    _siteInitialisedSubscription.cancel();
  }

  @override
  Widget build(BuildContext context) {
    return Navigator(
      key: navigatorKey,
      pages: [
        if (_currentSlot == RouteSlot.loading) _loadingPage(context),
        if (_currentSlot != RouteSlot.loading) routeWrapperPage(context)
      ],
      onDidRemovePage: (_) {
        notifyListeners();
      },
    );
  }

  MaterialPage _loadingPage(BuildContext context) {
    return const MaterialPage(key: ValueKey('loading'), child: LoadingRoute());
  }

  MaterialPage routeWrapperPage(BuildContext context) {
    final handler = ManagementRepositoryClientBloc.router
        .forNamedRoute(_path.routeName, _currentSlot);

    final child = handler.handler.handlerFunc(context, _path.params);
    final wrapWidget = handler.wrapInScaffold;

    return MaterialPage(
        key: const ValueKey('app'),
        child: wrapWidget ? RouteWrapperWidget(child: child) : child);
  }

  FHRouteDelegate(this.bloc)
      : _navigatorKey = GlobalKey<NavigatorState>(),
        _path = FHRoutePath('/') {
    // notifyListeners simply causes the build() method above to be called.

    // listen for an internal route change. This is someone calling ManagementRepositoryClientBloc.route.swapRoutes
    // which currently exists all over the code base.
    _routeChangeSubscription = bloc.routeChangedStream.listen((r) {
      if (_currentSlot == RouteSlot.nowhere ||
          _currentSlot == RouteSlot.loading) {
        if (_stashedRoutePath == null && r != null) {
          _stashedRoutePath = FHRoutePath(r.route, params: r.params);
        }

        return;
      }

      // it only changes the address of the page that asked, which may have been left since
      if (r != null && r.replace && (r.replacing ?? r.route) != _path.routeName) return;

      if (r != null) {
        if (r.route == '/') {
          _path = FHRoutePath(routeSlotMappings[_currentSlot]!.initialRoute);
          notifyListeners();
        } else if (_path.routeName != r.route ||
            (!const MapEquality().equals(_path.params, r.params) &&
                _path.routeName == r.route)) {
          _path = FHRoutePath(r.route, params: r.params);

          final context = _navigatorKey.currentContext;
          if (r.replace && context != null) {
            Router.neglect(context, notifyListeners);
          } else {
            notifyListeners();
          }
        }
      }
    });

    _siteInitialisedSubscription = bloc.siteInitialisedStream.listen((s) {
      if (s != _currentSlot) {
        _currentSlot = s;

        // if we are on a 404 page or loading just ignore this
        if (_currentSlot == RouteSlot.nowhere ||
            _currentSlot == RouteSlot.loading) {
          return;
        }

        routeCheckOnSlotChange();
      }
    });

    _globalRefreshListener = bloc.streamValley.globalRefresherStream
        .listen((g) => routeCheckOnGlobalRefresh());
  }

  void routeCheckOnGlobalRefresh() {
    //print("swap check ${ManagementRepositoryClientBloc.router.canUseRoute(currentConfiguration.routeName)}");

    if (!ManagementRepositoryClientBloc.router
        .canUseRoute(currentConfiguration.routeName)) {
      bloc.swapRoutes(
          RouteChange(routeSlotMappings[_currentSlot]!.initialRoute));
    }
  }

  void routeCheckOnSlotChange() {
    bool swapped = false;

    if (_stashedRoutePath?.routeName != null &&
        ManagementRepositoryClientBloc.router
            .isRouteInSlot(_stashedRoutePath!.routeName, _currentSlot)) {
      // if they have logged in now and have a held route, lets check if they are allowed to access it, and if so
      // swap to that instead
      if (ManagementRepositoryClientBloc.router
          .canUseRoute(_stashedRoutePath!.routeName)) {
        bloc.swapRoutes(RouteChange(_stashedRoutePath!.routeName,
            params: _stashedRoutePath!.params));
        _stashedRoutePath = null;
        swapped = true;
      } else if (_currentSlot != RouteSlot.login &&
          _currentSlot != RouteSlot.nowhere) {
        // only if we have logged in and we have no permission to that slot should we wipe it
        _stashedRoutePath = null;
        _path = FHRoutePath(routeSlotMappings[_currentSlot]!.initialRoute);
        bloc.swapRoutes(RouteChange(_path.routeName));
        swapped = true;
      }
    }

    // is the path we are currently in / or is the path not in the current slot?, if so, we
    // need to swap to the initial route in the current slot as that is what we have been asked
    if (!swapped &&
        (_path.routeName == '/' ||
            !ManagementRepositoryClientBloc.router
                .isRouteInSlot(_path.routeName, _currentSlot))) {
      _path = FHRoutePath(routeSlotMappings[_currentSlot]!.initialRoute);
      bloc.swapRoutes(RouteChange(_path.routeName));
      swapped = true;
    }

    if (!swapped &&
        !ManagementRepositoryClientBloc.router.canUseRoute(_path.routeName,
            autoFailPermissions: [PermissionType.any])) {
      _path = FHRoutePath(routeSlotMappings[_currentSlot]!.initialRoute);
      bloc.swapRoutes(RouteChange(_path.routeName));
      swapped = true;
    }

    if (swapped) {
      notifyListeners();
    }
  }

  @override
  Future<void> setNewRoutePath(FHRoutePath configuration) async {
    // the browser's Back and Forward come here, and have changed the address already
    final asked = configuration.make().uri;
    if (asked != _path.make().uri &&
        !await ManagementRepositoryClientBloc.router
            .mayLeave(configuration.routeName, params: configuration.params)) {
      notifyListeners(); // puts the address of the page they stay on back
      return;
    }

    if (configuration.routeName == '/') {
      if (_currentSlot != RouteSlot.loading) {
        _path = FHRoutePath(routeSlotMappings[_currentSlot]!.initialRoute);
        bloc.swapRoutes(RouteChange(_path.routeName));
        notifyListeners();
      }

      return; // just ignore it for now
    }

    if (ManagementRepositoryClientBloc.router
        .routeExists(configuration.routeName)) {
      if (ManagementRepositoryClientBloc.router
          .canUseRoute(configuration.routeName)) {
        _path = configuration;
        bloc.swapRoutes(
            RouteChange(configuration.routeName, params: configuration.params));
      } else {
        _stashedRoutePath = configuration;
        notifyListeners();
      }
    } else {
      _path = configuration;
      bloc.routeSlot(RouteSlot.nowhere);
    }
  }

  @override
  GlobalKey<NavigatorState>? get navigatorKey => _navigatorKey;
}

class FHRouteInformationParser extends RouteInformationParser<FHRoutePath> {
  @override
  Future<FHRoutePath> parseRouteInformation(
      RouteInformation routeInformation) async {
    final uri = routeInformation.uri;

    if (uri.pathSegments.isEmpty) {
      return FHRoutePath('/');
    }

    if (uri.pathSegments.length == 1) {
      final path = uri.pathSegments[0];
      return FHRoutePath(path, params: uri.queryParametersAll);
    }

    return FHRoutePath('/');
  }

  @override
  RouteInformation restoreRouteInformation(FHRoutePath configuration) {
    return configuration.make();
  }
}

class NavigationProviderBloc implements Bloc {
  final ManagementRepositoryClientBloc bloc;
  final routeInfoParser = FHRouteInformationParser();
  final FHRouteDelegate routeDelegate;

  NavigationProviderBloc(this.bloc) : routeDelegate = FHRouteDelegate(bloc);

  @override
  void dispose() {
    routeDelegate.dispose();
  }
}
