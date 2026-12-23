import 'dart:ui' show CheckedState, SemanticsAction;

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

void main() {
  testWidgets('the id, the value and the control are one semantics node', (tester) async {
    final handle = tester.ensureSemantics();
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: FHTestId('sa-permission-production-READ',
            child: Checkbox(value: true, onChanged: (_) {})),
      ),
    ));

    final node = tester.getSemantics(find.byType(Checkbox));
    final data = node.getSemanticsData();
    expect(data.identifier, 'sa-permission-production-READ');
    expect(data.flagsCollection.isChecked, CheckedState.isTrue);
    handle.dispose();
  });

  testWidgets('a step button carries its state in its name', (tester) async {
    final handle = tester.ensureSemantics();
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: FHTestId('setup-step-feature',
            value: 'complete',
            child: InkWell(onTap: () {}, child: const Text('Create a feature'))),
      ),
    ));

    final data = tester.getSemantics(find.text('Create a feature')).getSemanticsData();
    expect(data.identifier, 'setup-step-feature');
    expect(data.label, 'Create a feature');
    expect(data.value, 'complete');
    expect(data.hasAction(SemanticsAction.tap), isTrue);
    handle.dispose();
  });
}
