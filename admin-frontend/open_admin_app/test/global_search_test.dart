import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart' as mr;
import 'package:open_admin_app/api/client_api.dart';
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

  test('going to a result in another portfolio switches portfolio first, then the application', () async {
    final ids = StreamController<String?>.broadcast();
    final done = switchTo(client, 'always-wonder', 'isaan', portfolioIds: ids.stream);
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
}
