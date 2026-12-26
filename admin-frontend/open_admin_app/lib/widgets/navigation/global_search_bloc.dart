import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

/// What the search panel shows.
class GlobalSearchState {
  final String query;

  /// true: every portfolio the person can see; false: only the current one
  final bool everywhere;

  /// a request for [query] is on its way
  final bool loading;

  /// the server's answer for [query], or null before there is one (or when the query is too short)
  final SearchResults? results;
  final bool failed;

  const GlobalSearchState(
      {this.query = '',
      this.everywhere = false,
      this.loading = false,
      this.results,
      this.failed = false});

  bool get searchable => query.trim().length >= GlobalSearchBloc.minQuery;
}

/// Asks the server's search as the person types: it waits for a pause in the typing, and an answer to an older query
/// that arrives after a newer one was sent is dropped, so what shows is always for what is in the box.
class GlobalSearchBloc extends Bloc {
  static const minQuery = 2;
  static const maxQuery = 100;
  static const perKind = 5;

  final ManagementRepositoryClientBloc mrClient;
  final SearchServiceApi _api;
  final Duration debounce;
  final _state = BehaviorSubject<GlobalSearchState>.seeded(const GlobalSearchState());
  Timer? _timer;
  int _generation = 0;

  GlobalSearchBloc(this.mrClient,
      {SearchServiceApi? api,
      this.debounce = const Duration(milliseconds: 250),
      bool everywhere = false})
      : _api = api ?? SearchServiceApi(mrClient.apiClient) {
    // with no current portfolio there is nothing to narrow the search to
    _state.add(GlobalSearchState(everywhere: everywhere || mrClient.currentPid == null));
  }

  Stream<GlobalSearchState> get state => _state.stream;
  GlobalSearchState get current => _state.value;

  void setQuery(String query) {
    if (query == current.query) return;
    _schedule(query, current.everywhere);
  }

  void setEverywhere(bool everywhere) {
    if (everywhere == current.everywhere) return;
    _schedule(current.query, everywhere);
  }

  void _schedule(String query, bool everywhere) {
    _timer?.cancel();
    final generation = ++_generation;
    final text = query.trim();
    if (text.length < minQuery) {
      _state.add(GlobalSearchState(query: query, everywhere: everywhere));
      return;
    }
    _state.add(GlobalSearchState(
        query: query,
        everywhere: everywhere,
        loading: true,
        // the last answer stays until the next arrives, so the list doesn't flash empty between key presses
        results: current.results));
    _timer = Timer(debounce, () => _run(generation, query, everywhere));
  }

  Future<void> _run(int generation, String query, bool everywhere) async {
    final text = query.trim();
    final shortened = text.length > maxQuery ? text.substring(0, maxQuery) : text;
    try {
      final results = await _api.search(shortened,
          portfolioId: everywhere ? null : mrClient.currentPid, max: perKind);
      if (generation != _generation || _state.isClosed) return;
      _state.add(GlobalSearchState(
          query: query, everywhere: everywhere, results: results));
    } catch (e) {
      if (generation != _generation || _state.isClosed) return;
      _state.add(GlobalSearchState(
          query: query, everywhere: everywhere, failed: true));
    }
  }

  /// Makes [portfolioId] the current portfolio and [applicationId] its current application, then opens [route]. The
  /// application is set once the portfolio switch has taken effect, as switching portfolio clears it.
  Future<void> open(
      {required String portfolioId,
      String? applicationId,
      required String route,
      Map<String, List<String>> params = const {}}) async {
    await switchTo(mrClient, portfolioId, applicationId);
    ManagementRepositoryClientBloc.router.navigateTo(route, params: params);
  }

  @override
  void dispose() {
    _timer?.cancel();
    _state.close();
  }
}

/// Switches to [portfolioId] (waiting, a short while at most, for the switch to take effect) and then to
/// [applicationId] in it.
Future<void> switchTo(ManagementRepositoryClientBloc mrClient,
    String portfolioId, String? applicationId,
    {Duration wait = const Duration(seconds: 3),
    Stream<String?>? portfolioIds}) async {
  if (mrClient.currentPid != portfolioId) {
    final switched = (portfolioIds ?? mrClient.streamValley.currentPortfolioIdStream)
        .firstWhere((p) => p == portfolioId)
        .timeout(wait, onTimeout: () => portfolioId);
    mrClient.setCurrentPid(portfolioId);
    mrClient.setCurrentAid(null);
    await switched;
  }
  if (applicationId != null) mrClient.setCurrentAid(applicationId);
}
