import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/oauth2_fail_route.dart';

Future<void> _show(WidgetTester tester, {String? reason, String? detail}) {
  return tester.pumpWidget(MaterialApp(
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Oauth2FailRoute(reason: reason, detail: detail),
  ));
}

void main() {
  testWidgets('no reason says the person may not use FeatureHub, with no way to try again', (tester) async {
    await _show(tester);
    expect(find.text('You are not authorised to access FeatureHub'), findsOneWidget);
    expect(find.text('Sign in again'), findsNothing);
  });

  testWidgets('each reason the server sends has its own heading', (tester) async {
    final headings = {
      'provider-refused': "You weren't signed in",
      'configuration': "Signing in isn't set up correctly",
      'code-refused': "Your sign-in couldn't be finished",
      'unreachable': "FeatureHub couldn't reach your identity provider",
      'no-identity': "Your identity provider didn't say who you are",
      'expired': 'Your sign-in expired',
      'not-set-up': "FeatureHub isn't set up yet",
      'error': 'Something went wrong signing you in',
    };
    expect(headings.keys.toSet(),
        Oauth2FailReason.values.map((r) => r.code).whereType<String>().toSet());

    for (final entry in headings.entries) {
      await _show(tester, reason: entry.key);
      expect(find.text(entry.value), findsOneWidget, reason: entry.key);
      expect(find.text('You are not authorised to access FeatureHub'), findsNothing, reason: entry.key);
    }
  });

  testWidgets('a misconfigured sign-in points to the administrator and the server log, and offers no retry',
      (tester) async {
    await _show(tester, reason: 'configuration', detail: 'invalid_client');
    expect(find.textContaining("the server's log says which setting to fix"), findsOneWidget);
    expect(find.text('Error code to give your administrator: invalid_client'), findsOneWidget);
    expect(find.text('Sign in again'), findsNothing);
  });

  testWidgets('an expired sign-in can be started again', (tester) async {
    await _show(tester, reason: 'expired');
    expect(find.text('Sign in again'), findsOneWidget);
  });

  testWidgets('a detail that is not an error code is not shown', (tester) async {
    await _show(tester, reason: 'provider-refused', detail: 'call kwong pastry on <b>0800</b>');
    expect(find.textContaining("error code"), findsNothing);
  });

  testWidgets('a reason this version does not know is shown as an unexpected error', (tester) async {
    await _show(tester, reason: 'tofu');
    expect(find.text('Something went wrong signing you in'), findsOneWidget);
  });
}
