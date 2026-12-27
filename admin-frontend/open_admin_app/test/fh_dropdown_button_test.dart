import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';

void main() {
  Future<void> pump(WidgetTester tester, Widget dropdown) => tester.pumpWidget(MaterialApp(
      theme: myTheme, home: Scaffold(body: Center(child: SizedBox(width: 240.0, child: dropdown)))));

  const items = [
    DropdownMenuItem(value: 'isaan', child: Text('Isaan')),
    DropdownMenuItem(value: 'khon-kaen', child: Text('Khon Kaen')),
  ];

  Color? border(WidgetTester tester) => ((tester
          .widget<DecoratedBox>(
              find.descendant(of: find.byType(FHDropdownButton<String>), matching: find.byType(DecoratedBox)).first)
          .decoration as BoxDecoration)
      .border as Border?)
      ?.top
      .color;

  testWidgets('it has the border of a field, all of it opens the menu, and choosing says what was chosen',
      (tester) async {
    String? chosen;
    await pump(
        tester, FHDropdownButton<String>(isExpanded: true, value: 'isaan', items: items, onChanged: (v) => chosen = v));
    expect(border(tester), myTheme.colorScheme.outline);
    expect(find.byIcon(Icons.arrow_drop_down), findsOneWidget);

    await tester.tapAt(tester.getTopLeft(find.byType(FHDropdownButton<String>)) + const Offset(3.0, 3.0));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Khon Kaen').last);
    await tester.pumpAndSettle();
    expect(chosen, 'khon-kaen');
  });

  testWidgets("its text is a field's, not a heading's", (tester) async {
    await pump(tester, FHDropdownButton<String>(value: 'isaan', items: items, onChanged: (_) {}));
    final style = DefaultTextStyle.of(tester.element(find.text('Isaan'))).style;
    expect(style.fontWeight, FontWeight.w400);
    // from the context, as the sizes depend on the language
    expect(style.fontSize, Theme.of(tester.element(find.text('Isaan'))).textTheme.bodyMedium!.fontSize);
  });

  testWidgets("one that can't be used has a faint border, and one in a box already has none", (tester) async {
    await pump(tester, const FHDropdownButton<String>(value: 'isaan', items: items, onChanged: null));
    expect(border(tester), myTheme.colorScheme.onSurface.withValues(alpha: 0.12));

    await pump(tester, FHDropdownButton<String>(bordered: false, value: 'isaan', items: items, onChanged: (_) {}));
    expect(find.descendant(of: find.byType(FHDropdownButton<String>), matching: find.byWidgetPredicate(
        (w) => w is DecoratedBox && (w.decoration as BoxDecoration?)?.border != null)), findsNothing);
  });

  testWidgets('a screen reader has it as a control of its own, apart from the button beside it', (tester) async {
    for (final bordered in [true, false]) {
      await tester.pumpWidget(MaterialApp(
          theme: myTheme,
          home: Scaffold(
              // a card is read out as one thing, but for the controls in it
              body: Card(
                  child: Row(children: [
            const Text('Strategies'),
            SizedBox(
                width: 240.0,
                child: FHDropdownButton<String>(
                    bordered: bordered, isExpanded: true, hint: const Text('Pick one'), items: items, onChanged: (_) {})),
            TextButton(onPressed: () {}, child: const Text('Add')),
          ])))));
      final node = tester.getSemantics(find.text('Pick one'));
      expect(node.label, 'Pick one', reason: 'bordered: $bordered');
      expect(node.rect.width, 240.0, reason: 'bordered: $bordered');
    }
  });
}
