import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/third_party/chips_input.dart';

// The members field of a group's "Add members" dialog: typing searches, a suggestion becomes a chip, and onChanged
// is always given everyone chosen so far.
void main() {
  const people = ['lingling kwong', 'orm kornaphat', 'fiona'];
  late List<List<String>> changes;

  Widget chipsInput() {
    return MaterialApp(
      home: Scaffold(
        body: Padding(
          padding: const EdgeInsets.all(16),
          child: ChipsInput<String>(
            decoration: const InputDecoration(labelText: 'Enter members to add to group...'),
            findSuggestions: (query) =>
                query.isEmpty ? const <String>[] : people.where((p) => p.contains(query)).toList(),
            onChanged: (chosen) => changes.add(chosen),
            chipBuilder: (context, state, person) => InputChip(
              key: ObjectKey(person),
              label: Text('chip $person'),
              onDeleted: () => state.deleteChip(person),
            ),
            suggestionBuilder: (context, state, person) => ListTile(
              key: ObjectKey(person),
              title: Text(person),
              onTap: () => state.selectSuggestion(person),
            ),
          ),
        ),
      ),
    );
  }

  setUp(() => changes = []);

  testWidgets('the search is a text field named by its label', (tester) async {
    final handle = tester.ensureSemantics();
    await tester.pumpWidget(chipsInput());

    expect(find.bySemanticsLabel('Enter members to add to group...'), findsOneWidget);
    expect(find.byType(TextField), findsOneWidget);
    handle.dispose();
  });

  testWidgets('typing shows matching suggestions, and choosing one makes it a chip', (tester) async {
    await tester.pumpWidget(chipsInput());

    await tester.enterText(find.byType(TextField), 'orm');
    await tester.pumpAndSettle();
    expect(find.text('orm kornaphat'), findsOneWidget);
    expect(find.text('fiona'), findsNothing);

    await tester.tap(find.text('orm kornaphat'));
    await tester.pumpAndSettle();

    expect(find.text('chip orm kornaphat'), findsOneWidget);
    expect(find.text('orm kornaphat'), findsNothing, reason: 'the suggestions close once one is chosen');
    expect(tester.widget<TextField>(find.byType(TextField)).controller!.text, isEmpty);
    expect(changes, [
      ['orm kornaphat']
    ]);
  });

  testWidgets('onChanged gets everyone chosen so far, and a chosen person is not suggested again', (tester) async {
    await tester.pumpWidget(chipsInput());

    await tester.enterText(find.byType(TextField), 'ling');
    await tester.pumpAndSettle();
    await tester.tap(find.text('lingling kwong'));
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextField), 'o');
    await tester.pumpAndSettle();
    expect(find.text('lingling kwong'), findsNothing, reason: 'already chosen');
    await tester.tap(find.text('fiona'));
    await tester.pumpAndSettle();

    expect(changes.last, ['lingling kwong', 'fiona']);
  });

  testWidgets('deleting a chip takes the person out', (tester) async {
    await tester.pumpWidget(chipsInput());

    await tester.enterText(find.byType(TextField), 'fio');
    await tester.pumpAndSettle();
    await tester.tap(find.text('fiona'));
    await tester.pumpAndSettle();

    await tester.tap(find.byTooltip('Delete'));
    await tester.pumpAndSettle();

    expect(find.text('chip fiona'), findsNothing);
    expect(changes.last, isEmpty);
  });
}
