import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/setup/page2_widget.dart';
import 'package:open_admin_app/widgets/setup/setup_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

class _FakeSetupApi implements SetupServiceApi {
  final sent = <SetupSiteAdmin>[];

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName != #setupSiteAdmin) return super.noSuchMethod(invocation);
    sent.add(invocation.positionalArguments.single);
    // refused as it isn't a web address, so that the browser isn't sent anywhere
    return Future.value(TokenizedPerson(redirectUrl: 'javascript:void(0)'));
  }
}

class _FakeClient implements ManagementRepositoryClientBloc {
  @override
  final _FakeSetupApi setupApi = _FakeSetupApi();
  @override
  late final ServerCapabilities identityProviders = ServerCapabilities(this, ApiClient(basePath: ''));

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  late _FakeClient client;

  setUp(() => client = _FakeClient());

  Future<SetupBloc> open(WidgetTester tester, List<String> providers) async {
    client.identityProviders.identityProviders = providers;
    final bloc = SetupBloc(client);
    bloc.setupState.listen((_) {}, onError: (_) {});
    addTearDown(bloc.dispose);
    await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(body: SetupPage2Widget(bloc: bloc))));
    return bloc;
  }

  Future<void> submit(WidgetTester tester) async {
    await tester.enterText(find.byType(TextFormField).first, 'Omu & Co');
    await tester.enterText(find.byType(TextFormField).last, 'Kwong Pastry');
    await tester.tap(find.text('Submit'));
    await tester.pumpAndSettle();
  }

  testWidgets('with only one external provider, setup needs nobody\'s name, email or password', (tester) async {
    final bloc = await open(tester, ['oauth2-keycloak']);
    expect(bloc.current, SetupPage.page2);
    expect(find.text('Back'), findsNothing, reason: 'there is no first page to go back to');

    await submit(tester);

    final sent = client.setupApi.sent.single;
    expect(sent.organizationName, 'Omu & Co');
    expect(sent.portfolio, 'Kwong Pastry');
    expect([sent.name, sent.emailAddress, sent.password], [null, null, null]);
    expect(bloc.current, SetupPage.page3);
  });

  testWidgets('with passwords, setup sends who the administrator is', (tester) async {
    final bloc = await open(tester, ['local', 'oauth2-keycloak']);
    bloc
      ..name = 'Ormkorn'
      ..email = 'orm@omuandco.example'
      ..pw1 = 'char-siu-always-wonder'
      ..nextPage();
    expect(find.text('Back'), findsOneWidget);

    await submit(tester);

    final sent = client.setupApi.sent.single;
    expect([sent.name, sent.emailAddress, sent.password],
        ['Ormkorn', 'orm@omuandco.example', 'char-siu-always-wonder']);
  });
}
