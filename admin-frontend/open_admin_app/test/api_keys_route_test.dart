import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/api_keys_route.dart';
import 'package:open_admin_app/widget_creator.dart';
import 'package:open_admin_app/widgets/service-accounts/api_keys_extension.dart';
import 'package:open_admin_app/widgets/service-accounts/service_accounts_env_bloc.dart';
import 'package:rxdart/rxdart.dart';

class _StreamValley implements StreamValley {
  final applications = BehaviorSubject<List<Application>>.seeded([]);

  @override
  Stream<List<Application>> get currentPortfolioApplicationsStream =>
      applications.stream;

  @override
  List<Application> get currentPortfolioApplications => applications.value;

  @override
  Stream<String?> get currentAppIdStream => Stream.value('app-kwong');

  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream => const Stream.empty();

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final StreamValley streamValley;

  _Client(this.streamValley);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _EnvBloc implements ServiceAccountEnvBloc {
  final environments = BehaviorSubject<ServiceAccountEnvironments>();

  @override
  final ManagementRepositoryClientBloc mrClient;

  _EnvBloc(this.mrClient);

  @override
  Stream<ServiceAccountEnvironments> get serviceAccountEnvironmentsStream =>
      environments.stream;

  @override
  void dispose() {}

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// only a header, naming the application it was given
class _HeaderExtension implements ApiKeysExtension {
  @override
  bool isEnabled(Map<String, dynamic> config) => true;

  @override
  Widget header(BuildContext context, Application application,
          ServiceAccountEnvironments data) =>
      Text('header ${application.name}');

  @override
  dynamic noSuchMethod(Invocation invocation) =>
      invocation.memberName == #hasRowDetail ? false : null;
}

class _Creator extends WidgetCreator {
  @override
  ApiKeysExtension? apiKeysExtension(ManagementRepositoryClientBloc client) =>
      _HeaderExtension();
}

final _application =
    Application(id: 'app-kwong', name: 'kwong pastry', version: 1);

final _environments = ServiceAccountEnvironments([
  Environment(
      id: 'env-isaan', applicationId: 'app-kwong', name: 'isaan', version: 1)
], [
  ServiceAccount(id: 'sa-orm', name: 'orm', permissions: [
    ServiceAccountPermission(
        environmentId: 'env-isaan', permissions: [RoleType.READ])
  ])
]);

/// shows the page with [_HeaderExtension], before the service accounts have loaded
Future<_EnvBloc> _pumpRoute(WidgetTester tester, _StreamValley valley) async {
  tester.view.physicalSize = const Size(2800, 1400);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);
  final original = widgetCreator;
  widgetCreator = _Creator();
  addTearDown(() => widgetCreator = original);

  final bloc = _EnvBloc(_Client(valley));
  addTearDown(valley.applications.close);
  addTearDown(bloc.environments.close);

  await tester.pumpWidget(MaterialApp(
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(
      body: SingleChildScrollView(
        child: BlocProvider<ServiceAccountEnvBloc>(
            creator: (_, _) => bloc, child: const ApiKeysRoute()),
      ),
    ),
  ));
  return bloc;
}

void main() {
  testWidgets(
      'the extension\'s header appears when the applications load after the service accounts',
      (tester) async {
    final valley = _StreamValley();
    final bloc = await _pumpRoute(tester, valley);

    bloc.environments.add(_environments);
    await tester.pumpAndSettle();
    expect(find.text('orm'), findsOneWidget);
    expect(find.textContaining('header'), findsNothing);

    valley.applications.add([_application]);
    await tester.pumpAndSettle();
    expect(find.text('header kwong pastry'), findsOneWidget);
  });

  testWidgets(
      'the extension\'s header is in the first frame with the service accounts when the applications have loaded',
      (tester) async {
    final valley = _StreamValley()..applications.add([_application]);
    final bloc = await _pumpRoute(tester, valley);
    expect(find.text('orm'), findsNothing);

    bloc.environments.add(_environments);
    // one frame only: a second would show the header even if the first left it out
    await tester.pump();
    expect(find.text('orm'), findsOneWidget);
    expect(find.text('header kwong pastry'), findsOneWidget);
  });
}
