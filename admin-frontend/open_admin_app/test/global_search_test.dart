import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart' as mr;
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/person_state.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/navigation/global_search.dart';
import 'package:open_admin_app/widgets/navigation/global_search_bloc.dart';
import 'package:open_admin_app/widgets/navigation/nav_context_bar.dart';
import 'package:open_admin_app/widgets/navigation/nav_pages.dart';
import 'package:openapi_dart_common/openapi.dart';

class _Client implements ManagementRepositoryClientBloc {
  @override
  final ApiClient apiClient = ApiClient(basePath: 'https://omuandco.example');

  String? pid;
  String? aid;
  final calls = <String>[];

  _Client({this.pid});

  @override
  String? get currentPid => pid;

  @override
  void setCurrentPid(String? pid) {
    calls.add('pid:$pid');
    this.pid = pid;
  }

  @override
  void setCurrentAid(String? aid) {
    calls.add('aid:$aid');
    this.aid = aid;
  }

  @override
  void setCurrentEnvId(String? envId) {
    calls.add('env:$envId');
  }

  StreamValley? valley;

  @override
  StreamValley get streamValley => valley!;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// answers each search when its completer completes, so a test decides the order answers arrive in
class _Api implements mr.SearchServiceApi {
  final asked = <({String q, String? portfolioId, int? max})>[];
  final answers = <Completer<mr.SearchResults>>[];

