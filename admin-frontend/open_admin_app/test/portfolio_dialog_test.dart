import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_widget.dart';

class _Client implements ManagementRepositoryClientBloc {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Bloc implements PortfolioBloc {
  final created = <(String, String)>[];

  @override
  final _Client mrClient = _Client();

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName == #createPortfolio) {
      final [name as String, description as String] = invocation.positionalArguments;
      created.add((name, description));
      return Future<void>.value();
    }
    if (const [#refreshPortfolios, #refresh].contains(invocation.memberName)) return Future<void>.value();
    return null;
  }
}

void main() {
  late _Bloc bloc;

  setUp(() => bloc = _Bloc());

  Future<void> create(WidgetTester tester, String description) async {
    await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(body: PortfolioUpdateDialogWidget(bloc: bloc))));
    final fields = find.byType(TextFormField);
    await tester.enterText(fields.first, 'kwong pastry');
    await tester.enterText(fields.last, description);
    await tester.tap(find.text('Create'));
    await tester.pump();
  }

  testWidgets('a description can be no longer than the server can store', (tester) async {
    await create(tester, 'k' * 300);
    expect(bloc.created, [('kwong pastry', 'k' * 255)]);
    expect(find.text('255/255'), findsOneWidget);
  });

  testWidgets('one the field counts as short enough, but the server does not, is refused before it is sent', (tester) async {
    // the server counts an emoji as two
    await create(tester, '🧁' * 200);
    expect(bloc.created, isEmpty);
    expect(find.text("Portfolio description can't be longer than 255 characters"), findsOneWidget);
  });

  testWidgets('the count under it is the one the limit uses, and shows when it is over', (tester) async {
    Color? colour(String count) => tester.widget<Text>(find.text(count)).style?.color;

    await create(tester, '🧁' * 200);
    final colours = Theme.of(tester.element(find.byType(PortfolioUpdateDialogWidget))).colorScheme;
    expect(colour('400/255'), colours.error);

    // counted again as it is changed
    await tester.enterText(find.byType(TextFormField).last, '${'🧁' * 127}k');
    await tester.pump();
    expect(colour('255/255'), colours.onSurfaceVariant);
    await tester.tap(find.text('Create'));
    await tester.pump();
    expect(bloc.created, [('kwong pastry', '${'🧁' * 127}k')]);
  });

  testWidgets('spaces at the ends, which are not saved, are not counted', (tester) async {
    final description = '${'🧁' * 127}k';
    await create(tester, ' $description  ');
    expect(bloc.created, [('kwong pastry', description)]);
    expect(find.text('255/255'), findsOneWidget);
  });
}
