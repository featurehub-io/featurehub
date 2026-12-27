import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/utils/custom_scroll_behavior.dart';
import 'package:open_admin_app/widgets/apps/group_permissions_widget.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/apps/service_account_permissions_widget.dart';
import 'package:open_admin_app/widgets/apps/webhook/integration_panel_widget.dart';
import 'package:open_admin_app/widgets/common/application_drop_down.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/link_to_applications_page.dart';
import 'package:open_admin_app/widgets/environments/env_list_widget.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';

class ManageAppRoute extends StatefulWidget {
  final bool createEnvironment;
  const ManageAppRoute(this.createEnvironment, {super.key});

  @override
  ManageAppRouteState createState() => ManageAppRouteState();
}

class ManageAppRouteState extends State<ManageAppRoute> {
  ManageAppBloc? bloc;

  @override
  void initState() {
    super.initState();

    bloc = BlocProvider.of<ManageAppBloc>(context);
  }

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<ManageAppBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView("app-editing");
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        FHHeader(
          title: l10n.appSettingsTitle,
        ),
        const SizedBox(height: 16.0),
        StreamBuilder<List<Application>>(
            stream:
                bloc.mrClient.streamValley.currentPortfolioApplicationsStream,
            builder: (context, snapshot) {
              if (snapshot.hasData && snapshot.data!.isNotEmpty) {
                return Container(
                    padding: const EdgeInsets.only(left: 8, bottom: 8),
                    child: ApplicationDropDown(
                        applications: snapshot.data!, bloc: bloc));
              } else {
                bloc.setApplicationId(bloc.mrClient.currentAid);
                return Container(
                    padding: const EdgeInsets.only(left: 8, top: 15),
                    child: Row(
                      children: [
                        FHSelectableText(
                            l10n.noApplicationsInPortfolio,
                            style: Theme.of(context).textTheme.bodySmall),
                        const Padding(
                          padding: EdgeInsets.only(left: 8.0),
                          child: LinkToApplicationsPage(),
                        ),
                      ],
                    ));
              }
            }),
        const SizedBox(height: 8.0),
        const FHPageDivider(),
        StreamBuilder(
            stream: bloc.pageStateStream,
            builder: (context, envSnapshot) {
              //check we have all the initial data like Application and Environments
              if (envSnapshot.data == ManageAppPageState.initialState) {
                return const Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: <Widget>[
                    ManageAppWidget(),
                  ],
                );
              } else if (envSnapshot.data == ManageAppPageState.loadingState) {
                return Container();
              }
              return Container();
            }),
      ],
    );
  }

  @override
  void didUpdateWidget(ManageAppRoute oldWidget) {
    super.didUpdateWidget(oldWidget);
    _createEnvironmentCheck();
  }

  void _createEnvironmentCheck() {
    if (widget.createEnvironment && bloc != null) {
      WidgetsBinding.instance.addPostFrameCallback((timeStamp) {
        _createEnvironment(bloc!);
      });
    }
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _createEnvironmentCheck();
  }

  void _createEnvironment(ManageAppBloc bloc) {
    bloc.mrClient.addOverlay((BuildContext context) {
      return EnvUpdateDialogWidget(
        bloc: bloc,
      );
    });
  }
}

class ManageAppWidget extends StatefulWidget {
  const ManageAppWidget({super.key});

  @override
  ManageAppWidgetState createState() => ManageAppWidgetState();
}