  @override
  Future<mr.SearchResults> search(String q,
      {options, String? portfolioId, int? max}) {
    asked.add((q: q, portfolioId: portfolioId, max: max));
    final answer = Completer<mr.SearchResults>();
    answers.add(answer);
    return answer.future;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

mr.SearchResults _found(String key) => mr.SearchResults(
    features: [
      mr.SearchFeature(
          id: 'f-$key',
          key: key,
          name: key,
          valueType: mr.FeatureValueType.BOOLEAN,
          applicationId: 'char-siu',
          applicationName: 'Char Siu',
          portfolioId: 'kwong-pastry',
          portfolioName: 'Kwong Pastry')
    ],
    moreFeatures: false,
    applications: [],
    moreApplications: false,
    people: [],
    morePeople: false,
    serviceAccounts: [],
    moreServiceAccounts: false,
    applicationStrategies: [],
    moreApplicationStrategies: false,
    portfolioStrategies: [],
    morePortfolioStrategies: false,
    featureGroups: [],
    moreFeatureGroups: false,
    scheduledRollouts: [],
    moreScheduledRollouts: false,
    peopleSearched: true);

void main() {
  const pause = Duration(milliseconds: 10);

  late _Client client;
  late _Api api;
  late GlobalSearchBloc bloc;

  setUp(() {
    client = _Client(pid: 'kwong-pastry');
    api = _Api();
    bloc = GlobalSearchBloc(client, api: api, debounce: pause);
  });

  tearDown(() => bloc.dispose());

  test('nothing is asked until the query has 2 characters', () async {
    bloc.setQuery('l');
    await Future.delayed(pause * 3);
    expect(api.asked, isEmpty);
    expect(bloc.current.searchable, isFalse);
    expect(bloc.current.loading, isFalse);
  });

  test('it waits for a pause in the typing, then asks once, trimmed, in the current portfolio', () async {
    bloc.setQuery('li');
    bloc.setQuery('lin');
    bloc.setQuery(' ling ');
    expect(bloc.current.loading, isTrue);
    await Future.delayed(pause * 3);
    expect(api.asked, hasLength(1));
    expect(api.asked.single.q, 'ling');
    expect(api.asked.single.portfolioId, 'kwong-pastry');
    expect(api.asked.single.max, GlobalSearchBloc.perKind);

    api.answers.single.complete(_found('keep_silent'));
    await Future.delayed(Duration.zero);
    expect(bloc.current.loading, isFalse);
    expect(bloc.current.results!.features.single.key, 'keep_silent');
  });

  test('everywhere searches without a portfolio, and starts there when there is no current portfolio', () async {
    bloc.setQuery('orm');
    await Future.delayed(pause * 3);
    bloc.setEverywhere(true);
    await Future.delayed(pause * 3);
    expect(api.asked.map((a) => a.portfolioId), ['kwong-pastry', null]);

    final noPortfolio = GlobalSearchBloc(_Client(), api: api, debounce: pause);
    expect(noPortfolio.current.everywhere, isTrue);
    noPortfolio.dispose();
  });

  test('an answer for an older query that arrives last is dropped', () async {
    bloc.setQuery('chago');
    await Future.delayed(pause * 3);
    bloc.setQuery('char-siu');
    await Future.delayed(pause * 3);
    expect(api.asked.map((a) => a.q), ['chago', 'char-siu']);

    api.answers[1].complete(_found('char_siu'));
    await Future.delayed(Duration.zero);
    api.answers[0].complete(_found('chago'));
    await Future.delayed(Duration.zero);

    expect(bloc.current.query, 'char-siu');
    expect(bloc.current.results!.features.single.key, 'char_siu');
  });

  test('a failed search says so, and the next one recovers', () async {
    bloc.setQuery('tofu');
    await Future.delayed(pause * 3);
    api.answers.single.completeError(ApiException(500, 'down'));
    await Future.delayed(Duration.zero);
    expect(bloc.current.failed, isTrue);

    bloc.setQuery('tofu tart');
    await Future.delayed(pause * 3);
    api.answers.last.complete(_found('tofu_tart'));
    await Future.delayed(Duration.zero);
    expect(bloc.current.failed, isFalse);
    expect(bloc.current.results!.features.single.key, 'tofu_tart');
  });

  test('a query longer than the server takes is cut to its limit', () async {
    bloc.setQuery('x' * 150);
    await Future.delayed(pause * 3);
    expect(api.asked.single.q.length, GlobalSearchBloc.maxQuery);
  });

  Future<bool> known(String _) async => true;

  test('going to a result in another portfolio switches portfolio first, then the application', () async {
    final ids = StreamController<String?>.broadcast();
    final done = switchTo(client, 'always-wonder', 'isaan', portfolioKnown: known, portfolioIds: ids.stream);
    await Future.delayed(Duration.zero);
    expect(client.calls, ['pid:always-wonder', 'aid:null']);
    ids.add('always-wonder');
    await done;
    expect(client.calls, ['pid:always-wonder', 'aid:null', 'aid:isaan']);
    await ids.close();
  });

  test('going to a result in the current portfolio only changes the application', () async {
    await switchTo(client, 'kwong-pastry', 'char-siu');
    expect(client.calls, ['aid:char-siu']);
  });

  test('a result in a portfolio that can\'t be found, even after reloading the list, changes nothing', () async {
    await expectLater(
        switchTo(client, 'sethratanapong', 'isaan', portfolioKnown: (_) async => false),
        throwsA(isA<PortfolioUnavailable>()));
    expect(client.calls, isEmpty);
  });

  test('a portfolio switch that never takes effect stops before choosing the application', () async {
    final ids = StreamController<String?>.broadcast();
    await expectLater(
        switchTo(client, 'always-wonder', 'isaan',
            portfolioKnown: known, portfolioIds: ids.stream, wait: pause),
        throwsA(isA<PortfolioUnavailable>()));
    expect(client.calls, ['pid:always-wonder', 'aid:null']);
    await ids.close();
  });

  test('a scheduled rollout opens in its own environment, once its application has loaded', () async {
    final apps = StreamController<String?>.broadcast();
    final done = switchTo(client, 'kwong-pastry', 'char-siu',
        environmentId: 'khon-kaen', applicationIds: apps.stream);
    await Future.delayed(Duration.zero);
    // loading the application clears the environment, so it isn't set before then
    expect(client.calls, ['aid:char-siu']);
    apps.add('char-siu');
    await done;
    expect(client.calls, ['aid:char-siu', 'env:khon-kaen']);
    await apps.close();
  });

  test('a scheduled rollout whose application never loads opens nothing, rather than another environment', () async {
    final apps = StreamController<String?>.broadcast();
    await expectLater(
        switchTo(client, 'kwong-pastry', 'char-siu',
            environmentId: 'khon-kaen', applicationIds: apps.stream, wait: const Duration(milliseconds: 20)),
        throwsA(isA<ApplicationUnavailable>()));
    expect(client.calls, ['aid:char-siu']);
    await apps.close();
  });

  testWidgets('a switcher in a short window keeps its footer on screen, and its list scrolls', (tester) async {
    tester.view.physicalSize = const Size(800, 400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final valley = StreamValley(PersonState());
    valley.currentPortfolioApplications = [
      for (var i = 0; i < 40; i++)
        mr.Application(id: 'app-$i', name: 'Kwong pastry $i', version: 1, portfolioId: 'kwong-pastry')
    ];
    client.valley = valley;

    await tester.pumpWidget(MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
        body: Padding(
          padding: const EdgeInsets.only(top: 40),
          child: Builder(
              builder: (anchor) => TextButton(
                  onPressed: () => showAnchoredPanel(
                      anchor, (_) => ApplicationSwitcher(mrClient: client, currentId: null),
                      width: 360),
                  child: const Text('Applications'))),
        ),
      ),
    ));
    await tester.tap(find.text('Applications'));
    await tester.pumpAndSettle();

    final footer = find.text('All applications');
    expect(footer.hitTestable(), findsOneWidget);
    expect(tester.getRect(footer).bottom, lessThanOrEqualTo(400));
    expect(tester.takeException(), isNull);
  });

  testWidgets('a long switcher list opens scrolled to the current entry', (tester) async {
    final valley = StreamValley(PersonState());
    valley.currentPortfolioApplications = [
      for (var i = 0; i < 200; i++)
        mr.Application(id: 'app-$i', name: 'Ormkorn bakery $i', version: 1, portfolioId: 'kwong-pastry')
    ];
    client.valley = valley;

    await tester.pumpWidget(MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
        body: Padding(
          padding: const EdgeInsets.only(top: 40),
          child: Builder(
              builder: (anchor) => TextButton(
                  onPressed: () => showAnchoredPanel(
                      anchor, (_) => ApplicationSwitcher(mrClient: client, currentId: 'app-180'),
                      width: 360),
                  child: const Text('Applications'))),
        ),
      ),
    ));
    await tester.tap(find.text('Applications'));
    await tester.pumpAndSettle();

    expect(find.text('Ormkorn bakery 180').hitTestable(), findsOneWidget);
    expect(find.text('Ormkorn bakery 0').hitTestable(), findsNothing);
  });

