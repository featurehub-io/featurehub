import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/register_url_route.dart';
import 'package:open_admin_app/utils/password_strength.dart';
import 'package:open_admin_app/widgets/setup/page1_widget.dart';
import 'package:open_admin_app/widgets/setup/setup_bloc.dart';
import 'package:open_admin_app/widgets/user/register/register_url_bloc.dart';

class _FakeRegisterBloc implements RegisterBloc {
  @override
  Person? person = Person(email: 'orm@omu.co', name: 'Orm Kornaphat');
  @override
  Stream<RegisterUrlForm> get formState => Stream.value(RegisterUrlForm.initialState);
  @override
  void dispose() {}
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _FakeSetupBloc implements SetupBloc {
  @override
  String? name, email, pw1, pw2;
  @override
  bool get hasLocal => true;
  @override
  bool get has3rdParty => false;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

// The two pages that show how strong a password is, when the code that scores it couldn't be downloaded
void main() {
  final original = passwordStrengthChecker;
  tearDown(() => passwordStrengthChecker = original);

  final pages = <String, Widget Function()>{
    'registration': () => BlocProvider<RegisterBloc>(
        creator: (_, _) => _FakeRegisterBloc(), child: const RegisterURLRoute('chago')),
    'setup': () => SetupPage1Widget(bloc: _FakeSetupBloc()),
  };

  pages.forEach((name, page) {
    testWidgets('$name shows no strength when the download fails, and the next key press tries again', (tester) async {
      var fail = false;
      passwordStrengthChecker = PasswordStrengthChecker(load: () async {
        if (fail) {
          throw Exception('keep silent');
        }
        await PasswordStrengthChecker.loadZxcvbn();
      });
      final strengths = find.byWidgetPredicate(
          (w) => w is Text && ['Weak', 'Below average', 'Good', 'Strong'].contains(w.data));

      await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(body: SingleChildScrollView(child: page())),
      ));
      await tester.pumpAndSettle();
      final password = find.widgetWithText(TextFormField, 'Password');

      fail = true;
      await tester.enterText(password, 'kwong pastry, omu&co and always wonder');
      await tester.pumpAndSettle();
      expect(strengths, findsNothing);

      fail = false;
      await tester.enterText(password, 'kwong pastry, omu&co and always wonder at chago');
      await tester.pumpAndSettle();
      expect(find.text('Strong'), findsOneWidget);

      await tester.enterText(password, 'orm');
      await tester.pumpAndSettle();
      expect(find.text('Weak'), findsOneWidget);
    });
  });
}
