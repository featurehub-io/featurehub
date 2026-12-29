import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/common/person_state.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/create_user_route.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/user/create/email_addresses_field.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

class _Valley implements StreamValley {
  @override
  Stream<String?> get globalRefresherStream => const Stream.empty();
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Capabilities implements ServerCapabilities {
  @override
  bool hasLocal = true;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

Group _group(String id, String name, String? portfolio) =>
    Group(id: id, name: name, portfolioId: portfolio, version: 1, applicationRoles: [], environmentRoles: [], members: []);

class _PersonState implements PersonState {
  @override
  Group? personInSuperuserGroup() => _group('g0', 'org_admin', null);
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final StreamValley streamValley = _Valley();
  @override
  final ApiClient apiClient = ApiClient();
  @override
  final _Capabilities identityProviders = _Capabilities();
  @override
  final PersonState personState = _PersonState();
  @override
  bool get userIsSuperAdmin => true;
  @override
  String registrationUrl(String token) => 'https://omu.example/register?token=$token';
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _People extends ListUsersBloc {
  /// who, and the groups they were to be in
  final asked = <(String, String)>[];
  final refuse = <String, Object>{};

  _People(super.search, super.mrClient);

  @override
  Future<List<Portfolio>> findPortfoliosWithGroups() async => [
        Portfolio(id: 'p1', name: 'Kwong Pastry', version: 1, groups: [_group('g1', 'Bakers', 'p1'), _group('g2', 'Tasters', 'p1')]),
      ];

  @override
  Future<String> addPerson(String email, List<String> groupIds) async {
    asked.add((email, groupIds.join(',')));
    if (refuse[email] case final why?) throw why;
    return email.split('@').first;
  }
}

void main() {
  group('the email addresses', () {
    late EmailAddressesController emails;
    setUp(() => emails = EmailAddressesController());
    tearDown(() => emails.dispose());

    void type(String text) {
      emails.text.text = text;
      emails.typed(text);
    }

    test('are taken once something follows them', () {
      type('ling@omu.example');
      expect(emails.addresses, isEmpty);
      type('ling@omu.example,');
      expect(emails.addresses, ['ling@omu.example']);
      expect(emails.text.text, isEmpty);
      expect(emails.wrong, isFalse);
    });

    test('can be pasted several at a time, however they are separated, and each is there once', () {
      type('ling@omu.example\norm@omu.example; LING@omu.example\tfwend@isaan.example ');
      expect(emails.addresses, ['ling@omu.example', 'orm@omu.example', 'fwend@isaan.example']);
    });

    test('can come from a mail program, with names', () {
      type('Lingling Kwong <ling@omu.exam');
      expect(emails.addresses, isEmpty);
      expect(emails.wrong, isFalse, reason: 'it is still being typed');
      type('Lingling Kwong <ling@omu.example>, "Orm, Kornaphat" <orm@omu.example>');
      expect(emails.addresses, containsAll(['ling@omu.example', 'orm@omu.example']));
    });

    test('leave what is not one in the field', () {
      type('ling@omu.example tofu orm@omu.example ');
      expect(emails.addresses, ['ling@omu.example', 'orm@omu.example']);
      expect(emails.text.text, 'tofu');
      expect(emails.wrong, isTrue);
      type('tofu@');
      expect(emails.wrong, isFalse, reason: 'it is being put right');
    });
  });

  late _Client client;
  late _People people;
  setUp(() {
    client = _Client();
    people = _People(null, client);
  });

  Finder id(String testId) => find.byWidgetPredicate((w) => w is FHTestId && w.id == testId);
  Finder button(String testId) =>
      find.descendant(of: id(testId), matching: find.byWidgetPredicate((w) => w is ButtonStyleButton));

  Future<void> show(WidgetTester tester, {double width = 1000, Locale? locale}) async {
    tester.view.physicalSize = Size(width, 1800);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(
      theme: myTheme,
      locale: locale,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
          body: SingleChildScrollView(
              child: BlocProvider<ListUsersBloc>(creator: (_, _) => people, child: const AddPeopleWidget()))),
    ));
    await tester.pumpAndSettle();
  }

  Future<void> enter(WidgetTester tester, String text) async {
    await tester.enterText(find.descendant(of: id('add-people-emails'), matching: find.byType(TextField)), text);
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, Finder what) async {
    await tester.ensureVisible(what);
    await tester.tap(what);
    await tester.pumpAndSettle();
  }

  testWidgets('several people are added to the groups picked, and each has a link to copy', (tester) async {
    String? copied;
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method == 'Clipboard.setData') copied = (call.arguments as Map)['text'] as String;
      return null;
    });
    addTearDown(() => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, null));
    await show(tester);
    // a heading grows to the width it is given
    expect(tester.getRect(find.text('Add people').first).height, lessThan(60.0));
    expect(tester.widget<ButtonStyleButton>(button('add-people-submit')).onPressed, isNull);

    // the last one is still in the field when they are sent
    await enter(tester, 'ling@omu.example, orm@omu.example');
    await tap(tester, find.text('Tasters'));
    await tap(tester, button('add-people-submit'));
    expect(people.asked, [
      ('ling@omu.example', 'g2'),
      ('orm@omu.example', 'g2')
    ]);
    expect(tester.getRect(find.text('2 people added')).height, lessThan(60.0));

    await tap(tester, button('add-people-copy-orm@omu.example'));
    expect(copied, 'https://omu.example/register?token=orm');
    expect(find.text('Copied'), findsOneWidget);
    expect(find.text('Copy link'), findsOneWidget);
  });

  testWidgets('what is not an address stops anyone being added', (tester) async {
    await show(tester);
    await enter(tester, 'tofu');
    await tap(tester, button('add-people-submit'));
    expect(people.asked, isEmpty);
    expect(find.text("That doesn't look like an email address"), findsOneWidget);
  });

  testWidgets('those who could not be added say why, and only they are tried again', (tester) async {
    people.refuse['orm@omu.example'] = ApiException(409, '');
    people.refuse['chago@omu.example'] = ApiException(400, 'no more people are allowed');
    people.refuse['juad@omu.example'] = ApiException(500, 'secret details');
    await show(tester);
    await enter(tester, 'ling@omu.example orm@omu.example chago@omu.example juad@omu.example ');
    await tap(tester, button('add-people-submit'));
    expect(find.text('1 person added'), findsOneWidget);
    expect(find.text('They are already a user.'), findsOneWidget);
    expect(find.text("They couldn't be added: no more people are allowed"), findsOneWidget);
    expect(find.text("They couldn't be added."), findsOneWidget);
    expect(find.textContaining('secret'), findsNothing);

    people.asked.clear();
    people.refuse.clear();
    await tap(tester, button('add-people-retry'));
    expect(people.asked.map((a) => a.$1), ['chago@omu.example', 'juad@omu.example']);
    expect(find.text('3 people added'), findsOneWidget);
    expect(button('add-people-retry'), findsNothing);
  });

  testWidgets('super admins are only made when that is switched on, which is off again for the next', (tester) async {
    await show(tester);
    await enter(tester, 'ling@omu.example ');
    await tap(tester, find.byType(Switch));
    expect(find.text('They will control every portfolio, person and setting.'), findsOneWidget);
    await tap(tester, button('add-people-submit'));
    expect(people.asked.last, ('ling@omu.example', 'g0'));

    await tap(tester, button('add-people-more'));
    await enter(tester, 'orm@omu.example ');
    await tap(tester, button('add-people-submit'));
    expect(people.asked.last, ('orm@omu.example', ''));
  });

  testWidgets('where nobody registers there are no links', (tester) async {
    client.identityProviders.hasLocal = false;
    await show(tester);
    await enter(tester, 'ling@omu.example ');
    await tap(tester, button('add-people-submit'));
    expect(find.text('They can sign in now.'), findsOneWidget);
    expect(find.text('Copy link'), findsNothing);
  });

  testWidgets('it fits on a phone in Chinese', (tester) async {
    await show(tester, width: 340, locale: const Locale('zh'));
    await enter(tester, 'lingling.kwong.pastry@omu.example ');
    await tap(tester, button('add-people-submit'));
    expect(find.text('已添加 1 位用户'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