  group('pages', () {
    const pages = [
      NavPage(name: 'Features', section: 'Application', icon: Icons.flag, route: '/dashboard'),
      NavPage(name: 'Groups', section: 'Portfolio', icon: Icons.people, route: '/groups'),
      NavPage(name: 'Users', section: 'Organization', icon: Icons.person, route: '/users'),
    ];

    test('match by name or section, ignoring case', () {
      expect(matchingNavPages(pages, 'GROUP').map((p) => p.name), ['Groups']);
      expect(matchingNavPages(pages, 'organ').map((p) => p.name), ['Users']);
    });

    test('an empty query matches none', () {
      expect(matchingNavPages(pages, '  '), isEmpty);
    });
  });

  test('a badge shows the first letters of the first two words', () {
    expect(NameBadge.initials('Kwong Pastry Bakers'), 'KP');
    expect(NameBadge.initials('omu'), 'O');
    expect(NameBadge.initials('鄺玲玲 Kwong'), '鄺K');
    expect(NameBadge.initials('  '), '?');
  });

  test('the choice of this portfolio or everywhere is only offered with more than one portfolio to see', () {
    mr.Portfolio portfolio(String name) => mr.Portfolio(id: name, name: name, version: 1);
    final bakery = portfolio('Kwong Pastry');
    final studio = portfolio('Omu&Co');
    expect(offerSearchScope('Kwong Pastry', [bakery, studio]), isTrue);
    // most organizations have one portfolio, where both would find the same things
    expect(offerSearchScope('Kwong Pastry', [bakery]), isFalse);
    // the list not loaded yet, or no current portfolio to narrow to
    expect(offerSearchScope('Kwong Pastry', null), isFalse);
    expect(offerSearchScope(null, [bakery, studio]), isFalse);
  });

