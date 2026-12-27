import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:logging/logging.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/mr_client_aware.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_draft.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

final _log = Logger('copy-strategies');

/// How copying to one environment went. Each is copied to completely, or not at all.
class CopyOutcome {
  final CopyReview review;

  /// whether features were unlocked for the copy, so are locked again
  final bool relocked;

  /// null if it wasn't copied to
  final CopiedStrategies? copied;

  /// why the server wouldn't, if it said
  final List<CopyStrategiesRefusalReason> reasons;

  /// what went wrong otherwise
  final Object? error;

  const CopyOutcome(
    this.review, {
    this.relocked = false,
    this.copied,
    this.reasons = const [],
    this.error,
  });

  bool get failed => copied == null && (reasons.isNotEmpty || error != null);

  /// Whether it could have been copied to all the same: only an answer that refuses it says that nothing was.
  bool get uncertain =>
      failed &&
      switch (error) {
        ApiException(:final code) => code < 400 || code >= 500,
        _ => true,
      };

  /// everything chosen was left out of it
  bool get nothing => copied == null && !failed;
}

/// What is shown.
class CopyPage {
  final CopyDraft draft;
  final CopyStep step;
  final bool copying;

  /// null until something has been copied, or has failed to be
  final List<CopyOutcome>? outcomes;

  const CopyPage(
    this.draft, {
    this.step = CopyStep.choose,
    this.copying = false,
    this.outcomes,
  });
}

/// Copying strategies between the environments of the current application.
class CopyStrategiesBloc implements Bloc, ManagementRepositoryAwareBloc {
  @override
  final ManagementRepositoryClientBloc mrClient;
  final CopyStrategiesServiceApi _api;
  final FeatureServiceApi _features;
  final FeatureGroupServiceApi _groups;
  final ApplicationRolloutStrategyServiceApi _applicationStrategies;
  final PortfolioRolloutStrategyServiceApi _portfolioStrategies;
  final FeatureFilterServiceApi _filters;
  final String Function(String name, String environment) nameOfCopy;

  /// null while it is being loaded, or there is no application
  final _page = BehaviorSubject<CopyPage?>.seeded(null);
  late final StreamSubscription<List<Environment>> _environmentsChanged;
  List<Environment> _environments = const [];
  int _loads = 0;

  /// every group there was when it was loaded, and those looked at more closely, by id
  List<FeatureGroupListGroup> _listed = const [];
  final _details = <String, FeatureGroup>{};

  CopyStrategiesBloc(
    this.mrClient, {
    required this.nameOfCopy,
    CopyStrategiesServiceApi? api,
    FeatureServiceApi? features,
    FeatureGroupServiceApi? groups,
    ApplicationRolloutStrategyServiceApi? applicationStrategies,
    PortfolioRolloutStrategyServiceApi? portfolioStrategies,
    FeatureFilterServiceApi? filters,
  }) : _api = api ?? CopyStrategiesServiceApi(mrClient.apiClient),
       _features = features ?? FeatureServiceApi(mrClient.apiClient),
       _groups = groups ?? FeatureGroupServiceApi(mrClient.apiClient),
       _applicationStrategies =
           applicationStrategies ??
           ApplicationRolloutStrategyServiceApi(mrClient.apiClient),
       _portfolioStrategies =
           portfolioStrategies ??
           PortfolioRolloutStrategyServiceApi(mrClient.apiClient),
       _filters = filters ?? FeatureFilterServiceApi(mrClient.apiClient) {
    final valley = mrClient.streamValley;
    valley.includeEnvironmentsInApplicationRequest = true;
    _environmentsChanged = valley.currentApplicationEnvironmentsStream.listen((
      environments,
    ) {
      // the same ones can be sent again, which mustn't lose what has been chosen
      if (_loads > 0 && _same(environments, _environments)) return;
      _environments = environments;
      // what is being copied carries on, and how it went is still to be shown
      if (_page.valueOrNull?.copying == true) return;
      load();
    });
    valley.getCurrentApplicationEnvironments();
  }

  static bool _same(List<Environment> a, List<Environment> b) {
    List<Object?> shown(Environment e) => [
      e.applicationId,
      e.id,
      e.name,
      e.policy?.id,
      e.policy?.version,
    ];
    return const DeepCollectionEquality().equals(
      a.map(shown).toList(),
      b.map(shown).toList(),
    );
  }

  Stream<CopyPage?> get page => _page.stream;

  /// Whether another application has been chosen since what is shown was loaded, which waits while copying.
  bool get applicationChanged =>
      _draft != null &&
      _environments.firstOrNull?.applicationId != _draft!.data.applicationId;

  CopyDraft? get _draft => _page.valueOrNull?.draft;

  /// Starts again with the current application.
  Future<void> load() => _load((data) => CopyPage(_newDraft(data)));

  CopyDraft _newDraft(CopyData data, {CopyDraft? like}) {
    final draft = CopyDraft(
      data,
      nameOfCopy: nameOfCopy,
      from: like?.source?.id ?? _firstWithStrategies(data),
    );
    for (final t in like?.targets ?? const <CopyEnvironment>[]) {
      draft.copyTo(t.id, true);
    }
    return draft;
  }

