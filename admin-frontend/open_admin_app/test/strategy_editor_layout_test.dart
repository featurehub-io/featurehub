import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_en.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/individual_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editing_widget.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editor_provider.dart';

final l10n = AppLocalizationsEn();

class _AcceptsAnything extends StrategyEditorProvider {
  @override
  Future<RolloutStrategyValidationResponse?> validateStrategy(
          EditingRolloutStrategy rs) async =>
      RolloutStrategyValidationResponse(
          customStategyViolations: [],
          sharedStrategyViolations: [],
          violations: []);

  @override
  Future<bool> updateStrategy(EditingRolloutStrategy rs) async => true;
}

EditingRolloutStrategy _strategy(
        {int? percentage,
        String? fieldName,
        RolloutStrategyFieldType? type = RolloutStrategyFieldType.STRING}) =>
    EditingRolloutStrategy(
        id: 'orm',
        saved: false,
        name: 'kwong pastry',
        percentage: percentage,
        attributes: [
          if (fieldName != null)
            EditingRolloutStrategyAttribute(
                id: 'ling', fieldName: fieldName, type: type, values: ['tofu'])
        ]);

Future<void> _show(WidgetTester tester, EditingRolloutStrategy strategy,
    {double width = 1440}) async {
  tester.view.physicalSize = Size(width, 1600);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);

  await tester.pumpWidget(MaterialApp(
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(
      body: BlocProvider.builder(
        creator: (c, b) => StrategyEditorBloc(strategy, _AcceptsAnything()),
        builder: (c, b) => StrategyEditingWidget(bloc: b, editable: true),
      ),
    ),
  ));
  await tester.pumpAndSettle();
}

/// where the accessibility layer puts [node] on the screen
Rect _onScreen(SemanticsNode node) {
  var rect = node.rect;
  for (SemanticsNode? n = node; n != null; n = n.parent) {
    if (n.transform != null) rect = MatrixUtils.transformRect(n.transform!, rect);
  }
  return rect;
}

/// The test font is wider than the real one, so the row of "add rule" buttons overflows with it: overflow is all that is
/// ignored, any other error still fails the test.
void testEditor(String description, Future<void> Function(WidgetTester) body) {
  testWidgets(description, (tester) async {
    final original = FlutterError.onError;
    FlutterError.onError = (details) {
      if (!details.exceptionAsString().contains('overflowed')) {
        original?.call(details);
      }
    };
    try {
      await body(tester);
    } finally {
      FlutterError.onError = original;
    }
  });
}

void main() {
  testEditor('the percentage field is as big for a screen reader as it is drawn, clear of the remove button',
      (tester) async {
    final handle = tester.ensureSemantics();
    await _show(tester, _strategy(percentage: 200000));

    final field = find.widgetWithText(TextFormField, l10n.percentageValue);
    final spoken = _onScreen(tester.getSemantics(find.descendant(
        of: field, matching: find.byType(EditableText))));
    final remove = tester.getRect(find.ancestor(
        of: find.byTooltip(l10n.removePercentage),
        matching: find.byType(IconButton)));

    expect(spoken.overlaps(remove), isFalse,
        reason: 'the field is at $spoken, the button that removes it at $remove');
    expect(spoken.width, moreOrLessEquals(tester.getSize(field).width, epsilon: 1));
    handle.dispose();
  });

  // with no type there is no value field yet, and a well-known name isn't a field, so either can be the only field
  for (final (fieldName, type, label) in [
    ('membership', null, l10n.customKey),
    ('membership', RolloutStrategyFieldType.STRING, l10n.customKey),
    ('membership', RolloutStrategyFieldType.STRING, l10n.customValues),
    ('userkey', RolloutStrategyFieldType.STRING, l10n.userKeys),
  ]) {
    testEditor('the "$label" field of a $fieldName rule (type $type) is clear of its delete button for a screen reader',
        (tester) async {
      final handle = tester.ensureSemantics();
      await _show(tester, _strategy(fieldName: fieldName, type: type));

      final field = find.widgetWithText(TextFormField, label);
      final spoken = _onScreen(tester.getSemantics(find.descendant(
          of: field, matching: find.byType(EditableText))));
      final delete = tester.getRect(find.byTooltip(l10n.deleteRule));

      expect(spoken.overlaps(delete), isFalse,
          reason: 'the field is at $spoken, the button that deletes it at $delete');
      expect(spoken.width, moreOrLessEquals(tester.getSize(field).width, epsilon: 1));
      handle.dispose();
    });
  }

  testEditor('a custom key has room for an ordinary key and its whole hint',
      (tester) async {
    await _show(tester, _strategy(fieldName: 'membership'));

    expect(tester.getSize(find.widgetWithText(TextFormField, l10n.customKey)).width,
        greaterThanOrEqualTo(200));
    final hint = tester.renderObject<RenderParagraph>(find.descendant(
        of: find.text(l10n.customKeyExample), matching: find.byType(RichText)));
    expect(hint.didExceedMaxLines, isFalse, reason: 'the hint is cut short');
  });

  testEditor('typing a well-known name as a custom key leaves the rest of the row where it is, also when the window '
      'changes', (tester) async {
    await _show(tester, _strategy(fieldName: 'membership'));
    // the conditions, below the type
    final condition = find.byType(DropdownButton<RolloutStrategyAttributeConditional>);
    double left() => tester.getTopLeft(condition).dx;
    double width() => tester.getSize(condition).width;
    final (leftBefore, widthBefore) = (left(), width());

    await tester.enterText(find.widgetWithText(TextFormField, l10n.customKey), 'country');
    await tester.testTextInput.receiveAction(TextInputAction.next);
    await tester.pumpAndSettle();
    expect(find.text(l10n.wellKnownCountry), findsOneWidget);
    expect((left(), width()), (leftBefore, widthBefore));

    tester.view.physicalSize = const Size(1440, 1200);
    await tester.pumpAndSettle();
    expect((left(), width()), (leftBefore, widthBefore));
  });

  testEditor('a well-known name takes less room than a custom key', (tester) async {
    double left() => tester.getTopLeft(find.byType(DropdownButton<RolloutStrategyAttributeConditional>)).dx;
    await _show(tester, _strategy(fieldName: 'membership'));
    final custom = left();
    await tester.pumpWidget(const SizedBox());
    await _show(tester, _strategy(fieldName: 'country'));
    expect(left(), lessThan(custom));
  });

  testEditor('adding a value is not pushed onto deleting the rule where the editor is narrow',
      (tester) async {
    await _show(tester, _strategy(fieldName: 'membership'), width: 760);

    final add = tester.getRect(find.byTooltip(l10n.addValue));
    final delete = tester.getRect(find.byTooltip(l10n.deleteRule));
    expect(add.right, lessThanOrEqualTo(delete.left));
  });
}