  group('Enter', () {
    Future<void> found() async {}
    Future<void> page() async {}

    test('opens the first row that can be opened, skipping those that cannot', () {
      final hits = [SearchHit(null), SearchHit(found), SearchHit(page, page: true)];
      expect(enterTarget(hits, const GlobalSearchState(query: 'tofu')), same(found));
    });

    test('never opens a result for the query before while the next is on its way', () async {
      bloc.setQuery('tofu');
      await Future.delayed(pause * 3);
      api.answers.single.complete(_found('tofu_tart'));
      await Future.delayed(Duration.zero);
      expect(bloc.current.results!.features.single.key, 'tofu_tart');

      // typed more, and pressed Enter before the answer (or before the pause in typing ended): tofu's rows still show
      bloc.setQuery('char siu');
      expect(bloc.current.results!.features.single.key, 'tofu_tart');
      expect(enterTarget([SearchHit(found)], bloc.current), isNull);
      // a page is matched against what is in the box, so it can still be opened
      expect(enterTarget([SearchHit(found), SearchHit(page, page: true)], bloc.current), same(page));

      await Future.delayed(pause * 3);
      api.answers.last.complete(_found('char_siu'));
      await Future.delayed(Duration.zero);
      expect(enterTarget([SearchHit(found)], bloc.current), same(found));
    });
  });

  group('opening a result decides by its own portfolio', () {
    const bakery = 'kwong-pastry';
    const studio = 'always-wonder';

    mr.Group group(String id, String? portfolioId, {bool admin = false}) =>
        mr.Group(id: id, version: 1, name: id, portfolioId: portfolioId, admin: admin);

    PersonState personIn(List<mr.Group> groups) => PersonState()
      ..updatePerson(
          mr.Person(
              id: mr.PersonId(id: 'orm'),
              name: 'Orm Kornaphat',
              email: 'orm@kwongpastry.example',
              groups: groups),
          'org');

    test('a service account opens for an admin of its portfolio, wherever they are now', () {
      // orm administers the studio, and is only a member of the bakery
      final orm = personIn([group('studio admins', studio, admin: true), group('bakers', bakery)]);
      expect(canOpenServiceAccount(orm, studio), isTrue);
      expect(canOpenServiceAccount(orm, bakery), isFalse);
      expect(canOpenServiceAccount(personIn([group('superusers', null, admin: true)]), bakery), isTrue);
    });

    test('a person opens where the one searching may manage people', () {
      final adminOfStudio = personIn([group('studio admins', studio, admin: true), group('bakers', bakery)]);
      // in the bakery they may not manage people, so it opens in the studio
      expect(whereToManagePeople(adminOfStudio, bakery), (switchTo: studio));
      expect(whereToManagePeople(adminOfStudio, studio), (switchTo: null));
      expect(whereToManagePeople(personIn([group('superusers', null, admin: true)]), bakery), (switchTo: null));
      // an admin of nothing may not
      expect(whereToManagePeople(personIn([group('bakers', bakery)]), bakery), isNull);
    });
  });

  test('pages the side menu hides are not offered, even when their route would open', () {
    const pages = [
      NavPage(name: 'Applications', section: 'Portfolio', icon: Icons.apps, route: '/applications'),
      NavPage(
          name: 'Portfolio strategies',
          section: 'Portfolio',
          icon: Icons.call_split,
          route: '/portfolio-strategies',
          inMenu: false),
      NavPage(name: 'Users', section: 'Organization', icon: Icons.person, route: '/users'),
    ];
    expect(shownNavPages(pages, (route) => true).map((p) => p.name), ['Applications', 'Users']);
    expect(shownNavPages(pages, (route) => route != '/users').map((p) => p.name), ['Applications']);
  });

  test('an answer with a service account (in no application) and an application with no description can be read', () {
    // read from JSON, as the server sends it: anything not in an application or environment leaves those out
    final read = mr.SearchResults.fromJson({
      ..._found('kwong').toJson(),
      'applications': [
        {'id': 'tofu', 'name': 'Tofu', 'portfolioId': 'kwong-pastry', 'portfolioName': 'Kwong Pastry'}
      ],
      'serviceAccounts': [
        {'id': 'chago', 'name': 'chago', 'portfolioId': 'kwong-pastry', 'portfolioName': 'Kwong Pastry'}
      ],
    });
    expect(read.applications.single.description, isNull);
    expect(read.serviceAccounts.single.applicationId, isNull);
    expect(read.serviceAccounts.single.environmentName, isNull);
  });
}
