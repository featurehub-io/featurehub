import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_delete_thing.dart';

class _Client implements ManagementRepositoryClientBloc {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

void main() {
  Future<void> show(
    WidgetTester tester, {
    required String name,
    bool reset = false,
    double width = 1200,
  }) async {
    tester.view.physicalSize = Size(width, 800);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: FHDeleteThingWarningWidget(
          bloc: _Client(),
          thing: reset ? null : name,
          wholeWarning: reset ? name : null,
          isResetThing: reset,
          content: name,
          deleteSelected: () async => false,
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  Color? background(WidgetTester tester) => tester
      .widget<FilledButton>(find.byType(FilledButton))
      .style
      ?.backgroundColor
      ?.resolve({});

  for (final width in [360.0, 1200.0]) {
    testWidgets('a long name wraps in a window $width wide', (tester) async {
      await show(tester, name: 'Kwong Pastry of Khon Kaen ' * 8, width: width);
      expect(tester.takeException(), isNull);
      expect(find.textContaining('Delete Kwong Pastry'), findsOneWidget);
    });
  }

  testWidgets('what deletes is red, and what resets is not', (tester) async {
    await show(tester, name: 'tofu');
    final error = Theme.of(
      tester.element(find.byType(FilledButton)),
    ).colorScheme.error;
    expect(background(tester), error);
    expect(find.text('Delete tofu?'), findsOneWidget);
    await show(tester, name: 'Reset the keys of tofu?', reset: true);
    expect(background(tester), isNull);
    expect(find.text('Reset'), findsOneWidget);
  });
}
