import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/common/fh_undo_message.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:open_admin_app/widgets/user/list/list_users_widget.dart';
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

/// a directory group puts Lingling Kwong in every group, so the server puts them back
class _Groups implements GroupServiceApi {
  @override
  dynamic noSuchMethod(Invocation invocation) => Future<Group>.value(Group(id: 'g1', name: 'Bakers', version: 1, simpleMembers: [
        if (invocation.namedArguments[#includeMembersV2] == true)
          AnemicPerson(id: 'ling', name: 'Lingling Kwong', email: 'ling@omu.example', type: PersonType.person)
      ]));
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final GroupServiceApi groupServiceApi = _Groups();
  @override
  final StreamValley streamValley = _Valley();
  @override
  final ApiClient apiClient = ApiClient();
  @override
  final _Capabilities identityProviders = _Capabilities();
  @override
  bool userIsSuperAdmin = true;
  @override
  Person person = Person(id: PersonId(id: 'fiona'), name: 'Fiona');

  /// null for all of them
  Set<String>? manages;
  final said = <Widget>[];
  final errors = <Object>[];

  @override
  bool canManageGroupMembers(String? pid) => manages?.contains(pid) ?? true;
  @override
  String registrationUrl(String token) => 'https://omu.example/register?token=$token';
  @override
  void addSnackbar(Widget? content) => said.add(content!);
  @override
  Future<void> dialogError(e, StackTrace? s, {String? messageTitle, String messageBody = '', bool showDetails = true}) async =>
      errors.add(e as Object);
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

Group _group(String id, String name, String? portfolio, {bool admin = false}) =>
    Group(id: id, name: name, portfolioId: portfolio, admin: admin, version: 1, applicationRoles: [], environmentRoles: [], members: []);

final _bakers = _group('g1', 'Bakers', 'p1');
final _tasters = _group('g2', 'Tasters', 'p1');
final _omuAdmins = _group('g3', 'Omu Administrators', 'p2', admin: true);
final _superusers = _group('g0', 'org_admin', null, admin: true);

class _People extends ListUsersBloc {
  final _Client client;
  final people = <String, SearchPerson>{};
  final tokens = <String, ({String token, bool expired})>{};
  final groups = <String, List<Group>>{};
  final asked = <({String? filter, PersonStatus? status, int? from})>[];
  final done = <String>[];
  bool refuses = false;

  /// removing someone asks the server that puts them back
  bool fromDirectory = false;

  /// what reading someone waits for
  Future<void>? slowRead;

  _People(this.client) : super(null, client) {
    add('ling', 'Lingling Kwong', PersonStatus.active, [_bakers], seen: DateTime.now());
    add('orm', 'Orm Kornaphat', PersonStatus.active, [_superusers, _omuAdmins],
        seen: DateTime.now().subtract(const Duration(days: 1)));
    add('fiona', 'Fiona', PersonStatus.active, []);
    add('chago', 'No name', PersonStatus.invited, []);
    add('juad', 'No name', PersonStatus.invited, []);
    add('fwend', 'Fwend', PersonStatus.deactivated, []);
    tokens['chago'] = (token: 'char-siu', expired: false);
    tokens['juad'] = (token: 'old', expired: true);
  }

  void add(String id, String name, PersonStatus status, List<Group> inGroups, {DateTime? seen}) {
    groups[id] = inGroups;
    people[id] = SearchPerson(
        id: id,
        name: name,
        email: '$id@omu.example',
        version: 1,
        personType: PersonType.person,
        status: status,
        whenLastAuthenticated: seen,
        groupCount: inGroups.length);
  }

  void _become(String id, PersonStatus status) {
    people[id]!.status = status;
    if (status == PersonStatus.deactivated) groups[id] = [];
  }

  @override
  Future<SearchPersonResult> findPeople(int? pageSize, int? startAt, String? filter, SortOrder? sortOrder,
      PersonType personType,
      {SearchPersonSortBy? sortBy, bool? includeDeactivated, PersonStatus? status}) async {
    asked.add((filter: filter, status: status, from: startAt));
    final found = [
      for (final p in people.values)
        if ((status == null || p.status == status) &&
            (filter == null || '${p.name} ${p.email}'.toLowerCase().contains(filter)))
          // a copy, as each answer from the server is
          p.copyWith()
    ];
    return SearchPersonResult(
        max: found.length,
        people: [],
        summarisedPeople: found.skip(startAt!).take(pageSize!).toList(),
        outstandingRegistrations: [
          for (final MapEntry(:key, :value) in tokens.entries)
            OutstandingRegistration(id: key, token: value.token, expired: value.expired)
        ]);
  }

  @override
  Future<Person> getPerson(String id) async {
    await slowRead;
    if (people[id]!.status == PersonStatus.deactivated) throw ApiException(404, 'not found');
    return Person(id: PersonId(id: id), name: people[id]!.name, version: 1, groups: [...groups[id]!]);
  }

  @override
  Future<List<Portfolio>> findPortfoliosWithGroups() async => [
        Portfolio(id: 'p1', name: 'Kwong Pastry', version: 1, groups: [_bakers, _tasters]),
        Portfolio(id: 'p2', name: 'Omu', version: 1, groups: [_omuAdmins]),
      ].where((p) => client.canManageGroupMembers(p.id)).toList();

  Future<bool> _try(String what, void Function() change) async {
    if (refuses) return false;
    done.add(what);
    change();
    return true;
  }

  @override
  Future<bool> addToGroup(Group group, String personId) =>
      _try('add $personId ${group.name}', () => groups[personId] = [...groups[personId]!, group]);

  @override
  Future<GroupRemoval> removeFromGroup(Group group, String personId) async {
    if (fromDirectory) return super.removeFromGroup(group, personId);
    final done = await _try('remove $personId ${group.name}', () => groups[personId]!.removeWhere((g) => g.id == group.id));
    return done ? GroupRemoval.removed : GroupRemoval.refused;
  }

  @override
  Future<String> renewRegistration(String email) async {
    tokens['juad'] = (token: 'new', expired: false);
    return client.registrationUrl('new');
  }

  @override
  Future deletePerson(String personId, bool includeGroups) async {
    done.add('deactivate $personId');
    _become(personId, PersonStatus.deactivated);
  }

  @override
  Future<void> activatePerson(SearchPerson person) async {
    done.add('activate ${person.id}');
    _become(person.id, PersonStatus.active);
  }
}

void main() {
  late _Client client;
  late _People people;
  setUp(() {
    client = _Client();
    people = _People(client);
  });

  Finder id(String testId) => find.byWidgetPredicate((w) => w is FHTestId && w.id == testId);
  Finder inside(String testId, Finder what) => find.descendant(of: id(testId), matching: what);
  Finder rowOf(String who) => id('person-$who@omu.example');

  Future<void> show(WidgetTester tester, {double width = 1400, Locale? locale}) async {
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
              child: BlocProvider<ListUsersBloc>(creator: (_, _) => people, child: const PersonListWidget()))),
    ));
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, Finder what) async {
    await tester.ensureVisible(what);
    await tester.tap(what);
    await tester.pumpAndSettle();
  }

  /// what was last copied, asked for once a copy has happened
  String? Function() clipboard(WidgetTester tester) {
    String? text;
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method == 'Clipboard.setData') text = (call.arguments as Map)['text'] as String;
      return null;
    });
    addTearDown(() => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, null));
    return () => text;
  }

  testWidgets('each person has their status and when they last signed in', (tester) async {
    await show(tester);
    Finder inTable(String text) => find.descendant(of: find.byType(DataTable), matching: find.text(text));
    expect(inTable('Active'), findsNWidgets(3));
    expect(inTable('Invited'), findsOneWidget);
    expect(inTable('Link expired'), findsOneWidget);
    expect(inTable('Deactivated'), findsOneWidget);
    expect(inTable('Not yet registered'), findsNWidgets(2));
    expect(inTable('Today'), findsOneWidget);
    expect(inTable('Yesterday'), findsOneWidget);
    expect(inTable('Never'), findsNWidgets(4));
  });

  testWidgets('a status is asked of the server, with what was searched for, and both can be cleared', (tester) async {
    await show(tester);
    await tap(tester, id('people-show-invited'));
    expect(people.asked.last.status, PersonStatus.invited);
    expect(rowOf('chago'), findsOneWidget);
    expect(rowOf('ling'), findsNothing);

    await tester.enterText(inside('people-search', find.byType(TextField)), 'Kwong');
    await tester.pump(PersonListWidget.searchDelay);
    await tester.pumpAndSettle();
    expect(people.asked.last, (filter: 'kwong', status: PersonStatus.invited, from: 0));
    expect(find.text('No one matches'), findsOneWidget);

    await tap(tester, id('people-clear'));
    expect(people.asked.last, (filter: null, status: null, from: 0));
    expect(rowOf('ling'), findsOneWidget);
    expect(tester.widget<TextField>(inside('people-search', find.byType(TextField))).controller!.text, isEmpty);
  });

  testWidgets('someone opened while deactivated can be activated, and their groups are read then', (tester) async {
    await show(tester);
    await tap(tester, rowOf('fwend'));
    final slow = Completer<void>();
    people.slowRead = slow.future;
    await tester.ensureVisible(id('person-activate'));
    await tester.tap(inside('person-activate', find.byType(FilledButton)));
    for (var i = 0; i < 5; i++) {
      await tester.pump(const Duration(milliseconds: 100));
    }
    expect(tester.takeException(), isNull);
    expect(people.done, ['activate fwend']);
    expect(id('person-add-group'), findsNothing);

    slow.completeError(ApiException(500, 'chago'));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    expect(find.text('Retry'), findsOneWidget);
    people.slowRead = null;
    await tap(tester, find.text('Retry'));
    expect(find.text("They aren't in any groups."), findsOneWidget);
    expect(id('person-add-group'), findsOneWidget);
  });

  testWidgets('groups are removed and added at once, each can be undone, and the list keeps count', (tester) async {
    await show(tester);
    await tap(tester, rowOf('ling'));
    Finder count(String n) => find.descendant(of: find.byType(DataTable), matching: find.text(n));
    expect(count('1'), findsOneWidget);
    expect(find.text('Kwong Pastry'), findsOneWidget);

    await tap(tester, inside('person-remove-group-Bakers', find.byType(IconButton)));
    expect(people.groups['ling'], isEmpty);
    expect(find.text("They aren't in any groups."), findsOneWidget);
    expect(count('1'), findsNothing);
    final removed = client.said.single as FHUndoMessage;
    expect(removed.message, 'Lingling Kwong removed from Bakers');
    removed.onPressed();
    await tester.pumpAndSettle();
    expect(people.groups['ling'], [_bakers]);
    expect(count('1'), findsOneWidget);

    await tap(tester, inside('person-add-group', find.byType(TextButton)));
    expect(id('group-picker-Kwong Pastry-Bakers'), findsNothing, reason: 'already in it');
    await tap(tester, inside('group-picker-Kwong Pastry-Tasters', find.byType(FilterChip)));
    expect(id('person-remove-group-Tasters'), findsOneWidget);
    expect(id('group-picker-Kwong Pastry-Tasters'), findsNothing);
    expect(count('2'), findsNWidgets(2), reason: 'Orm is in two as well');
    expect(people.done.last, 'add ling Tasters');
  });

  testWidgets('a group that is refused stays as it was, and nothing says it changed', (tester) async {
    await show(tester);
    people.refuses = true;
    await tap(tester, rowOf('ling'));
    await tap(tester, inside('person-remove-group-Bakers', find.byType(IconButton)));
    expect(id('person-remove-group-Bakers'), findsOneWidget);
    expect(client.said, isEmpty);
  });

  testWidgets('a group the identity provider puts them in is said to stay, with nothing to undo', (tester) async {
    await show(tester);
    people.fromDirectory = true;
    await tap(tester, rowOf('ling'));
    await tap(tester, inside('person-remove-group-Bakers', find.byType(IconButton)));
    expect(id('person-remove-group-Bakers'), findsOneWidget);
    expect((client.said.single as Text).data, contains('Lingling Kwong stays in Bakers'));
  });

  testWidgets("a superuser can't be taken out of an administrators group, or the superusers", (tester) async {
    await show(tester);
    await tap(tester, rowOf('orm'));
    expect(find.text('Organization super admin'), findsOneWidget);
    expect(find.text('Superuser'), findsOneWidget);
    expect(find.byWidgetPredicate((w) => w is FHTestId && w.id.startsWith('person-remove-group')), findsNothing);
  });

  testWidgets('a portfolio administrator only changes the groups of their portfolio, and deactivates no one', (tester) async {
    client
      ..userIsSuperAdmin = false
      ..manages = {'p2'};
    await show(tester);
    await tap(tester, rowOf('ling'));
    expect(find.text('Bakers'), findsOneWidget);
    expect(id('person-remove-group-Bakers'), findsNothing);
    expect(id('person-deactivate'), findsNothing);
    await tap(tester, inside('person-add-group', find.byType(TextButton)));
    expect(id('group-picker-Kwong Pastry-Tasters'), findsNothing);
    expect(id('group-picker-Omu-Omu Administrators'), findsOneWidget);
  });

  testWidgets('a registration link is copied, and one that expired is renewed first', (tester) async {
    await show(tester);
    final text = clipboard(tester);
    await tap(tester, rowOf('chago'));
    await tap(tester, inside('person-copy-link', find.byType(FilledButton)));
    expect(text(), 'https://omu.example/register?token=char-siu');

    await tap(tester, rowOf('juad'));
    expect(find.text('Their registration link has expired'), findsOneWidget);
    await tap(tester, inside('person-copy-link', find.byType(FilledButton)));
    expect(text(), 'https://omu.example/register?token=new');
    expect(find.text('Link expired'), findsNothing);
    expect(find.text('Copy link'), findsOneWidget);
  });

  testWidgets('where nobody registers there are no links', (tester) async {
    client.identityProviders.hasLocal = false;
    await show(tester);
    expect(find.text('Link expired'), findsNothing);
    expect(find.text('Not signed in yet'), findsOneWidget);
    await tap(tester, rowOf('chago'));
    expect(id('person-copy-link'), findsNothing);
  });

  testWidgets('someone is deactivated after being asked about, and activated again', (tester) async {
    await show(tester);
    await tap(tester, rowOf('ling'));
    await tap(tester, inside('person-deactivate', find.byType(TextButton)));
    expect(find.text('Deactivate Lingling Kwong?'), findsOneWidget);
    await tap(tester, find.text('Keep them active'));
    expect(people.done, isEmpty);

    await tap(tester, inside('person-deactivate', find.byType(TextButton)));
    await tap(tester, inside('person-confirm-deactivate', find.byType(FilledButton)));
    expect(people.done, ['deactivate ling']);
    // still open, and now offers the way back
    await tap(tester, inside('person-activate', find.byType(FilledButton)));
    expect(people.done, ['deactivate ling', 'activate ling']);
    expect(id('person-deactivate'), findsOneWidget);
    expect(client.errors, isEmpty);
  });

  testWidgets('someone deactivated in the list of who is active leaves it, with their details', (tester) async {
    await show(tester);
    await tap(tester, id('people-show-active'));
    await tap(tester, rowOf('ling'));
    await tap(tester, inside('person-deactivate', find.byType(TextButton)));
    await tap(tester, inside('person-confirm-deactivate', find.byType(FilledButton)));
    expect(rowOf('ling'), findsNothing);
    expect(id('person-close'), findsNothing);
  });

  testWidgets("nobody can deactivate themselves", (tester) async {
    await show(tester);
    await tap(tester, rowOf('fiona'));
    expect(id('person-edit'), findsOneWidget);
    expect(id('person-deactivate'), findsNothing);
  });

  testWidgets('on a phone the details take the place of the list, which is on the same page after', (tester) async {
    for (var i = 0; i < 12; i++) {
      people.add('uni$i', 'Uni $i', PersonStatus.active, []);
    }
    await show(tester, width: 390);
    expect(find.text('Last sign in'), findsNothing);
    await tap(tester, find.byIcon(Icons.chevron_right));
    await tap(tester, rowOf('uni8'));
    expect(find.byType(DataTable).hitTestable(), findsNothing);
    expect(id('person-close').hitTestable(), findsOneWidget);
    final reads = people.asked.length;
    await tap(tester, inside('person-close', find.byType(IconButton)));
    expect(rowOf('uni8').hitTestable(), findsOneWidget);
    expect(people.asked.length, reads);
  });

  testWidgets('it fits on a phone in Chinese', (tester) async {
    await show(tester, width: 360, locale: const Locale('zh'));
    await tap(tester, rowOf('juad'));
    expect(find.text('更新并复制链接'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
