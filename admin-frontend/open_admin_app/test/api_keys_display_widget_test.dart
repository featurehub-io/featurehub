import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/api_keys_route.dart';
import 'package:open_admin_app/widget_creator.dart';
import 'package:open_admin_app/widgets/service-accounts/api_keys_extension.dart';
import 'package:open_admin_app/widgets/service-accounts/service_accounts_env_bloc.dart';

/// adds a recognisable piece to each part of the screen it can, and records what it was asked for
class _FakeExtension implements ApiKeysExtension {
  final bool enabled;
  final bool hasColumn;
  final bool hasDetail;
  final bool hasTooltip;
  final configsSeen = <Map<String, dynamic>>[];
  Application? headerApplication;

  /// the environments whose detail was built
  final detailsBuilt = <String>[];

  _FakeExtension(
      {this.enabled = true,
      this.hasColumn = true,
      this.hasDetail = true,
      this.hasTooltip = true});

  @override
  bool isEnabled(Map<String, dynamic> config) {
    configsSeen.add(config);
    return enabled;
  }

  @override
  Widget header(BuildContext context, Application application,
      ServiceAccountEnvironments data) {
    headerApplication = application;
    return Text('header ${application.name} ${data.serviceAccounts.length}');
  }

  @override
  Widget? columnHeader(BuildContext context) =>
      hasColumn ? const Text('requests') : null;

  @override
  Widget rowCell(
          BuildContext context, ServiceAccount serviceAccount, Environment env) =>
      Text('cell ${serviceAccount.name} ${env.name}');

  @override
  bool hasRowDetail(ServiceAccount serviceAccount, Environment env) =>
      hasDetail;

  @override
  Widget rowDetail(
      BuildContext context, ServiceAccount serviceAccount, Environment env) {
    detailsBuilt.add(env.name);
    return Text('detail ${serviceAccount.name} ${env.name}');
  }

  @override
  Widget? keyTooltip(BuildContext context, ServiceAccount serviceAccount,
          Environment env, bool clientEval) =>
      hasTooltip
          ? Text('tip ${env.name} ${clientEval ? 'client' : 'server'}')
          : null;

  @override
  void dispose() {}
}

class _NoClient implements ManagementRepositoryClientBloc {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

final _app = Application(id: 'app-kwong', name: 'kwong pastry', version: 1);
final _isaan =
    Environment(
    id: 'env-isaan', applicationId: _app.id, name: 'isaan', version: 1);
final _khonKaen =
    Environment(
    id: 'env-khon-kaen', applicationId: _app.id, name: 'khon kaen', version: 1);

ServiceAccountPermission _perm(Environment env) => ServiceAccountPermission(
    environmentId: env.id,
    permissions: [RoleType.READ],
    sdkUrlClientEval: '${env.id}/ling*client',
    sdkUrlServerEval: '${env.id}/ling-server');

ServiceAccountEnvironments _data({Map<String, dynamic> config = const {}}) =>
    ServiceAccountEnvironments([
      _isaan,
      _khonKaen
    ], [
      ServiceAccount(
          id: 'sa-orm',
          name: 'orm',
          permissions: [_perm(_isaan), _perm(_khonKaen)]),
    ], config: config);

Future<void> _show(WidgetTester tester,
    {ApiKeysExtension? extension,
    ServiceAccountEnvironments? data,
    Application? application}) async {
  tester.view.physicalSize = const Size(2800, 1400);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);

  await tester.pumpWidget(MaterialApp(
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(
      body: SingleChildScrollView(
        child: ApiKeysDisplayWidget(
            serviceAccountEnvs: data ?? _data(),
            application: application ?? _app,
            extension: extension),
      ),
    ),
  ));
}

/// the extra content a tooltip of one of the copy buttons shows, if any
List<String> _tooltipExtras(WidgetTester tester) => tester
    .widgetList<Tooltip>(find.byType(Tooltip))
    .map((t) => t.richMessage)
    .whereType<WidgetSpan>()
    .map((span) => ((span.child as Column).children[1] as Text).data!)
    .toList();

