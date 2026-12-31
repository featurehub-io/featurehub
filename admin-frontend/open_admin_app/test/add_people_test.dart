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
import 'package:open_admin_app/widgets/user/common/select_portfolio_group_bloc.dart';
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

/// all that the server lets someone see
class _Portfolios implements PortfolioServiceApi {
  @override
  Future<List<Portfolio>> findPortfolios(
          {options,
          bool? includeGroups,
          bool? includeApplications,
          SortOrder? order,
          String? filter,
          String? parentPortfolioId,
          bool? includeCounts}) async =>
      [
        Portfolio(id: 'p1', name: 'Kwong Pastry', version: 1, groups: [_group('g1', 'Bakers', 'p1')]),
        Portfolio(id: 'p2', name: 'Omu', version: 1, groups: [_group('g2', 'Tasters', 'p2')]),
        Portfolio(id: 'p3', name: 'Isaan', version: 1, groups: [_group('g3', 'Growers', 'p3')]),
      ];
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

/// administers p1, manages the members of p2's groups, and is only a member in p3
PersonState _adminOfOne() => PersonState()
  ..updatePerson(
      Person(id: PersonId(id: 'ling'), name: 'Lingling Kwong', email: 'ling@omu.example', groups: [
        _group('a1', 'Pastry administrators', 'p1')..admin = true,
        _group('m2', 'Omu managers', 'p2')..portfolioRoles = {PortfolioGroupRoleType.GROUP_MEMBER_MANAGER},
        _group('g3', 'Growers', 'p3'),
      ]),
      'omu');

class _Client implements ManagementRepositoryClientBloc {
  @override
  final StreamValley streamValley = _Valley();
  @override
  final ApiClient apiClient = ApiClient();
  @override
  final _Capabilities identityProviders = _Capabilities();
  @override
  PersonState personState = _PersonState();
  @override
  PortfolioServiceApi portfolioServiceApi = _Portfolios();
  @override
  bool userIsSuperAdmin = true;
  // as the real one has them
  @override
  bool isPortfolioOrSuperAdmin(String? pid) => userIsSuperAdmin || personState.userIsPortfolioAdmin(pid);
  @override
  bool canManageGroupMembers(String? pid) => isPortfolioOrSuperAdmin(pid) || personState.isPersonGroupManagerRole(pid);
  @override
  String registrationUrl(String token) => 'https://omu.example/register?token=$token';
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _People extends ListUsersBloc {
  /// who, and the groups they were to be in
  final asked = <(String, String)>[];
  final refuse = <String, Object>{};

  /// what the server finds when it is searched, or an error
  SearchPersonResult found = SearchPersonResult(max: 0, people: [], summarisedPeople: [], outstandingRegistrations: []);

  /// how many others it finds before that, who have the address as part of theirs
  int othersFirst = 0;
  Object? searchFails;

  /// the groups the server has anyone in, or an error: g0 is the super admins', and p1-admins a portfolio's administrators'
  List<String> inGroups = [];
  Object? readFails;
  final searched = <String?>[];

  _People(super.search, super.mrClient);

  @override
  Future<List<Portfolio>> findPortfoliosForNewPeople() async => [
        Portfolio(id: 'p1', name: 'Kwong Pastry', version: 1, groups: [_group('g1', 'Bakers', 'p1'), _group('g2', 'Tasters', 'p1')]),
      ];

  @override
  Future<String> addPerson(String email, List<String> groupIds) async {
    asked.add((email, groupIds.join(',')));
    if (refuse[email] case final why?) throw why;
    return email.split('@').first;
  }

  @override
  Future<SearchPersonResult> findPeople(
      int? pageSize, int? startAt, String? filter, SortOrder? sortOrder, PersonType personType,
      {SearchPersonSortBy? sortBy, bool? includeDeactivated, PersonStatus? status}) async {
    searched.add(filter);
    if (searchFails case final why?) throw why;
    final others = [
      for (var i = startAt!; i < othersFirst && i < startAt + pageSize!; i++)
        SearchPerson(id: 'other$i', name: 'No name', email: 'n$i.$filter', version: 1, personType: PersonType.person, groupCount: 0, status: PersonStatus.active)
    ];
    if (others.length == pageSize) {
      return SearchPersonResult(max: othersFirst, people: [], summarisedPeople: others, outstandingRegistrations: []);
    }
    return SearchPersonResult(
        max: othersFirst + found.summarisedPeople.length,
        people: [],
        summarisedPeople: [...others, ...found.summarisedPeople],
        outstandingRegistrations: found.outstandingRegistrations);
  }

  @override
  Future<Person> getPerson(String id) async {
    if (readFails case final why?) throw why;
    return Person(id: PersonId(id: id), version: 1, groups: [
      for (final g in inGroups)
        _group(g, g, g == 'g0' ? null : 'p1')..admin = const ['g0', 'p1-admins'].contains(g)
    ]);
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

    for (final typed in [
      'Lingling Kwong <ling@omu.example>',
      '"Kwong, Lingling" <ling@omu.example>',
      'หลิงหลิง ศิริลักษณ์ คอง <ling@omu.example>',
    ]) {
      test('can be typed with a name, which is never said to be wrong: $typed', () {
        for (final letter in typed.split('')) {
          type(emails.text.text + letter);
          expect(emails.wrong, isFalse, reason: 'after "${emails.text.text}"');
        }
        expect(emails.addresses, ['ling@omu.example']);
        expect(emails.text.text, isEmpty);
      });
    }

    test('are not cut short while they are typed after a name', () {
      for (final letter in 'Lingling ling@omu.example'.split('')) {
        type(emails.text.text + letter);
        expect(emails.addresses, isEmpty, reason: 'after "${emails.text.text}"');
        expect(emails.wrong, isFalse, reason: 'after "${emails.text.text}"');
      }
      expect(emails.finish(), isFalse, reason: 'the name is not an address');
      expect(emails.addresses, ['ling@omu.example']);
      expect(emails.text.text, 'Lingling');
    });

    test('are not cut short while one is put right before another', () {
      type('ling orm,');
      for (final typed in ['ling@ orm', 'ling@o orm', 'ling@om orm', 'ling@omu.ex orm', 'ling@omu.exa orm']) {
        type(typed);
        expect(emails.addresses, isEmpty, reason: 'after "$typed"');
        expect(emails.text.text, typed);
      }
      type('ling@omu.example, orm');
      expect(emails.addresses, ['ling@omu.example']);
    });

    test('are all taken from a pasted list, with nothing after the last', () {
      type('Lingling ');
      type('Lingling ling@omu.example\norm@omu.example');
      expect(emails.addresses, ['ling@omu.example', 'orm@omu.example']);
    });

    test('that are words still being typed are only wrong once they are finished', () {
      type('Lingling ');
      expect((emails.wrong, emails.text.text), (false, 'Lingling '));
      expect(emails.finish(), isFalse);
      expect((emails.wrong, emails.text.text), (true, 'Lingling'));
      for (final end in [',', ';', '\n']) {
        type('tofu$end');
        expect(emails.wrong, isTrue, reason: 'nothing more of a name comes after "$end"');
      }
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

  Future<void> show(WidgetTester tester, {double width = 1000, Locale? locale, ListUsersBloc? bloc}) async {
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
              child: BlocProvider<ListUsersBloc>(creator: (_, _) => bloc ?? people, child: const AddPeopleWidget()))),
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

  group('the groups offered are those the server puts someone new in', () {
    testWidgets('of the portfolios this person administers, not where they manage members or are one', (tester) async {
      client
        ..userIsSuperAdmin = false
        ..personState = _adminOfOne();
      await show(tester, bloc: ListUsersBloc(null, client));
      expect(find.text('Bakers'), findsOneWidget);
      expect(find.text('Tasters'), findsNothing);
      expect(find.text('Growers'), findsNothing);
    });

    testWidgets('of every portfolio for a super admin', (tester) async {
      await show(tester, bloc: ListUsersBloc(null, client));
      for (final group in ['Bakers', 'Tasters', 'Growers']) {
        expect(find.text(group), findsOneWidget);
      }
    });

    test('for a new admin service account too', () async {
      client
        ..userIsSuperAdmin = false
        ..personState = _adminOfOne();
      final offered = SelectPortfolioGroupBloc(client, forNewAccount: true);
      addTearDown(offered.dispose);
      expect((await offered.portfolios.first)!.map((p) => p.id), ['p1']);
    });

    test('while someone who is there already can be added where this person manages members', () async {
      client
        ..userIsSuperAdmin = false
        ..personState = _adminOfOne();
      final found = await ListUsersBloc(null, client).findPortfoliosWithGroups();
      expect(found.map((p) => p.id), ['p1', 'p2']);
    });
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

  group('someone added by a request that failed, when tried again', () {
    const orm = 'orm@omu.example';

    /// what the server has of them once they were added after all
    SearchPersonResult person({PersonStatus status = PersonStatus.invited, bool expired = false, bool token = true}) {
      SearchPerson someone(String id, String email) => SearchPerson(
          id: id, name: 'No name', email: email, version: 1, personType: PersonType.person, groupCount: 1, status: status);
      return SearchPersonResult(max: 2, people: [], summarisedPeople: [
        someone('kornaphat', 'kornaphat.$orm'),
        someone('orm', orm),
      ], outstandingRegistrations: [
        OutstandingRegistration(id: 'kornaphat', token: 'not-orm', expired: false),
        if (token) OutstandingRegistration(id: 'orm', token: 'sirilak', expired: expired),
      ]);
    }

    Future<void> addTwice(WidgetTester tester, {Object? first, List<String> groups = const ['Tasters'], bool superAdmin = false}) async {
      people.refuse[orm] = first ?? ApiException(504, 'timeout');
      await show(tester);
      await enter(tester, '$orm ');
      for (final group in groups) {
        await tap(tester, find.text(group));
      }
      if (superAdmin) await tap(tester, find.byType(Switch));
      await tap(tester, button('add-people-submit'));
      expect(find.text("They couldn't be added."), findsOneWidget);
      people.refuse[orm] = ApiException(409, '');
      await tap(tester, button('add-people-retry'));
    }

    // the group called Tasters
    setUp(() => people.inGroups = ['g2']);

    for (final (how, first) in [('the server failed', ApiException(504, 'timeout')), ('the network did', Exception('chago'))]) {
      testWidgets('is added, with their registration link: $how', (tester) async {
        people.found = person();
        await addTwice(tester, first: first);

        expect(people.searched, [orm]);
        expect(find.text('1 person added'), findsOneWidget);
        expect(find.text('https://omu.example/register?token=sirilak'), findsOneWidget);
        expect(button('add-people-copy-$orm'), findsOneWidget);
        expect(find.text('They are already a user.'), findsNothing);
        expect(find.textContaining('not in all'), findsNothing);
        expect(button('add-people-retry'), findsNothing);
      });
    }

    for (final (what, chosen, now) in [
      ('none', ['Tasters'], <String>[]),
      ('only some', ['Bakers', 'Tasters'], ['g1']),
    ]) {
      testWidgets('is not said to be added if they are in $what of the groups, and has a link', (tester) async {
        people.found = person();
        people.inGroups = now;
        await addTwice(tester, groups: chosen);
        expect(find.text('No one was added'), findsOneWidget);
        expect(find.text('They are a user now, but not in all of the groups you chose. Check on the Users page.'),
            findsOneWidget);
        expect(find.text('https://omu.example/register?token=sirilak'), findsOneWidget);
        expect(find.textContaining('Send each person their own link'), findsOneWidget);
        expect(button('add-people-retry'), findsNothing);
      });
    }

    for (final (what, chosen, now) in [
      ('as many other groups', ['Tasters'], ['g9']),
      ('the group chosen and another', ['Tasters'], ['g2', 'g9']),
      ('a group when none was chosen', <String>[], ['g9']),
      ('the administrators of a portfolio', ['Tasters'], ['p1-admins', 'g2']),
    ]) {
      testWidgets('is already a user if someone else invited them before, into $what', (tester) async {
        people.found = person();
        people.inGroups = now;
        await addTwice(tester, groups: chosen);
        expect(find.text('No one was added'), findsOneWidget);
        expect(find.text('They are already a user.'), findsOneWidget);
        expect(find.text('Copy link'), findsNothing);
      });
    }

    for (final (who, superAdmin, said) in [
      ('a super admin is added, though that puts them in the administrators of each portfolio', true, '1 person added'),
      ('one who was not to be a super admin but is was a user before', false, 'No one was added'),
    ]) {
      testWidgets(who, (tester) async {
        people.found = person();
        people.inGroups = ['g0', 'p1-admins', 'g2'];
        await addTwice(tester, superAdmin: superAdmin);
        expect(people.asked.last.$2, superAdmin ? 'g2,g0' : 'g2');
        expect(find.text(said), findsOneWidget);
        expect(find.text('Copy link'), superAdmin ? findsOneWidget : findsNothing);
      });
    }

    testWidgets('is added when no groups were chosen and they are in none', (tester) async {
      people.found = person();
      people.inGroups = [];
      await addTwice(tester, groups: []);
      expect(find.text('1 person added'), findsOneWidget);
      expect(find.textContaining('not in all'), findsNothing);
    });

    testWidgets('can sign in, where nobody registers', (tester) async {
      client.identityProviders.hasLocal = false;
      people.found = person(token: false);
      await addTwice(tester);
      expect(find.text('1 person added'), findsOneWidget);
      expect(find.text('They can sign in now.'), findsOneWidget);
      expect(find.text('Copy link'), findsNothing);
    });

    for (final (what, found) in [
      ('has registered', person(status: PersonStatus.active, token: false)),
      ('was added long before', person(expired: true)),
      ('has a link this person may not have', person(token: false)),
      ('is not found', SearchPersonResult(max: 0, people: [], summarisedPeople: [], outstandingRegistrations: [])),
    ]) {
      testWidgets('is already a user if they are one who $what', (tester) async {
        people.found = found;
        await addTwice(tester);
        expect(find.text('No one was added'), findsOneWidget);
        expect(find.text('They are already a user.'), findsOneWidget);
        expect(find.text('Copy link'), findsNothing);
      });
    }

    for (final what in ['looked for', 'read with their groups']) {
      testWidgets('can be tried once more if they could not be $what', (tester) async {
        final fails = ApiException(504, 'timeout');
        what == 'looked for' ? people.searchFails = fails : people.readFails = fails;
        people.found = person();
        await addTwice(tester);
        expect(find.text("They couldn't be added."), findsOneWidget);

        people.searchFails = people.readFails = null;
        await tap(tester, button('add-people-retry'));
        expect(find.text('https://omu.example/register?token=sirilak'), findsOneWidget);
      });
    }

    testWidgets('is found among many whose addresses have theirs in them', (tester) async {
      people.found = person();
      people.othersFirst = 200;
      await addTwice(tester);
      expect(people.searched, [orm, orm, orm]);
      expect(find.text('https://omu.example/register?token=sirilak'), findsOneWidget);
      expect(find.text('They are already a user.'), findsNothing);
    });

    testWidgets('is still looked for if a try in between was refused for another reason', (tester) async {
      people.found = person();
      people.refuse[orm] = ApiException(504, 'timeout');
      await show(tester);
      await enter(tester, '$orm ');
      await tap(tester, find.text('Tasters'));
      await tap(tester, button('add-people-submit'));
      people.refuse[orm] = ApiException(429, 'Too many');
      await tap(tester, button('add-people-retry'));
      expect(people.searched, isEmpty);

      people.refuse[orm] = ApiException(409, '');
      await tap(tester, button('add-people-retry'));
      expect(people.searched, [orm]);
      expect(find.text('https://omu.example/register?token=sirilak'), findsOneWidget);
      expect(find.text('They are already a user.'), findsNothing);
    });
  });

  testWidgets('someone who is a user the first time is not looked for', (tester) async {
    people.refuse['orm@omu.example'] = ApiException(409, '');
    await show(tester);
    await enter(tester, 'orm@omu.example ');
    await tap(tester, button('add-people-submit'));
    expect(find.text('They are already a user.'), findsOneWidget);
    expect(people.searched, isEmpty);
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
