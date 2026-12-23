import 'dart:async';

import 'package:dio/dio.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/api/admin_ui_level.dart';
import 'package:open_admin_app/widgets/admin-ui-reload/close_after_save.dart';

void main() {
  late AdminUiLevelCheck check;
  late Completer<void> saving;
  late List<String> told;

  setUp(() {
    check = AdminUiLevelCheck(
        level: 1, read: (_) => null, write: (_, _) {}, reload: () {});
    told = [];
  });

  /// opens a panel holding a draft, and presses save in it
  Future<void> save(WidgetTester tester) async {
    // here and not in setUp, which is outside the test's fake clock
    saving = Completer<void>();
    await tester.pumpWidget(MaterialApp(
        home: Builder(
            builder: (context) => TextButton(
                onPressed: () => showDialog<void>(
                    context: context,
                    builder: (context) => Column(children: [
                          const Text('kwong pastry'),
                          TextButton(
                              onPressed: () => closeAfterSave(
                                  route: ModalRoute.of(context),
                                  check: check,
                                  save: () => saving.future,
                                  onSaved: () => told.add('saved'),
                                  onError: (e, s) => told.add('$e')),
                              child: const Text('save')),
                          TextButton(
                              onPressed: () => Navigator.pop(context),
                              child: const Text('cancel')),
                        ])),
                child: const Text('open')))));
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('save'));
    await tester.pumpAndSettle();
  }

  testWidgets('the panel stays until the save is done, then closes',
      (tester) async {
    await save(tester);
    expect(find.text('kwong pastry'), findsOneWidget);
    expect(told, isEmpty);

    saving.complete();
    await tester.pumpAndSettle();
    expect(find.text('kwong pastry'), findsNothing);
    expect(told, ['saved']);
  });

  testWidgets('a save refused as the page is too old leaves the panel open',
      (tester) async {
    await save(tester);
    check.seen(Headers.fromMap({
      AdminUiLevelCheck.minimumHeader: ['2']
    }));
    saving.completeError('too old');
    await tester.pumpAndSettle();
    expect(find.text('kwong pastry'), findsOneWidget);
    expect(told, isEmpty);
  });

  testWidgets('after any other failure the panel closes and the error is shown',
      (tester) async {
    await save(tester);
    saving.completeError('no tofu');
    await tester.pumpAndSettle();
    expect(find.text('kwong pastry'), findsNothing);
    expect(told, ['no tofu']);
  });

  testWidgets('a panel closed while saving takes nothing else with it',
      (tester) async {
    await save(tester);
    await tester.tap(find.text('cancel'));
    await tester.pumpAndSettle();
    saving.complete();
    await tester.pumpAndSettle();
    expect(find.text('open'), findsOneWidget);
    expect(told, ['saved']);
  });
}
