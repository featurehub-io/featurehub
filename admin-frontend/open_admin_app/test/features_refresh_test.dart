import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:dio/dio.dart' show Options;
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/features_data_table.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/feature_filter_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';
import 'package:shared_preferences/shared_preferences.dart';

const _pastry = 'app-kwong-pastry';
const _chago = 'app-chago';

/// A request the page made, waiting for its answer when its kind is held.
class _Request {
  final String kind;
  final String appId;
  final List<QueryParam> query;
  final _answer = Completer<Object>();

  _Request(this.kind, this.appId, this.query);

  Iterable<String> param(String name) =>
      query.where((q) => q.name == name).map((q) => q.value);

  void answer(Object json) => _answer.complete(json);

  void fail() => _answer.completeError(ApiException(500, 'juad'));
}

/// The server: it answers with what it has when asked, or for the kinds of request in [held], when the test says so.
class _Server extends ApiClient {
  static const environments = 'environments';
  static const shown = 'shown';
  static const save = 'save';
  static const features = 'features';
  static const strategies = 'strategies';

  final requests = <_Request>[];
  final held = <String>{};

  final environmentNames = {
    _pastry: ['isaan', 'kohn-kaen'],
    _chago: ['tofu'],
  };
  final shownIds = <String, List<String>>{};

  // the first name of an environment that was renamed, which its id is made from
  final firstNames = <String, String>{};

  // the shared strategy each application and portfolio has, by name
  final strategyNames = <String, String>{};

  // how many features each application has
  final featureCounts = <String, int>{};

  Object environmentsOf(String appId) => [
        for (final name in environmentNames[appId]!)
          Environment(
                  id: '$appId-${firstNames[name] ?? name}',
                  name: name,
                  applicationId: appId,
                  version: 1)
              .toJson()
      ];

  Object shownIn(String appId) =>
      HiddenEnvironments(environmentIds: shownIds[appId] ?? []).toJson();

  Object featuresOf(String appId, [int maxFeatures = 0]) =>
      ApplicationFeatureValues(
          applicationId: appId,
          features: [],
          environments: [],
          maxFeatures: maxFeatures).toJson();

  Object strategiesOf(String id) => {
        'max': 1,
        'page': 0,
        'items': [
          if (strategyNames.containsKey(id))
            {
              'strategy': {
                'id': 'strategy-$id',
                'name': strategyNames[id],
                'disabled': false,
              },
              'whenUpdated': '2026-12-23T00:00:00Z',
              'whenCreated': '2026-12-23T00:00:00Z',
              'updatedBy': {'name': 'orm', 'email': 'orm@kwong.example'},
              'usage': [],
            }
        ]
      };

  @override
  Future<ApiResponse> invokeAPI(String path, Iterable<QueryParam> queryParams,
      Object? body, List<String> authNames, Options options) async {
    final appId = path.split('/')[path.contains('/user-data/') ? 4 : 3];
    final String kind;
    if (path.endsWith('/environment')) {
      kind = environments;
    } else if (path.endsWith('/hidden-environments')) {
      kind = options.method == 'GET' ? shown : save;
    } else if (path.endsWith('/all-feature-environment')) {
      kind = features;
    } else {
      kind = strategies;
    }

    final request = _Request(kind, appId, queryParams.toList());
    requests.add(request);

    final Object json;
    if (held.contains(kind)) {
      json = await request._answer.future;
    } else {
      json = switch (kind) {
        environments => environmentsOf(appId),
        shown => shownIn(appId),
        save => body!,
        features => featuresOf(appId, featureCounts[appId] ?? 0),
        _ => strategiesOf(appId),
      };
    }
    return ApiResponse(200, {}, Stream.value(utf8.encode(jsonEncode(json))));
  }

  List<_Request> of(String kind) =>
      requests.where((r) => r.kind == kind).toList();
}

class _StreamValley implements StreamValley {
  final appId = BehaviorSubject<String?>();

  @override
  Stream<String?> get currentAppIdStream => appId.stream;

  @override
  Stream<String?> get currentPortfolioIdStream => const Stream.empty();

  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream => const Stream.empty();

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final errors = <Object?>[];

  @override
  final _Server apiClient;

