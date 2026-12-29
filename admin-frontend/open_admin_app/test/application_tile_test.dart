import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/apps_route.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/apps/apps_bloc.dart';
import 'package:rxdart/rxdart.dart';

class _Capabilities implements ServerCapabilities {
  @override
  bool get dacha1Enabled => false;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Valley implements StreamValley {
  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream => Stream.value(ReleasedPortfolio(
      portfolio: Portfolio(id: 'p1', name: 'Omu&Co', version: 1),
      currentPortfolioOrSuperAdmin: true,
      currentPortfolioFeatureCreator: true,
      currentPortfolioGroupManager: true,
      currentPortfolioStrategyEditor: true,
      currentPortfolioStrategyEditDelete: true));

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final StreamValley streamValley = _Valley();
  @override
  final ServerCapabilities identityProviders = _Capabilities();

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Apps implements AppsBloc {
  @override
  final ManagementRepositoryClientBloc mrClient = _Client();
  @override
  final BehaviorSubject<List<Application>> currentApplicationsStream;

  _Apps(Application application) : currentApplicationsStream = BehaviorSubject.seeded([application]);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

Application _application({String description = 'Char siu buns', int environments = 0, int features = 0}) => Application(
    id: 'a1',
    name: 'Kwong Pastry',
    description: description,
    version: 1,
    environments: [
      for (var i = 0; i < environments; i++) Environment(id: 'e$i', name: 'isaan $i', version: 1, applicationId: 'a1')
    ],
    features: [
      for (var i = 0; i < features; i++) Feature(id: 'f$i', key: 'TOFU_$i', name: 'Tofu $i', valueType: FeatureValueType.BOOLEAN, version: 1)
    ]);

void main() {
  Future<void> show(WidgetTester tester, Application application, {Locale locale = const Locale('en')}) async {
    // the test font is taller than the real one, which the tile is laid out for
    final report = FlutterError.onError;
    FlutterError.onError = (e) => '${e.exception}'.contains('overflowed') ? null : report?.call(e);
    addTearDown(() => FlutterError.onError = report);
    await tester.pumpWidget(MaterialApp(
        theme: myTheme,
        locale: locale,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
            body: SingleChildScrollView(
                child: BlocProvider<AppsBloc>(
                    creator: (_, _) => _Apps(application), child: const AppsRoute(createApp: false))))));
    await tester.pumpAndSettle();
    FlutterError.onError = report;
  }

  /// what a screen reader says for the tile, a line for each part
  SemanticsData tile(WidgetTester tester) => tester.getSemantics(find.text('Kwong Pastry')).getSemanticsData();

  for (final (application, locale, says) in [
    (
      _application(environments: 3, features: 2),
      'en',
      'Kwong Pastry\nChar siu buns\n3 environments\n2 features',
    ),
    (_application(environments: 1, features: 1), 'en', 'Kwong Pastry\nChar siu buns\n1 environment\n1 feature'),
    (_application(environments: 1), 'en', 'Kwong Pastry\nChar siu buns\n1 environment'),
    (_application(environments: 3, features: 2), 'zh', 'Kwong Pastry\nChar siu buns\n3 个环境\n2 个功能标志'),
  ]) {
    testWidgets('a tile is read out as "${says.replaceAll('\n', ', ')}"', (tester) async {
      final semantics = tester.ensureSemantics();
      await show(tester, application, locale: Locale(locale));
      expect(tile(tester).label, says);
      expect(tile(tester).tooltip, isEmpty, reason: 'the web reads it out before the rest');
      expect(tile(tester).hasAction(SemanticsAction.tap), isTrue);
      semantics.dispose();
    });
  }

  testWidgets('the counts still say what they are to the mouse', (tester) async {
    await show(tester, _application(environments: 3, features: 2));
    final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
    addTearDown(mouse.removePointer);
    await mouse.addPointer(location: Offset.zero);
    for (final (number, says) in [('3', 'Environments'), ('2', 'Feature flags')]) {
      expect(find.text(says), findsNothing);
      await mouse.moveTo(tester.getCenter(find.text(number)));
      await tester.pumpAndSettle(const Duration(seconds: 1));
      expect(find.text(says), findsOneWidget);
    }
  });
}
