import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/widgets/access/access_controller.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';

/// Keeps the one that is opened on a permissions tab and the address of the page in step, so it can be linked to, and
/// the menu's option for the tab goes back to the table of everyone. While there are changes to save the tab is kept as it
/// is when another is chosen, so they are still there on coming back.
mixin AccessRouteMixin<W extends StatefulWidget> on AutomaticKeepAliveClientMixin<W> {
  AccessController? controller;
  StreamSubscription<RouteChange?>? _routes;

  /// the tab this is, and the name of what is opened, in the address
  String get tab;
  String get parameter;

  AccessController createController(ManageAppBloc bloc);

  @override
  bool get wantKeepAlive => controller != null && (controller!.changes > 0 || controller!.saving);

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (controller != null) return;
    final controls = controller = createController(BlocProvider.of<ManageAppBloc>(context));
    _follow(controls.mrClient.currentRoute);
    _routes = controls.mrClient.routeChangedStream.listen(_follow);
    controls.addListener(_show);
  }

  void _follow(RouteChange? route) {
    if (route?.route != '/app-settings' || route!.params['tab']?.firstOrNull != tab) return;
    controller?.open(route.params[parameter]?.firstOrNull);
  }

  void _show() {
    updateKeepAlive();
    final controls = controller!;
    final route = controls.mrClient.currentRoute;
    // until everyone has been read it isn't known whether what the address names is there
    if (controls.subjects == null || route?.route != '/app-settings' || route!.params['tab']?.firstOrNull != tab) return;
    final id = controls.openedId;
    if (route.params[parameter]?.firstOrNull == id) return;
    final params = {...route.params}..remove(parameter);
    if (id != null) params[parameter] = [id];
    controls.mrClient.swapRoutes(RouteChange('/app-settings', params: params));
  }

  @override
  void dispose() {
    _routes?.cancel();
    controller?.removeListener(_show);
    controller?.dispose();
    super.dispose();
  }
}
