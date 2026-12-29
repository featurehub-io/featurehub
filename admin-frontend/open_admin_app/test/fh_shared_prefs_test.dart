import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/widgets/dynamic-locale/fh_dynamic_locale.dart';
import 'package:open_admin_app/widgets/dynamic-theme/fh_dynamic_theme.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  test('what is stored can be read straight after start up, before the preferences have finished loading', () async {
    SharedPreferences.setMockInitialValues(
        {'currentPid': 'ormkorn', 'currentAid': 'lingling'});

    final prefs = FHSharedPrefs();

    expect(await prefs.currentPortfolioId(), 'ormkorn');
    expect(await prefs.currentApplicationId(), 'lingling');
  });

  // everything the Admin UI stores, for someone who has used all of it
  const lingsBrowser = <String, Object>{
    'lastUsername': 'lingling@kwongpastry.com',
    'currentPid': 'kwong-pastry',
    'currentAid': 'always-wonder',
    'currentEid': 'kohn-kaen',
    'current-route': '{"route":"/features"}',
    'features_rpp_always-wonder': 20,
    'features_page_always-wonder': 2,
    'features_page_view_always-wonder': 'chago',
    'features_comfortable': true,
    'isDark': true,
    'locale': 'zh',
  };

  Future<Map<String, Object?>> stored() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.reload();
    return {for (final key in prefs.getKeys()) key: prefs.get(key)};
  }

  // the preferences are loaded once and then shared by the whole file, so each test fills the same ones
  Future<void> fill(Map<String, Object> values) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.clear();
    for (final MapEntry(:key, :value) in values.entries) {
      switch (value) {
        case final String v:
          await prefs.setString(key, v);
        case final int v:
          await prefs.setInt(key, v);
        case final bool v:
          await prefs.setBool(key, v);
      }
    }
  }

  test('signing in as someone else keeps how this browser shows the Admin UI, and nothing else of the last person', () async {
    await fill(lingsBrowser);

    await FHSharedPrefs().setEmail('orm@kwongpastry.com');

    expect(await stored(), {
      'lastUsername': 'orm@kwongpastry.com',
      'locale': 'zh',
      'isDark': true,
      'features_comfortable': true,
    });
  });

  test('signing in as the same person again keeps everything', () async {
    await fill(lingsBrowser);

    await FHSharedPrefs().setEmail('lingling@kwongpastry.com');

    expect(await stored(), lingsBrowser);
  });

  testWidgets('the Admin UI opens in the chosen language after someone else has signed in', (tester) async {
    // the preferences were loaded outside this test's own clock, so whatever waits for them runs in real time
    Future<void> open() async {
      await tester.runAsync(() async {
        await tester.pumpWidget(DynamicLocale(
            key: UniqueKey(),
            defaultLocale: const Locale('en'),
            localeWidgetBuilder: (context, locale) => Text(locale.languageCode,
                textDirection: TextDirection.ltr)));
        await SharedPreferences.getInstance();
      });
      await tester.pump();
    }

    await tester
        .runAsync(() => fill({'lastUsername': 'lingling@kwongpastry.com'}));
    await open();
    expect(find.text('en'), findsOneWidget);

    await tester.runAsync(() async {
      await tester
          .state<DynamicLocaleState>(find.byType(DynamicLocale))
          .setLocale(const Locale('zh'));
      await FHSharedPrefs().setEmail('orm@kwongpastry.com');
    });
    await open();

    expect(find.text('zh'), findsOneWidget);
  });

  testWidgets('the Admin UI opens in dark mode after someone else has signed in, if it was chosen', (tester) async {
    Future<void> open() async {
      await tester.runAsync(() async {
        await tester.pumpWidget(DynamicTheme(
            key: UniqueKey(),
            defaultBrightness: Brightness.light,
            data: (brightness) => ThemeData(brightness: brightness),
            themedWidgetBuilder: (context, theme) => Text(theme.brightness.name,
                textDirection: TextDirection.ltr)));
        await SharedPreferences.getInstance();
      });
      await tester.pump();
    }

    await tester
        .runAsync(() => fill({'lastUsername': 'lingling@kwongpastry.com'}));
    await open();
    expect(find.text('light'), findsOneWidget);

    await tester.runAsync(() async {
      await tester
          .state<DynamicThemeState>(find.byType(DynamicTheme))
          .setBrightness(Brightness.dark);
      await FHSharedPrefs().setEmail('orm@kwongpastry.com');
    });
    await open();

    expect(find.text('dark'), findsOneWidget);
  });
}
