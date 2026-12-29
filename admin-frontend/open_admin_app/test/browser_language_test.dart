import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/widgets/dynamic-locale/fh_dynamic_locale.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// Which language the Admin UI opens in, given the languages the browser prefers and the one chosen in it, if any.
void main() {
  // every language the Admin UI was drawn in, in order
  late List<String> shown;

  Future<void> open(WidgetTester tester,
      {required List<Locale> browser, String? chosen}) async {
    SharedPreferences.setMockInitialValues({keyLocale: ?chosen});
    tester.platformDispatcher.localesTestValue = browser;
    addTearDown(tester.platformDispatcher.clearLocalesTestValue);
    shown = [];

    await tester.pumpWidget(DynamicLocale(
        defaultLocale: const Locale('en'),
        localeWidgetBuilder: (context, locale) {
          shown.add(locale.toLanguageTag());
          return const SizedBox();
        }));
    await tester.pumpAndSettle();
  }

  Future<String?> stored() async =>
      (await SharedPreferences.getInstance()).getString(keyLocale);

  const simplified =
      Locale.fromSubtags(languageCode: 'zh', scriptCode: 'Hans');
  const thai = Locale('th', 'TH');

  for (final (languages, expected) in [
    ([const Locale('zh', 'CN')], 'zh'),
    ([const Locale('zh', 'TW')], 'zh'),
    ([simplified], 'zh'),
    ([const Locale('en', 'NZ')], 'en'),
    // the first one we have, in the order the browser prefers them
    ([thai, const Locale('zh', 'CN'), const Locale('en', 'US')], 'zh'),
    ([thai, const Locale('en', 'GB'), const Locale('zh', 'CN')], 'en'),
    // none we have
    ([thai, const Locale('fr')], 'en'),
    (<Locale>[], 'en'),
  ]) {
    testWidgets('a browser that prefers $languages opens in $expected from the start, and nothing is stored',
        (tester) async {
      await open(tester, browser: languages);

      expect(shown.toSet(), {expected});
      expect(await stored(), isNull);
    });
  }

  testWidgets("a language chosen in the browser wins over the browser's own", (tester) async {
    await open(tester, browser: [const Locale('zh', 'CN')], chosen: 'en');
    expect(shown.last, 'en');

    await tester.pumpWidget(const SizedBox());
    await open(tester, browser: [const Locale('en', 'US')], chosen: 'zh');
    expect(shown.last, 'zh');
  });

  testWidgets("a stored language we don't have is as if none was chosen", (tester) async {
    await open(tester, browser: [const Locale('zh', 'CN')], chosen: 'th');

    expect(shown.last, 'zh');
  });

  testWidgets("the browser's language is followed when it changes, until one is chosen", (tester) async {
    await open(tester, browser: [const Locale('en', 'US')]);

    tester.platformDispatcher.localesTestValue = [const Locale('zh', 'CN')];
    await tester.pumpAndSettle();
    expect(shown.last, 'zh');
    expect(await stored(), isNull);

    await tester
        .state<DynamicLocaleState>(find.byType(DynamicLocale))
        .setLocale(const Locale('zh'));
    tester.platformDispatcher.localesTestValue = [const Locale('en', 'US')];
    await tester.pumpAndSettle();
    expect(shown.last, 'zh');
    expect(await stored(), 'zh');
  });
}
