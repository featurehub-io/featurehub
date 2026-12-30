import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/widgets/dynamic-theme/fh_dynamic_theme.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:shared_preferences_platform_interface/shared_preferences_platform_interface.dart';

// The Admin UI is as light or dark as the system, until someone chooses

/// What is stored in the browser, which can't be read until [ready].
class _SlowStore extends InMemorySharedPreferencesStore {
  final Future<void> ready;

  _SlowStore(this.ready, Map<String, Object> stored)
      : super.withData({for (final MapEntry(:key, :value) in stored.entries) 'flutter.$key': value});

  @override
  Future<Map<String, Object>> getAll() async {
    await ready;
    return super.getAll();
  }
}

void main() {
  Future<void> open(WidgetTester tester,
      {required Brightness system, Map<String, Object> stored = const {}, Future<void>? ready}) async {
    SharedPreferences.setMockInitialValues(stored);
    if (ready != null) {
      SharedPreferencesStorePlatform.instance = _SlowStore(ready, stored);
      // the app's language is read first. Whoever reads first gets the answer last, after setMode has forgotten the choice
      unawaited(SharedPreferences.getInstance());
    }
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
    final ready = Completer<void>();
    await open(tester, system: Brightness.light, stored: {'isDark': true}, ready: ready.future);
    final chosen = tester.state<DynamicThemeState>(find.byType(DynamicTheme)).setMode(ThemeMode.system);
    await tester.pumpAndSettle();
    expect(find.text('light'), findsOneWidget);

    ready.complete();
    await chosen;
    await tester.pumpAndSettle();
    expect(find.text('light'), findsOneWidget);
    expect((await SharedPreferences.getInstance()).containsKey('isDark'), isFalse);
  });
}