class ManageAppWidgetState extends State<ManageAppWidget>
    with SingleTickerProviderStateMixin {
  StreamSubscription<RouteChange?>? _routeChange;
  TabController? _controller;
  ManagementRepositoryClientBloc? bloc;

  @override
  void initState() {
    super.initState();

    // no animation: opening the setup progress panel while a tab change was animating (within about 300ms of it)
    // narrowed the page mid-slide, and the tab view settled on the Integrations tab instead
    _controller =
        TabController(vsync: this, length: 4, animationDuration: Duration.zero);
    _controller?.addListener(tabChangeListener);
  }

  void tabChangeListener() {
    final tabName = switch (_controller?.index) {
      0 => 'environments',
      1 => 'group-permissions',
      2 => 'service-accounts',
      3 => 'integrations',
      _ => 'environments',
    };
    // Preserve all existing params (e.g. service-account) and only update tab.
    final params = Map<String, List<String>>.from(
        bloc?.currentRoute?.params ?? {});
    params['tab'] = [tabName];
    bloc?.swapRoutes(RouteChange('/app-settings', params: params));
  }

  @override
  void dispose() {
    super.dispose();
    _controller?.dispose();
    if (_routeChange != null) {
      _routeChange!.cancel();
      _routeChange = null;
    }
  }

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<ManageAppBloc>(context);
    this.bloc = bloc.mrClient;
    final ScrollController controllerTab1 = ScrollController();
    final ScrollController controllerTab2 = ScrollController();
    final ScrollController controllerTab3 = ScrollController();
    final ScrollController controllerTab4 = ScrollController(); // webhooks

    return Padding(
      padding: const EdgeInsets.all(8.0),
      child: Column(
        children: <Widget>[
          ScrollConfiguration(
            behavior: CustomScrollBehavior(),
            child: TabBar(
              indicatorSize: TabBarIndicatorSize.label,
              controller: _controller,
              labelStyle: MediaQuery.of(context).size.width >= FHWindow.medium
                  ? const TextStyle(fontSize: 14.0, fontWeight: FontWeight.bold)
                  : const TextStyle(
                      fontSize: 12.0, fontWeight: FontWeight.bold),
              tabs: [
                Tab(
                  child: Text(AppLocalizations.of(context)!.tabEnvironments),
                ),
                Tab(
                  child: Text(AppLocalizations.of(context)!.tabGroupPermissions),
                ),
                Tab(
                  child: Container(
                    decoration: BoxDecoration(
                      borderRadius: FHRadius.full,
                    ),
                    child: Align(
                      alignment: Alignment.center,
                      child: Text(AppLocalizations.of(context)!.tabServiceAccountPermissions),
                    ),
                  ),
                ),
                if (bloc.mrClient.identityProviders.integrationsEnabled)
                  Tab(child: Text(AppLocalizations.of(context)!.tabIntegrations))
              ],
            ),
          ),
          SizedBox(
            height: MediaQuery.of(context).size.height - 265,
            child: TabBarView(
              physics: const NeverScrollableScrollPhysics(),
              controller: _controller,
              children: [
                //Environments
                ScrollConfiguration(
                  behavior: CustomScrollBehavior(),
                  child: SingleChildScrollView(
                    physics: const ClampingScrollPhysics(),
                    controller: controllerTab1,
                    child: Column(
                      children: <Widget>[
                        Padding(
                          padding: const EdgeInsets.only(top: 12.0),
                          child: addEnvWidget(context, bloc),
                        ),
                        const EnvListWidget()
                      ],
                    ),
                  ),
                ),
                // Groups permissions
                ScrollConfiguration(
                  behavior: CustomScrollBehavior(),
                  child: SingleChildScrollView(
                    physics: const ClampingScrollPhysics(),
                    controller: controllerTab2,
                    child: const Column(
                      children: <Widget>[
                        GroupPermissionsWidget(),
                      ],
                    ),
                  ),
                ),
                // Service accounts
                ScrollConfiguration(
                  behavior: CustomScrollBehavior(),
                  child: SingleChildScrollView(
                    physics: const ClampingScrollPhysics(),
                    controller: controllerTab3,
                    child: const Column(
                      children: <Widget>[
                        ServiceAccountPermissionsWidget(),
                      ],
                    ),
                  ),
                ),
                if (bloc.mrClient.identityProviders.capabilityWebhooks)
                  ScrollConfiguration(
                    behavior: CustomScrollBehavior(),
                    child: SingleChildScrollView(
                      physics: const ClampingScrollPhysics(),
                      controller: controllerTab4,
                      child: const Column(
                        children: <Widget>[
                          IntegrationPanelWidget(),
                        ],
                      ),
                    ),
                  ),
              ],
            ),
          )
        ],
      ),
    );
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();

    bloc = BlocProvider.of(context);

    if (_routeChange != null) {
      _routeChange!.cancel();
    }

    var mrClient = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    _routeChange = mrClient.routeChangedStream.listen((routeChange) {
      if (routeChange?.route == '/app-settings') {
        switch (routeChange!.params['tab']![0]) {
          case 'environments':
            if (_controller?.index != 0) _controller!.animateTo(0);
            break;
          case 'group-permissions':
            if (_controller?.index != 1) _controller!.animateTo(1);
            break;
          case 'service-accounts':
            if (_controller?.index != 2) _controller!.animateTo(2);
            break;
          case 'integrations':
            final target =
                mrClient.identityProviders.capabilityWebhooks ? 3 : 0;
            if (_controller?.index != target) _controller!.animateTo(target);
            break;
          default:
            if (_controller?.index != 0) _controller!.animateTo(0);
            break;
        }
      }
    });
  }
}
