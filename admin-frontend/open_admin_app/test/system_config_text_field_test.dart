import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/systemconfig/system_config_text_field.dart';

void main() {
  testWidgets('what is typed survives the form being rebuilt, as when another field on it changes',
      (tester) async {
    final field = SystemConfig(key: 'mcp.session.max-ttl', value: 'P1D', version: 1, encrypted: false);
    late StateSetter rebuild;
    await tester.pumpWidget(MaterialApp(
        home: Scaffold(
            body: StatefulBuilder(builder: (context, setState) {
      rebuild = setState;
      return SystemConfigTextField(field: field);
    }))));

    await tester.enterText(find.byType(TextFormField), 'PT8H');
    rebuild(() {});
    await tester.pump();

    expect(find.text('PT8H'), findsOneWidget);
  });

  testWidgets('a change to the stored value, as when the form is reset, is shown', (tester) async {
    final field = SystemConfig(key: 'mcp.session.max-ttl', value: 'P1D', version: 1, encrypted: false);
    late StateSetter rebuild;
    await tester.pumpWidget(MaterialApp(
        home: Scaffold(
            body: StatefulBuilder(builder: (context, setState) {
      rebuild = setState;
      return SystemConfigTextField(field: field);
    }))));

    await tester.enterText(find.byType(TextFormField), 'PT8H');
    rebuild(() => field.value = 'P2D');
    await tester.pump();

    expect(find.text('P2D'), findsOneWidget);
  });
}
