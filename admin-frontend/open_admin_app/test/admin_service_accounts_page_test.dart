import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/admin_sdk_service_account/list_admin_service_accounts_widget.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

class _Valley implements StreamValley {
  @override
  Stream<List<Portfolio>> get portfolioListStream => Stream.value([
        Portfolio(id: 'p-omu', name: 'Omu&Co', version: 1),
        Portfolio(id: 'p-pastry', name: 'Kwong Pastry', version: 1),
      ]);
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  final said = <String>[];
  final errors = <String>[];
  @override
  final StreamValley streamValley = _Valley();
  @override
  void addSnackbar(Widget? content) => said.add((content as Text).data!);
  @override
  void customError({String messageTitle = '', String messageBody = ''}) => errors.add('$messageTitle: $messageBody');
  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle, bool showDetails = true, String messageBody = ''}) async =>
      errors.add('$e');
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Bloc implements ListUsersBloc {
  @override
  final _Client mrClient = _Client();
  final List<Person> accounts;
  final resets = <String>[];
  final deletes = <String>[];
  Object? refuses;
  Future<void>? slow;
  _Bloc(this.accounts);

  @override
  Future<List<Person>> findAdminServiceAccounts() async =>
      [for (final a in accounts) if (!deletes.contains(a.id!.id)) a];
  @override
  Future<AdminServiceResetTokenResponse> resetApiKey(String accountId) async {
    resets.add(accountId);
    await slow;
    if (refuses != null) throw refuses!;
    return AdminServiceResetTokenResponse(
        token: 'token-of-$accountId', whenTokenExpires: DateTime(2027, 12, 30));
  }

  @override
  Future deletePerson(String personId, bool includeGroups) async {
    if (refuses != null) throw refuses!;
    deletes.add(personId);
  }

  @override
  void dispose() {}
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

Person _account(String name, [List<(String, String?)> groups = const []]) => Person(
    id: PersonId(id: name),
    name: name,
    version: 1,
    groups: [for (final (g, p) in groups) Group(id: '$g-$p', name: g, portfolioId: p, version: 1)]);

Finder _id(String id) =>
    find.byWidgetPredicate((w) => w is Semantics && w.properties.identifier == id, description: 'test id $id');

void main() {
  late _Bloc bloc;

  Future<void> show(WidgetTester tester,
      {List<Person>? accounts,
      String language = 'en',
      Size size = const Size(1300, 900),
      bool dark = false}) async {
    bloc = _Bloc(accounts ??
        [
          _account('isaan-pipeline', [('Bakers', 'p-pastry'), ('Bakers', 'p-omu'), ('Omu&Co Administrators', 'p-omu')]),
          _account('tofu-export'),
        ]);
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(
      locale: Locale(language),
      theme: dark ? buildTheme(flexSchemeDark, FHColors.dark) : buildTheme(flexSchemeLight, FHColors.light),
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
        body: BlocProvider<ListUsersBloc>(
            creator: (_, _) => bloc, child: const SingleChildScrollView(child: AdminServiceAccountsListWidget())),
      ),
    ));
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, String id) async {
    await tester.ensureVisible(_id(id));
    await tester.tap(_id(id), warnIfMissed: false);
    await tester.pumpAndSettle();
  }

  testWidgets('names its groups with their portfolios, and says when it is in none', (tester) async {
    await show(tester);
    expect(find.text('Kwong Pastry: Bakers'), findsOneWidget);
    expect(find.text('Omu&Co: Bakers'), findsOneWidget);
    expect(find.text('Omu&Co Administrators'), findsOneWidget);
    expect(find.text("In no groups, so it can't do anything."), findsOneWidget);
    expect(_id('admin-sa-add-group-tofu-export'), findsOneWidget);
    expect(_id('admin-sa-add-group-isaan-pipeline'), findsNothing);
  });

  testWidgets('resetting says that every token stops, and is only done when that is chosen', (tester) async {
    await show(tester);
    await tap(tester, 'admin-sa-reset-isaan-pipeline');
    expect(find.text('Replace every token it has?'), findsOneWidget);
    await tap(tester, 'confirm-keep');
    expect(find.text('Replace every token it has?'), findsNothing);
    expect(bloc.resets, isEmpty);

    await tap(tester, 'admin-sa-reset-isaan-pipeline');
    await tap(tester, 'admin-sa-confirm-reset');
    expect(bloc.resets, ['isaan-pipeline']);
    expect(find.text('token-of-isaan-pipeline'), findsOneWidget);
    expect(find.textContaining('Dec 30, 2027'), findsOneWidget);
    expect(find.text('Replace every token it has?'), findsNothing);
  });

  testWidgets('a new token stays until it is put away, whatever else is done', (tester) async {
    await show(tester, accounts: [for (var i = 0; i < 11; i++) _account('chago-$i')]);
    await tap(tester, 'admin-sa-reset-chago-3');
    await tap(tester, 'admin-sa-confirm-reset');

    // another is asked about and deleted, and it is not among those found for a while
    await tap(tester, 'admin-sa-delete-chago-10');
    await tester.enterText(find.byType(TextField), 'chago-7');
    await tester.pumpAndSettle();
    expect(find.text('token-of-chago-3'), findsNothing);
    await tester.enterText(find.byType(TextField), '');
    await tester.pumpAndSettle();
    await tap(tester, 'admin-sa-confirm-delete');
    expect(bloc.deletes, ['chago-10']);
    expect(find.text('token-of-chago-3'), findsOneWidget);

    await tap(tester, 'admin-sa-token-done');
    expect(find.text('token-of-chago-3'), findsNothing);
  });

  testWidgets('a refused reset says what the server said, and a slow one is only sent once', (tester) async {
    await show(tester);
    await tap(tester, 'admin-sa-reset-tofu-export');
    bloc.refuses = ApiException(403, 'tokens are off');
    await tap(tester, 'admin-sa-confirm-reset');
    expect(bloc.mrClient.errors, ['Unable to reset access token: tokens are off']);
    expect(_id('admin-sa-confirm-reset'), findsOneWidget, reason: 'it can be tried again');

    bloc.refuses = null;
    bloc.resets.clear();
    final done = Completer<void>();
    bloc.slow = done.future;
    await tap(tester, 'admin-sa-confirm-reset');
    await tap(tester, 'admin-sa-confirm-reset');
    await tap(tester, 'admin-sa-delete-tofu-export');
    done.complete();
    await tester.pumpAndSettle();
    expect(bloc.resets, ['tofu-export']);
    expect(find.text('token-of-tofu-export'), findsOneWidget);
  });

  testWidgets('deleting takes it off the page, and a refused one leaves it there', (tester) async {
    await show(tester);
    await tap(tester, 'admin-sa-delete-tofu-export');
    bloc.refuses = StateError('keep silent');
    await tap(tester, 'admin-sa-confirm-delete');
    expect(bloc.mrClient.errors, hasLength(1));
    expect(bloc.mrClient.said, isEmpty);
    expect(_id('admin-sa-edit-tofu-export'), findsOneWidget);

    bloc.refuses = null;
    await tap(tester, 'admin-sa-confirm-delete');
    expect(bloc.mrClient.said, ["Service account 'tofu-export' deleted!"]);
    expect(_id('admin-sa-edit-tofu-export'), findsNothing);
    expect(_id('admin-sa-edit-isaan-pipeline'), findsOneWidget);
  });

  testWidgets('is in Chinese', (tester) async {
    await show(tester, language: 'zh', accounts: [_account('鄺玲玲')]);
    Iterable<String> english() => tester
        .widgetList<Text>(find.byType(Text))
        .map((t) => t.data ?? '')
        .where((t) => RegExp('[A-Za-z]{2,}').hasMatch(t));
    await tap(tester, 'admin-sa-delete-鄺玲玲');
    expect(english(), isEmpty);
    await tap(tester, 'admin-sa-reset-鄺玲玲');
    expect(english(), isEmpty);
  });

  for (final dark in [false, true]) {
    testWidgets('fits a phone with a question and a new token${dark ? ', in dark' : ''}', (tester) async {
      await show(tester, size: const Size(390, 844), dark: dark);
      await tap(tester, 'admin-sa-reset-isaan-pipeline');
      await tap(tester, 'admin-sa-confirm-reset');
      await tap(tester, 'admin-sa-delete-isaan-pipeline');
      expect(tester.takeException(), isNull);
      expect(find.text('token-of-isaan-pipeline'), findsOneWidget);
    });
  }
}