  /// most have something to copy in only their first environment, so it is most likely to be copied from
  String? _firstWithStrategies(CopyData data) =>
      (data.environments.firstWhereOrNull(
                (e) =>
                    _listed.any(
                      (g) => g.hasStrategy && g.environmentId == e.id,
                    ) ||
                    data.features.any((f) => data.strategies(f, e).isNotEmpty),
              ) ??
              data.environments.firstOrNull)
          ?.id;

  Future<void> _load(CopyPage Function(CopyData data) then) async {
    // a slower answer about another application must not replace this one's
    final load = ++_loads;
    final applicationId = _environments.firstOrNull?.applicationId;
    _page.add(null);
    if (applicationId == null) {
      return _page.add(
        CopyPage(
          _newDraft(
            CopyData(applicationId: '', environments: [], features: []),
          ),
        ),
      );
    }
    try {
      final data = await _loadData(applicationId);
      if (load != _loads || _page.isClosed) return;
      final page = then(data);
      await _loadGroups(page.draft);
      if (load == _loads && !_page.isClosed) _page.add(page);
    } catch (e, s) {
      if (load == _loads && !_page.isClosed) _page.addError(e, s);
    }
  }

  Future<CopyData> _loadData(String applicationId) async {
    final portfolioId = mrClient.currentPid;
    final policies = {for (final e in _environments) e.id: e.policy};
    // the first to fail is what is said to be wrong
    final [
      values_,
      application_,
      portfolio_,
      listed_,
      filters_,
    ] = await Future.wait<Object>([
      _features.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(
        applicationId,
      ),
      _everyPage((page) async {
        final list = await _applicationStrategies.listApplicationStrategies(
          applicationId,
          includeArchived: true,
          max: 1000,
          page: page,
        );
        return (list.items.map((i) => i.strategy).toList(), list.max);
      }),
      portfolioId == null
          ? Future.value(const <PortfolioRolloutStrategy>[])
          : _everyPage((page) async {
              final list = await _portfolioStrategies.listPortfolioStrategies(
                portfolioId,
                includeArchived: true,
                max: 1000,
                page: page,
              );
              return (list.items.map((i) => i.strategy).toList(), list.max);
            }),
      _listGroups(applicationId),
      _loadFilters(portfolioId, applicationId),
    ]);
    final values = values_ as ApplicationFeatureValues;
    final application = application_ as List<ApplicationRolloutStrategy>;
    final portfolio = portfolio_ as List<PortfolioRolloutStrategy>;
    final listed = listed_ as List<FeatureGroupListGroup>;
    final filters = filters_ as List<(String, Set<String>)>;
    _listed = listed;
    _details.clear();
    return CopyData(
      applicationId: applicationId,
      environments: [
        for (final e in values.environments)
          if (e.roles.isNotEmpty)
            CopyEnvironment(
              id: e.environmentId,
              name: e.environmentName,
              policy: policies[e.environmentId],
              roles: e.roles,
              values: e.features,
            ),
      ],
      features: values.features
          .where((f) => f.id != null && f.whenArchived == null)
          .sortedBy((f) => f.name.toLowerCase()),
      applicationStrategies: {for (final s in application) s.id: s},
      portfolioStrategies: {for (final s in portfolio) s.id: s},
      groups: const [],
      groupNames: {
        for (final MapEntry(:key, :value)
            in listed.groupListsBy((g) => g.environmentId).entries)
          key: {for (final g in value) g.name},
      },
      filters: filters,
    );
  }

  /// All there are of something that is given a page at a time, with how many there are in all.
  static Future<List<T>> _everyPage<T>(
    Future<(List<T>, int)> Function(int page) load,
  ) async {
    final found = <T>[];
    for (var page = 0; ; page++) {
      final (items, total) = await load(page);
      found.addAll(items);
      if (items.isEmpty || found.length >= total) return found;
    }
  }

  Future<List<FeatureGroupListGroup>> _listGroups(String applicationId) =>
      _everyPage((page) async {
        // the server gives at most 100 at a time
        final groups = await _groups.listFeatureGroups(
          applicationId,
          max: 100,
          page: page,
        );
        return (groups.featureGroups, groups.count);
      });

  /// Filters only narrow what is shown, so it goes on without them if they can't be loaded.
  Future<List<(String, Set<String>)>> _loadFilters(
    String? portfolioId,
    String applicationId,
  ) async {
    if (portfolioId == null) return const [];
    try {
      final found = await _everyPage((page) async {
        final result = await _filters.findFeatureFilters(
          portfolioId,
          max: 100,
          page: page,
          includeDetails: true,
        );
        return (result.filters, result.pagination.total);
      });
      return [
        for (final f in found)
          if ({
                for (final a
                    in f.applications ??
                        const <SearchFeatureFilterApplication>[])
                  if (a.id == applicationId)
                    ...?a.features?.map((feature) => feature.id),
              }
              case final ids when ids.isNotEmpty)
            (f.name, ids),
      ];
    } catch (e, s) {
      _log.warning('unable to load the feature filters', e, s);
      return const [];
    }
  }

