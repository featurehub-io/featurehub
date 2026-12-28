import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/routes/fh_navigator.dart';
import 'package:open_admin_app/routes/redirect_route.dart';

// Someone opening the address of a page there is nothing to show at, who hasn't signed in

class _Valley implements StreamValley {
  @override
  Stream<String?> get globalRefresherStream => const Stream.empty();
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  final slots = StreamController<RouteSlot>();
  final routes = StreamController<RouteChange?>();

  @override
  final StreamValley streamValley = _Valley();
  @override
  Stream<RouteSlot> get siteInitialisedStream => slots.stream;
  @override
  Stream<RouteChange?> get routeChangedStream => routes.stream;
  @override
  bool get isLoggedIn => false;
  @override
  bool get userIsSuperAdmin => false;
  @override
  bool get userIsCurrentPortfolioAdmin => false;
  @override
  void swapRoutes(RouteChange route) => routes.add(route);
  @override
  void dispose() {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  late _Client client;
  late FHRouteDelegate delegate;

  Future<void> open(WidgetTester tester, String address) async {
    client = _Client();
    final router = FHRouter(mrBloc: client, notFoundHandler: Handler(handlerFunc: (_, _) => const Text('not found')));
    void page(String route, Widget child) => router.define(route,
        handler: Handler(handlerFunc: (_, _) => child),
        routeSlots: [RouteSlot.login],
        permissionType: PermissionType.login,
        wrapInScaffold: false);
    page('/login', const Text('sign in'));
    page('/register-url', const Text('register'));
    page('/forgot-password',
        const RedirectRoute(from: '/forgot-password', to: '/login', child: Text('on the way')));
    ManagementRepositoryClientBloc.router = router;
    routeSlotMappings = {
      RouteSlot.login: RouteSlotMapping(
          routePermission: RouteSlot.login,
          acceptablePermissionTypes: [PermissionType.login],
          initialRoute: '/login')
    };

    delegate = FHRouteDelegate(client);
    addTearDown(delegate.dispose);
    await tester.pumpWidget(BlocProvider<ManagementRepositoryClientBloc>(
        creator: (_, _) => client,
        child: MaterialApp.router(
            routerDelegate: delegate,
            routeInformationParser: FHRouteInformationParser(),
            routeInformationProvider: PlatformRouteInformationProvider(
                initialRouteInformation: RouteInformation(uri: Uri.parse(address))))));
    client.slots.add(RouteSlot.login);
    await tester.pumpAndSettle();
  }

  testWidgets('they are taken to the other page, and its address', (tester) async {
    await open(tester, '/forgot-password');
    expect(find.text('sign in'), findsOneWidget);
    expect(delegate.currentConfiguration.routeName, '/login');
  });

  testWidgets('they are left alone if they have gone elsewhere since', (tester) async {
    await open(tester, '/register-url');
    client.swapRoutes(RouteChange.redirect('/forgot-password', '/login'));
    await tester.pumpAndSettle();
    expect(find.text('register'), findsOneWidget);
    expect(delegate.currentConfiguration.routeName, '/register-url');
  });
}
