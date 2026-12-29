import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_widget.dart';
import 'package:open_admin_app/widgets/setup/page2_widget.dart';
import 'package:open_admin_app/widgets/setup/setup_bloc.dart';
import 'package:open_admin_app/widgets/stepper/stepper_container.dart';
import 'package:openapi_dart_common/openapi.dart';

// The first pages people see, and the portfolio dialogs, are in the language the Admin UI is in

class _Valley implements StreamValley {
  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream => Stream.value(ReleasedPortfolio(
      portfolio: Portfolio(id: 'p-omu', name: '鄺玲玲', version: 1),
      currentPortfolioOrSuperAdmin: true,
      currentPortfolioFeatureCreator: true,
      currentPortfolioGroupManager: true,
      currentPortfolioStrategyEditor: true,
      currentPortfolioStrategyEditDelete: true));

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  /// what it told the person, in snackbars and errors
  final said = <String>[];

  @override
  final StreamValley streamValley = _Valley();

  @override
  void addSnackbar(Widget? content) => said.add((content as Text).data!);

  @override
  void customError({String messageTitle = 'failure', String messageBody = ''}) => said.add(messageTitle);

  @override
  void removeOverlay() {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Portfolios implements PortfolioBloc {
  bool nameTaken = false;

  @override
  final _Client mrClient = _Client();

  Future<void> _save() async {
    if (nameTaken) throw ApiException(409, '');
  }

  @override
  Future createPortfolio(String name, String desc) => _save();
  @override
  Future updatePortfolio(Portfolio portfolio, String name, String description) => _save();
  @override
  Future<bool> deletePortfolio(String id, bool includeGroups, bool includeApplications) async => true;
  @override
  Future refreshPortfolios() async {}
  @override
  void triggerSearch(String? s) {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Setup implements SetupBloc {
  // so that the way back to it is shown too
  @override
  bool get canGoToPage1 => true;
  @override
  String? orgName, portfolio;

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

Future<void> _show(WidgetTester tester, Widget page, {String language = 'zh'}) async {
  await tester.pumpWidget(MaterialApp(
    locale: Locale(language),
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(body: page),
  ));
  await tester.pumpAndSettle();
}

final _english = RegExp('[A-Za-z]{2,}');

/// the English on the page: field labels, hints, errors and tooltips as well as its text
List<String> _englishShown(WidgetTester tester) => [
      ...tester.widgetList<Text>(find.byType(Text)).map((t) => t.data ?? ''),
      ...tester.widgetList<Tooltip>(find.byType(Tooltip)).map((t) => t.message ?? ''),
    ].where(_english.hasMatch).toList();

void main() {
  late _Portfolios portfolios;
  setUp(() => portfolios = _Portfolios());

  final portfolio = Portfolio(id: 'p-omu', name: '鄺玲玲', description: '小籠包和豆腐', version: 1);

  testWidgets('the second page of the first-run setup', (tester) async {
    await _show(tester, SetupPage2Widget(bloc: _Setup()));
    expect(_englishShown(tester), isEmpty);

    // and what it says about empty fields
    await tester.tap(find.text('提交'));
    await tester.pumpAndSettle();
    expect(_englishShown(tester), isEmpty);
    expect(find.text('请输入您的组织名称'), findsOneWidget);
    expect(find.text('请输入您的第一个项目组合的名称'), findsOneWidget);
  });

  for (final (title, button, existing) in [('创建新项目组合', '创建', null), ('编辑项目组合', '更新', portfolio)]) {
    testWidgets('the portfolio dialog: $title', (tester) async {
      Future<void> save(String name, String description) async {
        await tester.enterText(find.byType(TextFormField).first, name);
        await tester.enterText(find.byType(TextFormField).last, description);
        await tester.tap(find.text(button));
        await tester.pumpAndSettle();
      }

      await _show(tester, PortfolioUpdateDialogWidget(bloc: portfolios, portfolio: existing));
      expect(find.text(title), findsOneWidget);
      expect(_englishShown(tester), isEmpty);

      // too long: the field counts an emoji as one character, and the server as two
      for (final (name, description) in [('', ''), ('玲', '玲'), ('鄺玲玲的豆腐', '🧁' * 200)]) {
        await save(name, description);
        expect(_englishShown(tester), isEmpty, reason: '"$name" and "$description"');
        expect(portfolios.mrClient.said, isEmpty, reason: 'it was not sent');
      }

      portfolios.nameTaken = true;
      await save('鄺玲玲的豆腐', '小籠包和豆腐');
      portfolios.nameTaken = false;
      await save('鄺玲玲的豆腐', '小籠包和豆腐');
      expect(portfolios.mrClient.said, hasLength(2));
      expect(portfolios.mrClient.said, everyElement(allOf(contains('鄺玲玲的豆腐'), isNot(contains(_english)))));
    });
  }

  testWidgets('deleting a portfolio', (tester) async {
    await _show(tester, PortfolioDeleteDialogWidget(portfolio: portfolio, bloc: portfolios));
    expect(_englishShown(tester), isEmpty);

    await tester.tap(find.text('删除'));
    await tester.pumpAndSettle();
    expect(portfolios.mrClient.said, [allOf(contains('鄺玲玲'), isNot(contains(_english)))]);
  });

  testWidgets('the button that opens quick setup', (tester) async {
    await _show(tester, StepperRocketButton(mrBloc: portfolios.mrClient));
    expect(find.byIcon(Icons.rocket), findsOneWidget);
    expect(_englishShown(tester), isEmpty);
  });

  testWidgets('what they say in English when something is saved or deleted', (tester) async {
    for (final (existing, button) in [(null, 'Create'), (portfolio, 'Update')]) {
      await _show(tester, PortfolioUpdateDialogWidget(key: UniqueKey(), bloc: portfolios, portfolio: existing),
          language: 'en');
      await tester.enterText(find.byType(TextFormField).first, 'kwong pastry');
      await tester.enterText(find.byType(TextFormField).last, 'always wonder');
      await tester.tap(find.text(button));
      await tester.pumpAndSettle();
    }
    await _show(tester, PortfolioDeleteDialogWidget(portfolio: portfolio, bloc: portfolios), language: 'en');
    await tester.tap(find.text('Delete'));
    await tester.pumpAndSettle();
    expect(portfolios.mrClient.said, [
      "Portfolio 'kwong pastry' created!",
      "Portfolio 'kwong pastry' updated!",
      "Portfolio '鄺玲玲' deleted!",
    ]);
  });

  test("the first setup page's title has its apostrophe", () {
    expect(lookupAppLocalizations(const Locale('en')).setupWelcomeTitle, "Let's get this party started!");
  });
}