  @override
  final _StreamValley streamValley = _StreamValley();

  _Client(this.apiClient);

  @override
  late final ServerCapabilities identityProviders =
      ServerCapabilities(this, apiClient);

  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle,
          String messageBody = '',
          bool showDetails = true}) async =>
      errors.add(e);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

void main() {
  late _Server server;
  late _Client client;
  late PerApplicationFeaturesBloc bloc;
  final tables = <CollectedFeatureTableData>[];

  setUp(() {
    TestWidgetsFlutterBinding.ensureInitialized();
    SharedPreferences.setMockInitialValues({});
    server = _Server();
    client = _Client(server);
    bloc = PerApplicationFeaturesBloc(client);
    tables.clear();
    bloc.appFeatureValuesStream.listen((t) {
      if (t != null) tables.add(t);
    });
  });

  tearDown(() {
    expect(client.errors, isEmpty);
    bloc.dispose();
  });

  /// the page showing the application, with nothing left to load
  Future<void> open(String appId) async {
    client.streamValley.appId.add(appId);
    await pumpEventQueue();
    expect(tables.last.applicationFeatureValues.applicationId, appId);
    server.requests.clear();
  }

  test('a refresh loads the table once, keeping the search and filters',
      () async {
    server.featureCounts[_pastry] = 30;
    await open(_pastry);
    await bloc.getApplicationFeatureValuesData(
        _pastry, 'char-siu', [FeatureValueType.STRING], 10, 2,
        featureFilterIds: ['filter-orm']);
    server.requests.clear();
    server.environmentNames[_pastry]!.add('juad');

    await bloc.refresh();
    await pumpEventQueue();

    final load = server.of(_Server.features).single;
    expect(load.param('filter'), ['char-siu']);
    expect(load.param('featureTypes'), ['STRING']);
    expect(load.param('featureFilter'), ['filter-orm']);
    expect(load.param('max'), ['10']);
    expect(load.param('page'), ['2']);
    expect(bloc.selectedEnvironmentNamesByUser, ['isaan', 'kohn-kaen', 'juad']);
  });

  test(
      'a refresh of a page that is gone, as others deleted its features, shows the last page there is',
      () async {
    server.featureCounts[_pastry] = 30;
    await open(_pastry);
    await bloc.getApplicationFeatureValuesData(
        _pastry, 'char-siu', [FeatureValueType.STRING], 10, 2,
        featureFilterIds: ['filter-orm']);
    await pumpEventQueue();
    server.requests.clear();
    tables.clear();
    server.featureCounts[_pastry] = 11;

    await bloc.refresh();
    await pumpEventQueue();

    final [gone, last] = server.of(_Server.features);
    expect(gone.param('page'), ['2']);
    expect(last.param('page'), ['1']);
    expect(last.param('filter'), ['char-siu']);
    expect(last.param('featureTypes'), ['STRING']);
    expect(last.param('featureFilter'), ['filter-orm']);
    expect(last.param('max'), ['10']);
    expect(bloc.currentPageIndex, 1);
    expect(tables, hasLength(1), reason: 'the empty page is never shown');
  });

  test('a refresh when every feature is gone goes back to the first page',
      () async {
    server.featureCounts[_pastry] = 30;
    await open(_pastry);
    await bloc.getApplicationFeatureValuesData(_pastry, '', [], 10, 2);
    server.featureCounts[_pastry] = 0;

    await bloc.refresh();
    await pumpEventQueue();

    expect(bloc.currentPageIndex, 0);
    expect(tables.last.applicationFeatureValues.maxFeatures, 0);
  });

  test(
      'switching application while a refresh loads which environments are shown loads the new application\'s features',
      () async {
    await open(_pastry);
    server.held.add(_Server.shown);
    final refreshed = bloc.refresh();
    await pumpEventQueue();

    client.streamValley.appId.add(_chago);
    await pumpEventQueue();
    final [pastry, chago] = server.of(_Server.shown);
    expect(chago.appId, _chago);

    chago.answer(server.shownIn(_chago));
    await pumpEventQueue();
    pastry.answer(server.shownIn(_pastry));
    await refreshed;
    await pumpEventQueue();

    expect(tables.last.applicationFeatureValues.applicationId, _chago);
    expect(bloc.selectedEnvironmentNamesByUser, ['tofu']);
  });

  test(
      'the environments a refresh loaded for the application left behind don\'t replace those of the one now showing',
      () async {
    await open(_pastry);
    server.held.addAll([_Server.environments, _Server.shown]);
    final refreshed = bloc.refresh();
    await pumpEventQueue();

    client.streamValley.appId.add(_chago);
    await pumpEventQueue();
    final [pastry, chago] = server.of(_Server.environments);
    chago.answer(server.environmentsOf(_chago));
    await pumpEventQueue();
    pastry.answer(server.environmentsOf(_pastry));
    await pumpEventQueue();
    for (final request in server.of(_Server.shown)) {
      request.answer(server.shownIn(request.appId));
    }
    await refreshed;
    await pumpEventQueue();

    expect(bloc.selectedEnvironmentNamesByUser, ['tofu']);
    expect(tables.last.applicationFeatureValues.applicationId, _chago);
    expect(tables.last.availableEnvironments.map((e) => e.name), ['tofu']);
  });

  test(
      'features a refresh loaded for the application left behind aren\'t shown, nor its page and rows per page kept',
      () async {
    await open(_pastry);
    await bloc.getApplicationFeatureValuesData(_pastry, '', [], 20, 3);
    server.held.addAll([_Server.features, _Server.environments]);
    server.requests.clear();
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    server.of(_Server.environments).single.answer(server.environmentsOf(_pastry));
    await pumpEventQueue();

    client.streamValley.appId.add(_chago);
    await pumpEventQueue();
    tables.clear();
    server.of(_Server.features).single.answer(server.featuresOf(_pastry));
    await refreshed;
    await pumpEventQueue();

    expect(tables, isEmpty);
    expect(bloc.currentRowsPerPage, 5);
    expect(bloc.currentPageIndex, 0);

    server.of(_Server.environments).last.answer(server.environmentsOf(_chago));
    await pumpEventQueue();
    server.of(_Server.features).last.answer(server.featuresOf(_chago));
    await pumpEventQueue();
    expect(tables.single.applicationFeatureValues.applicationId, _chago);
  });

  test(
      'environments chosen while a refresh runs are the ones shown, not those the refresh read before they were saved',
      () async {
    await open(_pastry);
    server.held.add(_Server.shown);
    final refreshed = bloc.refresh();
    await pumpEventQueue();

    await bloc.updateShownEnvironments(['isaan']);
    await pumpEventQueue();
    // read before the save
    server.of(_Server.shown).single.answer(server.shownIn(_pastry));
    await refreshed;
    await pumpEventQueue();

    expect(bloc.selectedEnvironmentNamesByUser, ['isaan']);
    expect(server.of(_Server.features).last.param('environmentIds'),
        ['$_pastry-isaan']);
  });

  test(
      'environments whose save finishes after the refresh has read the old ones are the ones shown',
      () async {
    await open(_pastry);
    server.held.addAll([_Server.save, _Server.features]);
    final saved = bloc.updateShownEnvironments(['isaan']);
    final refreshed = bloc.refresh();
    await pumpEventQueue();

    // the refresh is loading the features of the old ones
    final old = server.of(_Server.features).single;
    expect(old.param('environmentIds'), isEmpty);
    server.of(_Server.save).single.answer(
        HiddenEnvironments(environmentIds: ['$_pastry-isaan']).toJson());
    await saved;
    await pumpEventQueue();
    final chosen = server.of(_Server.features).last;
    expect(chosen.param('environmentIds'), ['$_pastry-isaan']);

    tables.clear();
    chosen.answer(server.featuresOf(_pastry, 1));
    await pumpEventQueue();
    old.answer(server.featuresOf(_pastry, 2));
    await refreshed;
    await pumpEventQueue();

    expect(tables.single.applicationFeatureValues.maxFeatures, 1);
    expect(bloc.selectedEnvironmentNamesByUser, ['isaan']);
  });

  test('a filter chosen while a refresh loads the features isn\'t undone by it',
      () async {
    await open(_pastry);
    server.held.add(_Server.features);
    final refreshed = bloc.refresh();
    await pumpEventQueue();

    final filtered = bloc.getApplicationFeatureValuesData(
        _pastry, 'char-siu', [FeatureValueType.STRING], 5, 0);
    await pumpEventQueue();
    final [unfilteredLoad, filteredLoad] = server.of(_Server.features);
    tables.clear();
    filteredLoad.answer(server.featuresOf(_pastry, 1));
    await filtered;
    unfilteredLoad.answer(server.featuresOf(_pastry, 2));
    await refreshed;
    await pumpEventQueue();

    expect(tables.single.applicationFeatureValues.maxFeatures, 1);
    expect(bloc.totalFeatures, 1);
    expect(bloc.selectedFeatureTypesByUser, [FeatureValueType.STRING]);
    expect(bloc.searchFieldTerm, 'char-siu');
  });

  test(
      'a filter chosen while a refresh loads the environments is the one it loads the features with',
      () async {
    await open(_pastry);
    server.held.addAll([_Server.environments, _Server.features]);
    final refreshed = bloc.refresh();
    await pumpEventQueue();

    unawaited(bloc.getApplicationFeatureValuesData(
        _pastry, 'char-siu', [FeatureValueType.STRING], 5, 0));
    await pumpEventQueue();
    server.of(_Server.environments).single.answer(server.environmentsOf(_pastry));
    await pumpEventQueue();

    final loads = server.of(_Server.features);
    expect(loads, hasLength(2));
    expect(loads.last.param('filter'), ['char-siu']);
    expect(loads.last.param('featureTypes'), ['STRING']);
    for (final load in loads) {
      load.answer(server.featuresOf(_pastry));
    }
    await refreshed;
    expect(bloc.selectedFeatureTypesByUser, [FeatureValueType.STRING]);
  });

  test('choosing environments keeps the feature filter, also while a refresh runs',
      () async {
    await open(_pastry);
    await bloc.getApplicationFeatureValuesData(_pastry, '', [], 5, 0,
        featureFilterIds: ['filter-orm']);
    await bloc.updateShownEnvironments(['isaan']);
    await pumpEventQueue();
    expect(server.of(_Server.features).last.param('featureFilter'),
        ['filter-orm']);

    server.held.add(_Server.shown);
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    await bloc.updateShownEnvironments(['kohn-kaen']);
    await pumpEventQueue();
    server.of(_Server.shown).single.answer(server.shownIn(_pastry));
    await refreshed;

    expect(server.of(_Server.features).last.param('featureFilter'),
        ['filter-orm']);
    expect(bloc.selectedFeatureFilterIdsByUser, ['filter-orm']);
  });

  test('switching application clears the feature filter', () async {
    await open(_pastry);
    await bloc.getApplicationFeatureValuesData(_pastry, '', [], 5, 0,
        featureFilterIds: ['filter-orm']);

    client.streamValley.appId.add(_chago);
    await pumpEventQueue();

    final load = server.of(_Server.features).last;
    expect(load.appId, _chago);
    expect(load.param('featureFilter'), isEmpty);
    expect(bloc.selectedFeatureFilterIdsByUser, isEmpty);
  });

  test(
      'a refresh doesn\'t carry on when its application is left and come back to',
      () async {
    await open(_pastry);
    server.held.add(_Server.environments);
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    server.held.clear();
    final old = server.of(_Server.environments).single;
    final oldEnvironments = server.environmentsOf(_pastry);

    client.streamValley.appId.add(_chago);
    await pumpEventQueue();
    server.environmentNames[_pastry]!.add('juad');
    client.streamValley.appId.add(_pastry);
    await pumpEventQueue();
    final loads = server.of(_Server.features).length;

    old.answer(oldEnvironments);
    await refreshed;
    await pumpEventQueue();

    expect(bloc.selectedEnvironmentNamesByUser, ['isaan', 'kohn-kaen', 'juad']);
    expect(tables.last.availableEnvironments.map((e) => e.name),
        ['isaan', 'kohn-kaen', 'juad']);
    expect(server.of(_Server.features), hasLength(loads));
  });

  test('a refresh that fails after its application is left shows no error',
      () async {
    await open(_pastry);
    server.held.add(_Server.shown);
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    server.held.clear();

    client.streamValley.appId.add(_chago);
    await pumpEventQueue();
    server.of(_Server.shown).first.fail();
    await refreshed;

    expect(client.errors, isEmpty);
    expect(tables.last.applicationFeatureValues.applicationId, _chago);
  });

  test('a refresh that fails for the application showing shows the error',
      () async {
    await open(_pastry);
    server.held.add(_Server.shown);
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    server.of(_Server.shown).single.fail();
    await refreshed;

    expect(client.errors.single, isA<ApiException>());
    client.errors.clear();
  });

  test('the table shown keeps its environments until a refresh has loaded it',
      () async {
    await open(_pastry);
    server.environmentNames[_pastry]!.add('juad');
    server.held.add(_Server.features);
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    expect(tables.last.availableEnvironments.map((e) => e.name),
        ['isaan', 'kohn-kaen']);

    server.of(_Server.features).single.answer(server.featuresOf(_pastry));
    await refreshed;
    await pumpEventQueue();
    expect(tables.last.availableEnvironments.map((e) => e.name),
        ['isaan', 'kohn-kaen', 'juad']);
  });

  test('a load still running when its application is picked again isn\'t shown',
      () async {
    await open(_pastry);
    server.held.addAll([_Server.features, _Server.shown]);
    final filtered = bloc.getApplicationFeatureValuesData(
        _pastry, '', [], 5, 0,
        featureFilterIds: ['filter-orm']);
    await pumpEventQueue();
    final old = server.of(_Server.features).single;
    tables.clear();

    client.streamValley.appId.add(_pastry);
    await pumpEventQueue();
    old.answer(server.featuresOf(_pastry, 1));
    await filtered;
    await pumpEventQueue();
    expect(bloc.selectedFeatureFilterIdsByUser, isEmpty);
    expect(tables, isEmpty);

    server.of(_Server.shown).single.answer(server.shownIn(_pastry));
    await pumpEventQueue();
    final load = server.of(_Server.features).last;
    expect(load.param('featureFilter'), isEmpty);
    load.answer(server.featuresOf(_pastry, 2));
    await pumpEventQueue();
    expect(tables.single.applicationFeatureValues.maxFeatures, 2);
  });

  test(
      'environments chosen by the names on the page are saved when a refresh finds one renamed and another deleted',
      () async {
    server.environmentNames[_pastry]!.add('juad');
    await open(_pastry);
    server.held.add(_Server.shown);
    server.environmentNames[_pastry] = ['fiona', 'kohn-kaen'];
    server.firstNames['fiona'] = 'isaan';
    final refreshed = bloc.refresh();
    await pumpEventQueue();

    await bloc.updateShownEnvironments(['isaan', 'juad']);
    server.of(_Server.shown).single.answer(server.shownIn(_pastry));
    await refreshed;
    await pumpEventQueue();

    expect(server.of(_Server.features).last.param('environmentIds'),
        ['$_pastry-isaan']);
    expect(bloc.selectedEnvironmentNamesByUser, ['fiona']);
  });

  test(
      'environments chosen on the table of the application being left aren\'t saved for the new one',
      () async {
    await open(_pastry);
    server.held.add(_Server.environments);
    client.streamValley.appId.add(_chago);
    await pumpEventQueue();

    await bloc.updateShownEnvironments(['isaan']);
    expect(server.of(_Server.save), isEmpty);

    server.of(_Server.environments).single.answer(server.environmentsOf(_chago));
    await pumpEventQueue();
    expect(bloc.selectedEnvironmentNamesByUser, ['tofu']);
  });

  test('environments asked for before a refresh\'s don\'t replace them',
      () async {
    await open(_pastry);
    server.held.add(_Server.environments);
    client.streamValley.appId.add(_pastry); // picked again
    await pumpEventQueue();
    final old = server.of(_Server.environments).single;
    final oldEnvironments = server.environmentsOf(_pastry);

    server.held.clear();
    server.environmentNames[_pastry]!.add('juad');
    await bloc.refresh();
    old.answer(oldEnvironments);
    await pumpEventQueue();

    expect(tables.last.availableEnvironments.map((e) => e.name),
        ['isaan', 'kohn-kaen', 'juad']);
    expect(bloc.selectedEnvironmentNamesByUser, ['isaan', 'kohn-kaen', 'juad']);
  });

  test(
      'environments that arrive while a refresh waits for newer ones are shown until those come',
      () async {
    await open(_pastry);
    server.held.add(_Server.environments);
    client.streamValley.appId.add(_chago);
    await pumpEventQueue();
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    final [picked, refresh] = server.of(_Server.environments);

    picked.answer(server.environmentsOf(_chago));
    await pumpEventQueue();
    expect(tables.last.availableEnvironments.map((e) => e.name), ['tofu']);

    server.environmentNames[_chago]!.add('uni');
    refresh.answer(server.environmentsOf(_chago));
    await refreshed;
    await pumpEventQueue();
    expect(
        tables.last.availableEnvironments.map((e) => e.name), ['tofu', 'uni']);
  });

  test(
      'an application picked while another refreshes can be refreshed itself, until its own refresh ends',
      () async {
    await open(_pastry);
    server.held.add(_Server.features);
    final pastry = bloc.refresh();
    await pumpEventQueue();
    expect(bloc.refreshing, isTrue);
    server.held.clear();

    client.streamValley.appId.add(_chago);
    await pumpEventQueue();
    expect(bloc.refreshing, isFalse);

    server.requests.removeWhere((r) => r.appId == _chago);
    server.held.add(_Server.features);
    final chago = bloc.refresh();
    await pumpEventQueue();
    final [left, showing] = server.of(_Server.features);
    expect(showing.appId, _chago);

    left.answer(server.featuresOf(_pastry));
    await pastry;
    expect(bloc.refreshing, isTrue);

    showing.answer(server.featuresOf(_chago));
    await chago;
    expect(bloc.refreshing, isFalse);
  });

  test(
      'a refresh whose table load fails after a newer one was shown shows no error',
      () async {
    await open(_pastry);
    server.held.add(_Server.features);
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    server.held.clear();

    await bloc.getApplicationFeatureValuesData(_pastry, 'fiona', [], 5, 0);
    server.of(_Server.features).first.fail();
    await refreshed;

    expect(client.errors, isEmpty);
    expect(bloc.searchFieldTerm, 'fiona');
  });

  for (final kind in [_Server.environments, _Server.shown, _Server.features]) {
    test('leaving the page while a refresh loads the $kind shows no error',
        () async {
      await open(_pastry);
      server.held.add(kind);
      final refreshed = bloc.refresh();
      await pumpEventQueue();
      server.held.clear();

      bloc.dispose();
      server.of(kind).single.answer(switch (kind) {
        _Server.environments => server.environmentsOf(_pastry),
        _Server.shown => server.shownIn(_pastry),
        _ => server.featuresOf(_pastry),
      });
      await refreshed;

      expect(client.errors, isEmpty);
    });
  }

  test('leaving the page while a refresh is failing shows no error', () async {
    await open(_pastry);
    server.held.add(_Server.features);
    final refreshed = bloc.refresh();
    await pumpEventQueue();

    bloc.dispose();
    server.of(_Server.features).single.fail();
    await refreshed;

    expect(client.errors, isEmpty);
  });

  test('leaving the page while a filter loads the table is no error', () async {
    await open(_pastry);
    server.held.add(_Server.features);
    final filtered =
        bloc.getApplicationFeatureValuesData(_pastry, 'abu', [], 5, 0);
    await pumpEventQueue();

    bloc.dispose();
    server.of(_Server.features).single.answer(server.featuresOf(_pastry));
    await filtered;
  });

  test('shared strategies of a load that isn\'t shown don\'t replace newer ones',
      () async {
    const portfolio = 'portfolio-kwong';
    bloc.portfolioId = portfolio;
    await open(_pastry);
    server.held.add(_Server.strategies);
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    final old = server.of(_Server.strategies);
    expect(old.map((r) => r.appId), [_pastry, portfolio]);
    server.held.clear();

    server.strategyNames.addAll({_pastry: 'abu', portfolio: 'fwend'});
    await bloc.updateApplicationFeatureValuesStream();
    server.strategyNames.addAll({_pastry: 'old abu', portfolio: 'old fwend'});
    old.first.answer(server.strategiesOf(_pastry));
    old.last.fail();
    await refreshed;

    expect(bloc.applicationStrategy('strategy-$_pastry')?.name, 'abu');
    expect(bloc.portfolioStrategy('strategy-$portfolio')?.name, 'fwend');
  });

  test(
      'environments chosen before the page has read which are shown aren\'t replaced by the old ones',
      () async {
    server.held.add(_Server.shown);
    client.streamValley.appId.add(_pastry);
    await pumpEventQueue();

    await bloc.updateShownEnvironments(['isaan']);
    await pumpEventQueue();
    // read before the save
    server.of(_Server.shown).single.answer(server.shownIn(_pastry));
    await pumpEventQueue();

    expect(bloc.selectedEnvironmentNamesByUser, ['isaan']);
    expect(server.of(_Server.features).last.param('environmentIds'),
        ['$_pastry-isaan']);
  });

  test(
      'a refresh keeps the environments it read when the page\'s own earlier read of them comes last',
      () async {
    server.held.add(_Server.shown);
    client.streamValley.appId.add(_pastry);
    await pumpEventQueue();
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    final [first, latest] = server.of(_Server.shown);
    final before = server.shownIn(_pastry);
    // chosen in another tab
    server.shownIds[_pastry] = ['$_pastry-kohn-kaen'];

    latest.answer(server.shownIn(_pastry));
    await refreshed;
    first.answer(before);
    await pumpEventQueue();

    expect(bloc.selectedEnvironmentNamesByUser, ['kohn-kaen']);
    expect(server.of(_Server.features).last.param('environmentIds'),
        ['$_pastry-kohn-kaen']);
  });

  test(
      'a refresh shows the environments it read when the page\'s own earlier read of them comes first',
      () async {
    server.held.add(_Server.shown);
    client.streamValley.appId.add(_pastry);
    await pumpEventQueue();
    final refreshed = bloc.refresh();
    await pumpEventQueue();
    final [first, latest] = server.of(_Server.shown);

    first.answer(server.shownIn(_pastry));
    await pumpEventQueue();
    server.shownIds[_pastry] = ['$_pastry-kohn-kaen'];
    latest.answer(server.shownIn(_pastry));
    await refreshed;
    await pumpEventQueue();

    expect(bloc.selectedEnvironmentNamesByUser, ['kohn-kaen']);
    expect(server.of(_Server.features).last.param('environmentIds'),
        ['$_pastry-kohn-kaen']);
  });

  test('leaving the page while the portfolio\'s applications load is no error',
      () async {
    await open(_pastry);
    server.held.add(_Server.strategies);
    final loaded = bloc.addApplicationsToStream('portfolio-kwong');
    await pumpEventQueue();

    bloc.dispose();
    // the application that was showing is no longer one of them
    server.requests.last.answer([]);

    await expectLater(loaded, completes);
  });

  testWidgets(
      'an application with no environments has the refresh button, which shows the table once one is created elsewhere',
      (tester) async {
    tester.view.physicalSize = const Size(2800, 1400);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    server.environmentNames[_pastry] = [];

    // the bloc and the shared preferences complete outside the test's clock
    Future<void> settle() async {
      for (var i = 0; i < 5; i++) {
        await tester.runAsync(pumpEventQueue);
        await tester.pump();
      }
    }

    await tester.pumpWidget(MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
        body: BlocProvider<FeatureFilterBloc>(
          creator: (_, _) => FeatureFilterBloc(client),
          child: BlocProvider<PerApplicationFeaturesBloc>(
            creator: (_, _) => bloc,
            autoDispose: false,
            child: FeaturesDataTable(bloc: bloc),
          ),
        ),
      ),
    ));
    client.streamValley.appId.add(_pastry);
    await settle();
    final l10n = await AppLocalizations.delegate.load(const Locale('en'));
    expect(find.text(l10n.noEnvironmentsForApp), findsOneWidget);

    server.environmentNames[_pastry] = ['isaan'];
    await tester.tap(find.byTooltip(l10n.refresh));
    await settle();

    expect(find.text(l10n.noEnvironmentsForApp), findsNothing);
    expect(find.text(l10n.noFeaturesToDisplay), findsOneWidget);
    expect(find.byTooltip(l10n.refresh), findsOneWidget);
  });
}
