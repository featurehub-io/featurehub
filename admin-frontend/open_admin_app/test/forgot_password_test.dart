import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/config/route_handlers.dart';
import 'package:open_admin_app/config/routes.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/redirect_route.dart';
import 'package:open_admin_app/routes/signin_route.dart';
import 'package:open_admin_app/widgets/accessibility/screen_reader_support.dart';
import 'package:open_admin_app/widgets/user/signin/signin_widget.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:shared_preferences/shared_preferences.dart';

// Someone who has forgotten their password is told how to get a new one, where people sign in with passwords

/// someone who hasn't signed in
class _Client implements ManagementRepositoryClientBloc {
  final wentTo = <String>[];

  @override
  late final ServerCapabilities identityProviders = ServerCapabilities(this, ApiClient());

  @override
  bool get isLoggedIn => false;

  @override
  bool get userIsSuperAdmin => false;

  @override
  bool get userIsCurrentPortfolioAdmin => false;

  @override
  void swapRoutes(RouteChange route) => wentTo.add(route.route);

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  late _Client client;

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    client = _Client();
    ManagementRepositoryClientBloc.router = Routes.configureRoutes(client);
  });

  Future<void> show(WidgetTester tester, Widget page, {Locale locale = const Locale('en')}) async {
    await tester.pumpWidget(MaterialApp(
      locale: locale,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      // the font tests use is wider than the real one, too wide for a provider's button
      builder: (context, child) => MediaQuery(
          data: MediaQuery.of(context).copyWith(textScaler: const TextScaler.linear(0.5)), child: child!),
      home: Scaffold(body: SingleChildScrollView(child: page)),
    ));
    await tester.pumpAndSettle();
  }

  Widget forgotPassword() => routeCreator.forgotPassword(client);

  testWidgets('signing in with a password offers a way to the page', (tester) async {
    await show(tester, SigninWidget(client));
    await tester.tap(find.text('Forgot password?'));
    await tester.pumpAndSettle();

    expect(client.wentTo, ['/forgot-password']);
    expect(ManagementRepositoryClientBloc.router.forNamedRoute('/forgot-password', RouteSlot.login).route,
        '/forgot-password');
  });

  testWidgets('screen reader support can be turned on and off before signing in, and is remembered', (tester) async {
    final stored = <bool>[];
    screenReaderSupport.store = stored.add;
    addTearDown(() => screenReaderSupport
      ..store = null
      ..apply(false));
    client.identityProviders.identityProviders = ['oauth2-github'];
    await show(tester, SigninWidget(client));

    await tester.tap(find.text('Turn on screen reader support'));
    await tester.pumpAndSettle();
    expect(screenReaderSupport.value, isTrue);

    await tester.tap(find.text('Turn off screen reader support'));
    await tester.pumpAndSettle();
    expect(screenReaderSupport.value, isFalse);
    expect(stored, [true, false]);
  });

  testWidgets('it is offered beside single sign-on too, when there are passwords as well', (tester) async {
    client.identityProviders.identityProviders = ['local', 'oauth2-github'];
    await show(tester, SigninWidget(client));
    expect(find.text('Forgot password?'), findsOneWidget);
  });

  testWidgets('it is not offered where there is only single sign-on, and its address goes to the sign-in page',
      (tester) async {
    client.identityProviders.identityProviders = ['oauth2-github', 'oauth2-google'];
    await show(tester, SigninWidget(client));
    expect(find.textContaining('Sign in to FeatureHub'), findsOneWidget);
    expect(find.text('Forgot password?'), findsNothing);

    final page = forgotPassword();
    expect(page, isA<RedirectRoute>());
    expect((page as RedirectRoute).child, isA<SigninWrapperWidget>());
    expect((page.from, page.to), ('/forgot-password', '/login'));
  });

  testWidgets('the page says who can reset it, and goes back to signing in', (tester) async {
    await show(tester, SizedBox(height: 600, child: forgotPassword()));
    expect(find.text('Forgot your password?'), findsOneWidget);
    expect(find.textContaining('administrator can reset it'), findsOneWidget);
    expect(find.textContaining("FeatureHub doesn't send an email"), findsOneWidget);

    await tester.tap(find.text('Back to sign in'));
    expect(client.wentTo, ['/login']);
  });

  testWidgets('the link and the page are translated', (tester) async {
    await show(tester, SigninWidget(client), locale: const Locale('zh'));
    expect(find.text('忘记密码？'), findsOneWidget);

    await show(tester, SizedBox(height: 600, child: forgotPassword()), locale: const Locale('zh'));
    expect(find.textContaining('管理员'), findsOneWidget);
    expect(find.text('返回登录'), findsOneWidget);
  });
}
