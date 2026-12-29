import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_undo_message.dart';

void main() {
  late ScaffoldMessengerState messenger;

  Future<void> show(WidgetTester tester) => tester.pumpWidget(MaterialApp(
        theme: buildTheme(flexSchemeLight, FHColors.light),
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(body: Builder(builder: (context) {
          messenger = ScaffoldMessenger.of(context);
          return const SizedBox();
        })),
      ));

  testWidgets('undo is for the last thing done, not one still being shown from before', (tester) async {
    final undone = <String>[];
    await show(tester);
    showMessage(messenger, FHUndoMessage('ling added to Omu&Co', onUndo: () => undone.add('ling added')));
    await tester.pumpAndSettle();
    showMessage(messenger, FHUndoMessage('orm removed from Omu&Co', onUndo: () => undone.add('orm removed')));
    await tester.pumpAndSettle();
    expect(find.text('ling added to Omu&Co'), findsNothing);
    expect(find.text('orm removed from Omu&Co'), findsOneWidget);
    await tester.tap(find.text('Undo'));
    await tester.pumpAndSettle();
    expect(undone, ['orm removed']);
    expect(find.text('orm removed from Omu&Co'), findsNothing);
  });

  testWidgets('undo pressed again while the message goes away undoes it once', (tester) async {
    var undone = 0;
    await show(tester);
    showMessage(messenger, FHUndoMessage('chago added to Fwend', onUndo: () => undone++));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Undo'));
    await tester.pump(const Duration(milliseconds: 20));
    await tester.tap(find.text('Undo'));
    await tester.pumpAndSettle();
    expect(undone, 1);
  });

  testWidgets('a message that can be undone stays longer than others', (tester) async {
    await show(tester);
    showMessage(messenger, FHUndoMessage('tofu added to Fwend', onUndo: () {}));
    await tester.pumpAndSettle();
    await tester.pump(const Duration(seconds: 8));
    expect(find.text('tofu added to Fwend'), findsOneWidget);
    await tester.pump(const Duration(seconds: 3));
    await tester.pumpAndSettle();
    expect(find.text('tofu added to Fwend'), findsNothing);
  });
}