  /// What the strategies of the source's groups are, and of those elsewhere with the same names: the list only says
  /// whether they have one.
  Future<void> _loadGroups(CopyDraft draft) async {
    final source = draft.source?.id;
    final names = {
      for (final g in _listed)
        if (g.environmentId == source) g.name,
    };
    final wanted = _listed.where(
      (g) =>
          g.hasStrategy &&
          names.contains(g.name) &&
          !_details.containsKey(g.id),
    );
    final applicationId = draft.data.applicationId;
    for (final g in await Future.wait([
      for (final g in wanted) _groups.getFeatureGroup(applicationId, g.id),
    ])) {
      _details[g.id] = g;
    }
    draft.groupsAre([
      for (final g in _listed)
        if (_details[g.id] case final d? when d.strategies?.isNotEmpty == true)
          d,
    ]);
  }

  void _show({
    CopyDraft? draft,
    CopyStep? step,
    bool? copying,
    List<CopyOutcome>? outcomes,
  }) {
    final now = _page.valueOrNull;
    if (now == null || _page.isClosed) return;
    _page.add(
      CopyPage(
        draft ?? now.draft,
        step: step ?? now.step,
        copying: copying ?? now.copying,
        outcomes: outcomes ?? now.outcomes,
      ),
    );
  }

  /// Makes a change to what is being copied, and shows it.
  void change(void Function(CopyDraft draft) change) {
    final now = _page.valueOrNull;
    if (now == null || now.copying) return;
    change(now.draft);
    _show();
  }

  void goTo(CopyStep step) {
    final now = _page.valueOrNull;
    if (now == null || now.copying) return;
    if (step != CopyStep.choose && !now.draft.canGoOn) return;
    _show(step: step);
  }

  Future<void> copyFrom(String environmentId) async {
    final now = _page.valueOrNull;
    if (now == null || now.copying) return;
    final load = ++_loads;
    now.draft.from(environmentId);
    _page.add(null);
    try {
      await _loadGroups(now.draft);
      if (load != _loads || _page.isClosed) return;
      _page.add(CopyPage(now.draft));
    } catch (e, s) {
      if (load == _loads && !_page.isClosed) _page.addError(e, s);
    }
  }

  /// Copies to each environment in turn. One that can't be copied to doesn't stop the others.
  Future<void> copy() async {
    final draft = _draft;
    if (draft == null || _page.value!.copying || !draft.canCopy) return;
    final load = _loads;
    _show(copying: true);
    final outcomes = <CopyOutcome>[];
    // decided before any is sent, so each has what was reviewed
    final wanted = [
      for (final t in draft.targets)
        (draft.review(t), draft.requestFor(t), draft.relocks(t)),
    ];
    for (final (review, request, relocked) in wanted) {
      outcomes.add(await _copyTo(review, request, relocked));
    }
    if (load == _loads) _show(copying: false, outcomes: outcomes);
  }

  Future<CopyOutcome> _copyTo(
    CopyReview review,
    CopyStrategies? request,
    bool relocked,
  ) async {
    if (request == null) return CopyOutcome(review);
    try {
      final copied = await _api.copyStrategies(review.environment.id, request);
      return CopyOutcome(review, copied: copied, relocked: relocked);
    } on ApiException catch (e, s) {
      _log.info('${review.environment.name} was not copied to', e, s);
      return CopyOutcome(review, reasons: _reasons(e), error: e);
    } catch (e, s) {
      _log.warning('${review.environment.name} was not copied to', e, s);
      return CopyOutcome(review, error: e);
    }
  }

  static List<CopyStrategiesRefusalReason> _reasons(ApiException e) {
    if (e.code != 400 && e.code != 409) return const [];
    try {
      return CopyStrategiesRefusal.fromJson(jsonDecode(e.message!)).reasons;
    } catch (_) {
      return const [];
    }
  }

  /// Goes back to the review with only the environments that weren't copied to, as they are now.
  Future<void> tryFailedAgain() {
    final now = _page.valueOrNull;
    final failed = {
      for (final o in now?.outcomes ?? const <CopyOutcome>[])
        if (o.failed) o.review.environment.id,
    };
    if (now == null || failed.isEmpty) return Future.value();
    if (applicationChanged) return load();
    return _load((data) {
      now.draft
        ..reloaded(data)
        ..onlyTo(failed);
      for (final o in now.outcomes!) {
        if (o.uncertain) now.draft.askAgain(o.review.environment.id);
      }
      return CopyPage(
        now.draft,
        step: now.draft.canGoOn ? CopyStep.review : CopyStep.choose,
      );
    });
  }

  /// Starts another with the same environments.
  Future<void> another() {
    if (applicationChanged) return load();
    final last = _draft;
    return _load((data) => CopyPage(_newDraft(data, like: last)));
  }

  @override
  void dispose() {
    _environmentsChanged.cancel();
    _page.close();
  }
}
