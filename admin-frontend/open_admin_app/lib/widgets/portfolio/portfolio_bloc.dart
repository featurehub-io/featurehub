import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

enum PortfolioState { list, create, edit }

class PortfolioBloc implements Bloc {
  /// what to find at first, from the page's address
  final String? search;
  final ManagementRepositoryClientBloc mrClient;
  late PortfolioServiceApi _portfolioServiceApi;

  late StreamSubscription<String?>? _globalRefresherSubscriber;

  Stream<List<Portfolio>> get portfolioSearch =>
      _portfolioSearchResultSource.stream;
  final _portfolioSearchResultSource = BehaviorSubject<List<Portfolio>>();

  PortfolioBloc(this.search, this.mrClient) {
    _globalRefresherSubscriber = mrClient.streamValley.globalRefresherStream.listen((event) {
      // if they no longer have the right permissions, ignore this trigger
      // print("admin? ${mrClient.userIsSuperAdmin}");
      if (mrClient.userIsSuperAdmin) {
        _portfolioServiceApi = PortfolioServiceApi(mrClient.apiClient);
        refresh();
      }
    });

    _portfolioServiceApi = PortfolioServiceApi(mrClient.apiClient);
    refresh();
  }

  int _reads = 0;

  /// Reads the portfolios again, with how many applications and groups are in each, but not which. All of the portfolios
  /// come at once, so the page finds the ones that match what is typed itself.
  Future<void> refresh() async {
    final read = ++_reads;
    try {
      final found =
          await _portfolioServiceApi.findPortfolios(order: SortOrder.ASC, includeCounts: true);
      // a later read has what this one has, and maybe more
      if (read == _reads && !_portfolioSearchResultSource.isClosed) _portfolioSearchResultSource.add(found);
    } catch (e, s) {
      if (read != _reads || _portfolioSearchResultSource.isClosed) return;
      // what was read before is still right to show
      if (_portfolioSearchResultSource.hasValue) {
        await mrClient.dialogError(e, s);
      } else {
        _portfolioSearchResultSource.addError(e, s);
      }
    }
  }

  Future deletePortfolio(
      String portfolioId, bool includeGroups, bool includeApplications) async {
    final success = await mrClient.portfolioServiceApi.deletePortfolio(
        portfolioId,
        includeGroups: includeGroups,
        includeApplications: includeApplications);

    if (success) {
      // let this happen async
      mrClient.refreshPortfolios();
    }

    return success;
  }

  Future createPortfolio(String name, String desc) {
    return _portfolioServiceApi.createPortfolio(CreatePortfolio(name: name, description: desc));
  }

  Future updatePortfolio(Portfolio portfolio, String name, String desc) {
    // a copy, as the one given is in the list on the page, and the server may refuse the change
    return _portfolioServiceApi.updatePortfolioOnOrganisation(portfolio.copyWith(name: name, description: desc));
  }

  void savePortfolio(String portfolioName) async {
    await _portfolioServiceApi
        .createPortfolio(CreatePortfolio(name: portfolioName, description: portfolioName));
  }

  @override
  void dispose() {
    _globalRefresherSubscriber?.cancel();
    _globalRefresherSubscriber = null;
    _portfolioSearchResultSource.close();
  }

  Future refreshPortfolios() async {
    await mrClient.refreshPortfolios();
  }

  void refreshSystemCache() {
    CacheServiceApi(mrClient.apiClient).cacheRefresh(CacheRefreshRequest(allTheThings: true));
  }
}