void _expectTodaysLayout(WidgetTester tester) {
  expect(find.text('orm'), findsOneWidget);
  expect(find.text('isaan'), findsOneWidget);
  expect(find.text('khon kaen'), findsOneWidget);
  expect(find.textContaining('header'), findsNothing);
  expect(find.text('requests'), findsNothing);
  expect(find.textContaining('cell'), findsNothing);
  expect(find.byIcon(Icons.expand_more), findsNothing);
  expect(_tooltipExtras(tester), isEmpty);
  // the copy buttons keep their plain tooltip: the key itself
  expect(find.byTooltip('env-isaan/ling*client'), findsOneWidget);
  expect(find.byTooltip('env-khon-kaen/ling-server'), findsOneWidget);
}

void main() {
  testWidgets('with no extension the screen is as it always was',
      (tester) async {
    await _show(tester);

    _expectTodaysLayout(tester);
  });

  testWidgets(
      'an extension that is not enabled for the server settings changes nothing',
      (tester) async {
    final ext = _FakeExtension(enabled: false);

    await _show(tester, extension: ext, data: _data(config: {'chago': false}));

    _expectTodaysLayout(tester);
    expect(ext.configsSeen, [
      {'chago': false}
    ]);
  });

  testWidgets(
      'an enabled extension adds its header, column, cells and key tooltips',
      (tester) async {
    final ext = _FakeExtension();

    await _show(tester, extension: ext, data: _data(config: {'chago': true}));

    expect(ext.configsSeen.first, {'chago': true});
    expect(find.text('header kwong pastry 1'), findsOneWidget);
    expect(ext.headerApplication, _app);
    expect(find.text('requests'), findsOneWidget);
    expect(find.text('cell orm isaan'), findsOneWidget);
    expect(find.text('cell orm khon kaen'), findsOneWidget);
    expect(
        _tooltipExtras(tester),
        unorderedEquals([
          'tip isaan client',
          'tip isaan server',
          'tip khon kaen client',
          'tip khon kaen server'
        ]));
  });

  testWidgets('a row shows its detail only when it is expanded',
      (tester) async {
    await _show(tester, extension: _FakeExtension());

    expect(find.byIcon(Icons.expand_more), findsNWidgets(2));
    expect(find.textContaining('detail'), findsNothing);

    await tester.tap(find.byKey(const Key('api-keys-expand-sa-orm-env-isaan')));
    await tester.pump();

    expect(find.text('detail orm isaan'), findsOneWidget);
    expect(find.text('detail orm khon kaen'), findsNothing);

    await tester.tap(find.byKey(const Key('api-keys-expand-sa-orm-env-isaan')));
    await tester.pump();

    expect(find.textContaining('detail'), findsNothing);
  });

  testWidgets('a detail is only built for a row that is expanded',
      (tester) async {
    final ext = _FakeExtension();
    await _show(tester, extension: ext);
    await _show(tester, extension: ext, data: _data());

    expect(find.byIcon(Icons.expand_more), findsNWidgets(2));
    expect(ext.detailsBuilt, isEmpty);

    await tester.tap(find.byKey(const Key('api-keys-expand-sa-orm-env-isaan')));
    await tester.pump();
    expect(ext.detailsBuilt, ['isaan']);

    await tester.tap(find.byKey(const Key('api-keys-expand-sa-orm-env-isaan')));
    await tester.pump();
    expect(ext.detailsBuilt, ['isaan']);
  });

  testWidgets('an expanded row does not leave another application\'s expanded',
      (tester) async {
    final ext = _FakeExtension();
    await _show(tester, extension: ext);
    await tester.tap(find.byKey(const Key('api-keys-expand-sa-orm-env-isaan')));
    await tester.pump();
    expect(find.text('detail orm isaan'), findsOneWidget);

    // the same environments again, as after a refresh: it stays expanded
    await _show(tester, extension: ext, data: _data());
    expect(find.text('detail orm isaan'), findsOneWidget);

    // another application's environment, in the same place
    final uni =
        Environment(id: 'env-uni', applicationId: 'app-uni', name: 'uni', version: 1);
    await _show(tester,
        extension: ext,
        data: ServiceAccountEnvironments([
          uni
        ], [
          ServiceAccount(id: 'sa-orm', name: 'orm', permissions: [_perm(uni)])
        ]));
    expect(find.text('uni'), findsOneWidget);
    expect(find.textContaining('detail'), findsNothing);

    // and another service account in the same environment
    await tester.tap(find.byKey(const Key('api-keys-expand-sa-orm-env-uni')));
    await tester.pump();
    await _show(tester,
        extension: ext,
        data: ServiceAccountEnvironments([
          uni
        ], [
          ServiceAccount(id: 'sa-fiona', name: 'fiona', permissions: [_perm(uni)])
        ]));
    expect(find.text('fiona'), findsOneWidget);
    expect(find.textContaining('detail'), findsNothing);
  });

  testWidgets(
      'rows cannot be expanded and there is no extra column when the extension has neither',
      (tester) async {
    await _show(tester,
        extension: _FakeExtension(
            hasColumn: false, hasDetail: false, hasTooltip: false));

    expect(find.text('header kwong pastry 1'), findsOneWidget);
    expect(find.byIcon(Icons.expand_more), findsNothing);
    expect(find.textContaining('cell'), findsNothing);
    expect(_tooltipExtras(tester), isEmpty);
    expect(find.byTooltip('env-isaan/ling*client'), findsOneWidget);
  });

  testWidgets('with an extra column each heading still lines up with its cells',
      (tester) async {
    await _show(tester, extension: _FakeExtension(hasDetail: false));

    // the left edge of each heading against the left edge of its column's cells
    void aligned(Finder heading, Finder cell) {
      final headingX = tester.getTopLeft(heading).dx;
      final cellX = tester.getTopLeft(cell).dx;
      // the card's margin and the row's padding put cells a little to the right
      expect(cellX - headingX, inInclusiveRange(0, 30),
          reason: 'heading at $headingX, cell at $cellX');
    }

    aligned(find.text('Environments'), find.text('isaan'));
    aligned(find.text('requests'), find.text('cell orm isaan'));
  });

  testWidgets('the expand button says what it does for which environment',
      (tester) async {
    await _show(tester, extension: _FakeExtension());

    expect(find.byTooltip('Show details for isaan'), findsOneWidget);
    expect(find.byTooltip('Show details for khon kaen'), findsOneWidget);

    await tester.tap(find.byKey(const Key('api-keys-expand-sa-orm-env-isaan')));
    await tester.pump();

    expect(find.byTooltip('Hide details for isaan'), findsOneWidget);
    expect(find.byTooltip('Show details for khon kaen'), findsOneWidget);
  });

  testWidgets(
      'a copy button with extra tooltip content still gives screen readers the key',
      (tester) async {
    final semantics = tester.ensureSemantics();

    await _show(tester, extension: _FakeExtension());

    for (final key in [
      'env-isaan/ling*client',
      'env-isaan/ling-server',
      'env-khon-kaen/ling*client',
      'env-khon-kaen/ling-server'
    ]) {
      expect(find.semantics.byPredicate((node) => node.tooltip == key),
          findsOne,
          reason: key);
    }
    expect(
        find.semantics
            .byPredicate((node) => node.tooltip.contains('\uFFFC')),
        findsNothing);

    semantics.dispose();
  });

  test('free-form config from the server reaches the screen as it was sent',
      () {
    final response = ApiKeysResponse.fromJson(jsonDecode('''
      {"serviceAccounts": [{"id": "sa-orm", "name": "orm", "version": 1}],
       "config": {"apiUsage": true, "limit": 3, "plan": "ling",
                  "nested": {"chago": [1, "fiona"]}, "nothing": null}}
    ''') as Map<String, dynamic>);

    expect(response.serviceAccounts.single.name, 'orm');
    expect(response.config['apiUsage'], isTrue);
    expect(response.config['limit'], 3);
    expect(response.config['plan'], 'ling');
    expect(response.config['nested'], {
      'chago': [1, 'fiona']
    });

    final ext = _FakeExtension();
    expect(enabledApiKeysExtension(ext, response.config), same(ext));
    expect(ext.configsSeen.single['apiUsage'], isTrue);
  });

  test('an empty config from the server is an empty map', () {
    final response = ApiKeysResponse.fromJson(
        jsonDecode('{"serviceAccounts": [], "config": {}}')
            as Map<String, dynamic>);

    expect(response.config, isEmpty);
  });

  test('open-source FeatureHub has no API Keys extension', () {
    expect(WidgetCreator().apiKeysExtension(_NoClient()), isNull);
  });
}
