import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

enum PortfolioState { list, create, edit }

class PortfolioBloc implements Bloc {
  String? search;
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
        triggerSearch(search);
      }
    });

    _portfolioServiceApi = PortfolioServiceApi(mrClient.apiClient);
    triggerSearch(search);
  }

  void triggerSearch(String? s) async {
    // this should also change the url

    // debounce the search (i.e. if they are still typing, wait)
    final newSearch = s;
    search = s;

    Timer(const Duration(milliseconds: 300), () {
      if (newSearch == search) {
        // hasn't changed
        _requestSearch(); // don't need to await it, async is fine
      }
    });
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

  // this really runs the search after we have debounced it
  void _requestSearch() async {
    if (search != null && search!.length > 1) {
      // wait for global error handling to wrap this in try/catch
      var data = await _portfolioServiceApi.findPortfolios(
          order: SortOrder.ASC, filter: search, includeGroups: true);

      // publish it out...
      _portfolioSearchResultSource.add(data);
    } else if (search == null || search!.isEmpty) {
      // this should paginate one presumes
      var data = await _portfolioServiceApi.findPortfolios(
          order: SortOrder.ASC, includeGroups: true);

      // publish it out...
      _portfolioSearchResultSource.add(data);
    }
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
