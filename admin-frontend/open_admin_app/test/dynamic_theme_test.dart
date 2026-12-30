import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/widgets/dynamic-theme/fh_dynamic_theme.dart';
import 'package:shared_preferences/shared_preferences.dart';

// The Admin UI is as light or dark as the system, until someone chooses

void main() {
  Future<void> open(WidgetTester tester, {required Brightness system, Map<String, Object> stored = const {}}) async {
    SharedPreferences.setMockInitialValues(stored);
    tester.platformDispatcher.platformBrightnessTestValue = system;
    addTearDown(tester.platformDispatcher.clearPlatformBrightnessTestValue);
    await tester.pumpWidget(DynamicTheme(
        data: (brightness) => ThemeData(brightness: brightness),
        themedWidgetBuilder: (context, theme) => Text(theme.brightness.name, textDirection: TextDirection.ltr)));
  }

  testWidgets('it starts as the system is, from the first frame', (tester) async {
    await open(tester, system: Brightness.dark);
    expect(find.text('dark'), findsOneWidget);
    await tester.pumpAndSettle();
    expect(find.text('dark'), findsOneWidget);
  });

  testWidgets('it follows the system as that changes', (tester) async {
    await open(tester, system: Brightness.light);
    await tester.pumpAndSettle();
    expect(find.text('light'), findsOneWidget);

    tester.platformDispatcher.platformBrightnessTestValue = Brightness.dark;
    await tester.pumpAndSettle();
    expect(find.text('dark'), findsOneWidget);
  });

  testWidgets('what was chosen in this browser wins over the system', (tester) async {
    await open(tester, system: Brightness.dark, stored: {'isDark': false});
    await tester.pumpAndSettle();
    expect(find.text('light'), findsOneWidget);
  });

  testWidgets('once someone chooses, the system is no longer followed', (tester) async {
    await open(tester, system: Brightness.light);
    await tester.pumpAndSettle();
    await tester.state<DynamicThemeState>(find.byType(DynamicTheme)).setMode(ThemeMode.light);

    tester.platformDispatcher.platformBrightnessTestValue = Brightness.dark;
    await tester.pumpAndSettle();
    expect(find.text('light'), findsOneWidget);
    expect((await SharedPreferences.getInstance()).getBool('isDark'), isFalse);
  });

  testWidgets('the system can be followed again after choosing', (tester) async {
    await open(tester, system: Brightness.light, stored: {'isDark': true});
    await tester.pumpAndSettle();
    final theme = tester.state<DynamicThemeState>(find.byType(DynamicTheme));
    expect(theme.mode, ThemeMode.dark);

    await theme.setMode(ThemeMode.system);
    await tester.pumpAndSettle();
    expect(theme.mode, ThemeMode.system);
    expect(find.text('light'), findsOneWidget);

    tester.platformDispatcher.platformBrightnessTestValue = Brightness.dark;
    await tester.pumpAndSettle();
    expect(find.text('dark'), findsOneWidget);
    expect((await SharedPreferences.getInstance()).containsKey('isDark'), isFalse);
  });

  testWidgets('following the system is kept when it is chosen before the stored choice has been read', (tester) async {
    await open(tester, system: Brightness.light, stored: {'isDark': true});
    await tester.state<DynamicThemeState>(find.byType(DynamicTheme)).setMode(ThemeMode.system);
    await tester.pumpAndSettle();
    expect(find.text('light'), findsOneWidget);
  });
}
