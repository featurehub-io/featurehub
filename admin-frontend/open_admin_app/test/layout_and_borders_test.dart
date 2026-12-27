import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/maintenance/maintenance_info.dart';
import 'package:open_admin_app/routes/setup_route.dart';
import 'package:open_admin_app/routes/signin_route.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_key_value_table.dart';
import 'package:open_admin_app/widgets/feature-groups/environment_drop_down.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_groups_bloc.dart';
import 'package:open_admin_app/widgets/navigation/nav_context_bar.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';
import 'package:shared_preferences/shared_preferences.dart';

class _Valley implements StreamValley {
  final portfolios = BehaviorSubject<List<Portfolio>>.seeded([]);
  final portfolio = BehaviorSubject<ReleasedPortfolio>();
  final portfolioId = BehaviorSubject<String?>.seeded(null);
  final app = BehaviorSubject<ReleasedApplication>();
  final environments = BehaviorSubject<List<Environment>>.seeded([]);

  @override
  Stream<List<Portfolio>> get portfolioListStream => portfolios;
  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream => portfolio;
  @override
  Stream<String?> get currentPortfolioIdStream => portfolioId;
  @override
  Stream<ReleasedApplication> get currentAppStream => app;
  @override
  Stream<String?> get currentAppIdStream => const Stream.empty();
  @override
  Stream<String?> get currentEnvIdStream => const Stream.empty();
  @override
  Stream<List<Environment>> get currentApplicationEnvironmentsStream => environments;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final _Valley streamValley = _Valley();
  @override
  late ServerCapabilities identityProviders = ServerCapabilities(this, ApiClient(basePath: 'https://omuandco.example'));
  @override
  final BehaviorSubject<bool> menuOpened = BehaviorSubject.seeded(false);
  @override
  Stream<Person> get personStream => const Stream.empty();
  @override
  Stream<Widget?> get snackbarStream => const Stream.empty();
  @override
  Stream<WidgetBuilder?> get overlayStream => const Stream.empty();
  @override
  Stream<FHError?> get errorStream => const Stream.empty();
  @override
  Stream<MaintenanceInfo?> get activeMaintenanceStream => const Stream.empty();
  @override
  Stream<MaintenanceInfo?> get pendingMaintenanceStream => const Stream.empty();
  @override
  bool get isLoggedIn => false;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _GroupsBloc implements FeatureGroupsBloc {
  @override
  final ManagementRepositoryClientBloc mrClient;
  _GroupsBloc(this.mrClient);

  @override
  Future<void> getCurrentFeatureGroups(String? envId, String? appId) async {}

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

void main() {
  late _Client client;

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    client = _Client();
  });

  Future<void> show(WidgetTester tester, Widget page, {ThemeData? theme}) async {
    addTearDown(tester.view.reset);
    tester.view.devicePixelRatio = 1;
    await tester.pumpWidget(BlocProvider<ManagementRepositoryClientBloc>(
        creator: (_, _) => client,
        child: MaterialApp(
          theme: theme ?? myTheme,
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: page,
        )));
    await tester.pumpAndSettle();
  }

  for (final (name, page) in [('signing in', const SigninWrapperWidget()), ('setup', const SetupWrapperWidget())]) {
    testWidgets('making the window narrower and wider while $name keeps what has been typed', (tester) async {
      tester.view.physicalSize = const Size(1200, 1600);
      await show(tester, Scaffold(body: page));
      final email = find.widgetWithText(TextFormField, 'Email address');
      await tester.enterText(email, 'ling@khonkaen.example');
      await tester.pumpAndSettle();
      expect(tester.getSize(email).width, lessThan(500));

      for (final width in [500.0, 1200.0]) {
        tester.view.physicalSize = Size(width, 1600);
        await tester.pumpAndSettle();
        expect(find.text('ling@khonkaen.example'), findsOneWidget, reason: '$width wide');
      }
    });
  }

  for (final (mode, theme) in [('light', myTheme), ('dark', darkTheme)]) {
    testWidgets("a key and value table's lines, its fields' only border, are the colour of a field's in $mode",
        (tester) async {
      await show(
          tester,
          Scaffold(
              body: FHKeyValueTable(nameHeader: 'Name', valueHeader: 'Value', rows: [
            FHKeyValueRow(
                id: 1, name: 'chago', value: 'uni', onNameChanged: (_) {}, onValueChanged: (_) {},
                trailing: const SizedBox())
          ])),
          theme: theme);
      final border = tester.widget<Table>(find.byType(Table)).border!;
      for (final side in [border.top, border.left, border.horizontalInside, border.verticalInside]) {
        expect(side.color, theme.colorScheme.outline);
      }
    });
  }

  testWidgets("the environment dropdown on Feature Groups has only the dropdown's own border", (tester) async {
    await show(tester, Scaffold(body: EnvironmentDropDown(bloc: _GroupsBloc(client))));
    expect(find.text('No environments available'), findsOneWidget);

    client.streamValley.environments.add([Environment(id: 'isaan', name: 'Isaan', version: 1, applicationId: 'omu')]);
    await tester.pumpAndSettle();
    final dropdown = find.byType(FHDropdownButton<String>);
    expect(dropdown, findsOneWidget);
    expect(find.text('Isaan'), findsOneWidget);
    expect(find.ancestor(of: dropdown, matching: find.byType(OutlinedButton)), findsNothing);
    expect(tester.getSize(dropdown).width, lessThanOrEqualTo(200));
  });

  testWidgets('the top bar has a / only between a portfolio and its application', (tester) async {
    await show(tester, Scaffold(body: NavContextBar(mrClient: client)));
    expect(find.text('/'), findsNothing, reason: 'there are no portfolios');

    client.streamValley.portfolios.add([Portfolio(id: 'omu', name: 'Omu&co', version: 1)]);
    await tester.pumpAndSettle();
    expect(find.text('/'), findsNothing, reason: 'none is chosen, so there is no application button');

    client.streamValley.portfolioId.add('omu');
    await tester.pumpAndSettle();
    expect(find.text('/'), findsOneWidget);
  });
}
