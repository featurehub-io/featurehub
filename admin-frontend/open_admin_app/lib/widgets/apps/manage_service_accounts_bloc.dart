import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

class ManageServiceAccountsBloc implements Bloc {
  String? portfolioId;
  final ManagementRepositoryClientBloc mrClient;
  late ServiceAccountServiceApi _serviceAccountServiceApi;

  final _applicationsSubject = BehaviorSubject<Portfolio>();
  Stream<Portfolio> get applicationsList => _applicationsSubject.stream;
  Stream<List<ServiceAccount>> get serviceAccountsList =>
      _serviceAccountSearchResultSource.stream;
  final _serviceAccountSearchResultSource =
      BehaviorSubject<List<ServiceAccount>>();
  late StreamSubscription<String?> _currentPidSubscription;

  ManageServiceAccountsBloc(this.portfolioId, this.mrClient) {
    _serviceAccountServiceApi = ServiceAccountServiceApi(mrClient.apiClient);
    // lets get this party started
    _currentPidSubscription = mrClient.streamValley.currentPortfolioIdStream
        .listen(addServiceAccountsToStream);
  }

  Future<void> addServiceAccountsToStream(String? portfolio) async {
    _currentPidSubscription.pause();

    try {
      portfolioId = portfolio;
      if (portfolioId != null &&
          (mrClient.userIsCurrentPortfolioAdmin || mrClient.userIsSuperAdmin)) {
        try {
          final serviceAccounts = await _serviceAccountServiceApi
              .searchServiceAccountsInPortfolio(portfolioId!,
              includePermissions: true);

          if (!_serviceAccountSearchResultSource.isClosed) {
            _serviceAccountSearchResultSource.add(serviceAccounts);
          }
        } catch (e, s) {
          mrClient.dialogError(e, s);
        }

        // we need to fill up a list of applications down to environments
        // ignore: unawaited_futures
        mrClient.portfolioServiceApi
            .getPortfolio(portfolioId!,
            includeApplications: true, includeEnvironments: true)
            .then((portfolio) {
          portfolio.applications.sort((a1, a2) => a1.name.compareTo(a2.name));
          _applicationsSubject.add(portfolio);
        });
      }
    } finally {
      _currentPidSubscription.resume();
    }
  }

  /// Whether it was deleted. An error from the server is left to the caller.
  Future<bool> deleteServiceAccount(String sid) async {
    if (!await _serviceAccountServiceApi.deleteServiceAccount(sid)) return false;
    // it is gone even if the list can't be read again, and deleting it once more would be refused
    final left = _serviceAccountSearchResultSource.valueOrNull?.where((sa) => sa.id != sid).toList();
    if (left != null && !_serviceAccountSearchResultSource.isClosed) _serviceAccountSearchResultSource.add(left);
    try {
      await addServiceAccountsToStream(portfolioId);
      await mrClient.streamValley.getCurrentPortfolioServiceAccounts(force: true);
    } catch (e, s) {
      unawaited(mrClient.dialogError(e, s));
    }
    // its permissions went with it: the setup progress stepper may need to step back
    mrClient.streamValley.triggerRocket();
    return true;
  }

  Future<void> updateServiceAccount(ServiceAccount serviceAccount,
      String updatedServiceAccountName, String updatedDescription, {required List<String> featureFilterIds}) async {
    // a copy, as the one given is in the list on the page, and the server may refuse the change
    await _serviceAccountServiceApi.updateServiceAccountOnPortfolio(portfolioId!, serviceAccount.copyWith(
        name: updatedServiceAccountName, description: updatedDescription, featureFilters: featureFilterIds));
    // accepted, so the list has it even if reading it again fails
    serviceAccount.name = updatedServiceAccountName;
    serviceAccount.description = updatedDescription;
    serviceAccount.featureFilters = featureFilterIds;
    // let this happen async
    addServiceAccountsToStream(portfolioId);
  }

  Future<void> createServiceAccount(
      String serviceAccountName, String description, {List<String>? featureFilterIds}) async {
    if (portfolioId != null) {
      final serviceAccount =
          CreateServiceAccount(name: serviceAccountName, description: description, featureFilter: featureFilterIds);
      await _serviceAccountServiceApi
          .createServiceAccountInPortfolio(portfolioId!, serviceAccount)
          .then((onSuccess) {
        addServiceAccountsToStream(mrClient.getCurrentPid());
      });
      await mrClient.streamValley
          .getCurrentPortfolioServiceAccounts(force: true);
    }
  }

  Future<bool> resetApiKey(String id, ResetApiKeyType keyType) {
    return _serviceAccountServiceApi
        .resetApiKey(id, apiKeyType: keyType)
        .then((sa) {
      return true;
    })
        .catchError((e, s) {
      return false;
    });
  }

  @override
  void dispose() {
    _serviceAccountSearchResultSource.close();
    _currentPidSubscription.cancel();
  }

  Future<ServiceAccount>? loadFreshServiceAccount(String id) async {
    return _serviceAccountServiceApi.getServiceAccount(id, includeFilters: true);
  }
}
