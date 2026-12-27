import 'dart:async';

import 'package:collection/collection.dart';
import 'package:logging/logging.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/common/person_state.dart';
import 'package:rxdart/rxdart.dart';

class ReleasedPortfolio {
  final Portfolio portfolio;
  final bool currentPortfolioOrSuperAdmin;
  // if they have permissions to edit, create or delete features
  final bool currentPortfolioFeatureCreator;
  final bool currentPortfolioGroupManager;
  final bool currentPortfolioStrategyEditor;
  final bool currentPortfolioStrategyEditDelete;

  @override
  String toString() {
    return 'ReleasedPortfolio{portfolio: $portfolio, currentPortfolioOrSuperAdmin: $currentPortfolioOrSuperAdmin}';
  }

  bool isNull() {
    return this == nullPortfolio;
  }

  ReleasedPortfolio(
      {required this.portfolio, required this.currentPortfolioOrSuperAdmin, required this.currentPortfolioFeatureCreator, required this.currentPortfolioGroupManager, required this.currentPortfolioStrategyEditor, required this.currentPortfolioStrategyEditDelete});
}

class ReleasedApplication {
  final Application application;

  @override
  String toString() {
    return 'ReleasedApplication{application: $application}';
  }

  bool isNull() {
    return this == nullApplication;
  }

  ReleasedApplication({required this.application});
}

typedef FindApplicationsFunc = Future<List<Application>> Function(
    String portfolioId);

final _log = Logger('stream-valley');

final ReleasedPortfolio nullPortfolio = ReleasedPortfolio(
    portfolio:
        Portfolio(name: 'null-portfolio', id: '', description: '', version: -1),
    currentPortfolioOrSuperAdmin: false, currentPortfolioFeatureCreator: false,
    currentPortfolioStrategyEditor: false, currentPortfolioStrategyEditDelete: false,
    currentPortfolioGroupManager: false);

final ReleasedApplication nullApplication = ReleasedApplication(
    application:
        Application(name: 'null-app', id: '', version: -1, portfolioId: ''));

class StreamValley {
  late ManagementRepositoryClientBloc mrClient;
  final PersonState personState;
  late AuthServiceApi authServiceApi;
  late PortfolioServiceApi portfolioServiceApi;
  late ServiceAccountServiceApi serviceAccountServiceApi;
  late EnvironmentServiceApi environmentServiceApi;
  late FeatureServiceApi featureServiceApi;
  late ApplicationServiceApi applicationServiceApi;
  late WebhookServiceApi webhookServiceApi;

  bool _isCurrentPortfolioAdminOrSuperAdmin = false;

  final _portfoliosSource = BehaviorSubject<List<Portfolio>>();
  final _currentPortfolioSource =
      BehaviorSubject<ReleasedPortfolio>.seeded(nullPortfolio);
  final _routeCheckPortfolioSource = BehaviorSubject<Portfolio?>();
  final _rocketTriggerSource = BehaviorSubject<bool>.seeded(false);
  final _webhookTypesSource = BehaviorSubject<List<WebhookTypeDetail>?>();

  Stream<List<WebhookTypeDetail>?> get webhookTypeStream =>
      _webhookTypesSource.stream;
  final _currentAppSource = BehaviorSubject.seeded(nullApplication);
  final _currentEnvIdSource = BehaviorSubject<String?>();

  String? get currentAppId => _currentAppSource.value.isNull()
      ? null
      : _currentAppSource.value.application.id;
  String? get currentEnvId => _currentEnvIdSource.valueOrNull;

  Stream<bool> get rocketTrigger => _rocketTriggerSource.stream;
  Stream<String?> get currentAppIdStream => _currentAppSource.stream
      .map((app) => app.isNull() ? null : app.application.id);
  Stream<String?> get currentEnvIdStream => _currentEnvIdSource.stream;
  final _currentPortfolioApplicationsSource =
      BehaviorSubject<List<Application>>.seeded([]);
  final _currentPortfolioGroupsSource = BehaviorSubject<List<Group>>.seeded([]);
  final _currentApplicationEnvironmentsSource =
      BehaviorSubject<List<Environment>>.seeded([]);
  final _currentEnvironmentServiceAccountSource =
      BehaviorSubject<List<ServiceAccount>>.seeded([]);

  Stream<Portfolio?> get routeCheckPortfolioStream =>
      _routeCheckPortfolioSource;

  Stream<List<Portfolio>> get portfolioListStream => _portfoliosSource.stream;

  Stream<ReleasedPortfolio> get currentPortfolioStream =>
      _currentPortfolioSource.stream;

  ReleasedPortfolio get currentPortfolio => _currentPortfolioSource.hasValue
      ? _currentPortfolioSource.value
      : nullPortfolio;

  String? get currentPortfolioId =>
      currentPortfolio.isNull() ? null : currentPortfolio.portfolio.id;

  final _globalRefresherSource = BehaviorSubject<String?>();

  Stream<String?> get globalRefresherStream => _globalRefresherSource.stream;

  late StreamSubscription<Person> _personStateListener;
  late StreamSubscription<ReleasedPortfolio> _currentPortfolioListener;

  StreamValley(this.personState) {
    _personStateListener = personState.personStream.listen((person) async {
      _personStateListener
          .pause(); // async method so we need to pause the stream
      try {
        // print("streamvalley got $person");
        if (personState.isLoggedIn) {
          await loadPortfolios();
        }
      } finally {
        _personStateListener.resume();
      }
    });

    _currentPortfolioListener =
        currentPortfolioStream.listen((portfolioUpdate) async {
      _currentPortfolioListener.pause();
      try {
        _isCurrentPortfolioAdminOrSuperAdmin =
            portfolioUpdate.currentPortfolioOrSuperAdmin;

        if (portfolioUpdate != nullPortfolio) {
          getCurrentPortfolioApplications();

          // the portfolio has changed and the app isn't in the portfolio
          final appId = await prefs.currentApplicationId();
          final envId = await prefs.currentEnvId();
          _currentEnvIdSource.add(envId);
          // an application chosen since, which is still loading, is the selection
          final selected = _requestedAppId ?? currentAppId;
          if (_currentAppSource.hasValue &&
              !portfolioUpdate.portfolio.applications
                  .any((app) => app.id == selected || app.id == appId)) {
            _log.fine(
                "resetting appid and envId here as $currentAppId not in ${portfolioUpdate.portfolio.applications.map((e) => e.id)}");
            if (portfolioUpdate.portfolio.applications.isEmpty) {
              currentAppId = null;
              currentEnvId = null;
            } else {
              // the portfolio's applications come without their environments, so this is usually null: the
              // application's environments are loaded when it is selected
              final firstApp = portfolioUpdate.portfolio.applications.first;
              currentAppId = firstApp.id;
              currentEnvId = firstApp.environments.firstOrNull?.id;
            }
          }
        }
      } catch (e, s) {
        _log.warning('failed to switch to portfolio', e, s);
      }

      // whatever happened above, the groups and service accounts must be the new portfolio's, never the last one's
      try {
        if (_isCurrentPortfolioAdminOrSuperAdmin) {
          getCurrentPortfolioGroups();
          getCurrentPortfolioServiceAccounts();
        } else {
          // group member managers manage the members of the portfolio's groups, so they need the groups too
          if (portfolioUpdate.currentPortfolioGroupManager) {
            getCurrentPortfolioGroups();
          } else {
            _currentPortfolioGroupsSource.add([]);
            _lastPortfolioIdGroupChecked = null;
          }
          currentPortfolioServiceAccounts = [];
          _lastPortfolioIdServiceAccountChecked = null;
        }
      } finally {
        _currentPortfolioListener.resume();
      }
    });
  }

  bool get userIsCurrentPortfolioAdmin =>
      personState.userIsPortfolioAdmin(currentPortfolioId);

  bool get hasCurrentPortfolio => currentPortfolio != nullPortfolio;

  set currentEnvId(String? currentEnvId) {
    if (currentEnvId != _currentEnvIdSource.valueOrNull) {
      _log.fine("Env ID set to $currentEnvId");
      prefs.setCurrentEnvId(currentEnvId);
      _currentEnvIdSource.add(currentEnvId);

      if (currentEnvId == null) {
        _currentEnvIdSource.add(null);
      }
    }
  }

  set apiClient(ManagementRepositoryClientBloc mrClient) {
    this.mrClient = mrClient;
    // print("reset permissions client");
    authServiceApi = AuthServiceApi(mrClient.apiClient);
    portfolioServiceApi = PortfolioServiceApi(mrClient.apiClient);
    serviceAccountServiceApi = ServiceAccountServiceApi(mrClient.apiClient);
    environmentServiceApi = EnvironmentServiceApi(mrClient.apiClient);
    featureServiceApi = FeatureServiceApi(mrClient.apiClient);
    applicationServiceApi = ApplicationServiceApi(mrClient.apiClient);
    webhookServiceApi = WebhookServiceApi(mrClient.apiClient);

    _webhookTypesSource.add(null);
  }

  void triggerRocket() {
    _rocketTriggerSource.add(false);
  }

  Future<void> refreshWebhookTypes() async {
    if (_webhookTypesSource.value == null) {
      _webhookTypesSource
          .add((await webhookServiceApi.getWebhookTypes()).types);
    }
  }

  WebhookTypeDetail? get firstWebhookType {
    if (_webhookTypesSource.value?.isNotEmpty == true) {
      return _webhookTypesSource.value![0];
    }

    return null;
  }

  void dispose() {
    _webhookTypesSource.close();
    _applicationLoadFailures.close();
    _currentPortfolioListener.cancel();
    _personStateListener.cancel();
  }

  void _refreshApplicationIdChanged() {
    if (!_currentAppSource.value.isNull()) {
      if (_currentApplicationEnvironmentsSource.hasListener) {
        getCurrentApplicationEnvironments();
        prefs.setCurrentEnvId(
            null); // unset current env ID since the application has changed
        _currentEnvIdSource.add(null);
      }
    }
  }

  set currentPortfolioId(String? value) {
    _log.fine('Attempting to set portfolio at $value');
    if (value == null) {
      _log.fine('Portfolio request was null, storing null.');
      prefs.setPortfolioAndApplicationId(null, null);
      _currentPortfolioSource.add(nullPortfolio);
      _routeCheckPortfolioSource.add(null); // no portfolio
    } else {
      Portfolio? found =
          _portfoliosSource.value.firstWhereOrNull((p) => p.id == value);
      if (found == null) {
        _log.fine("attempting to swap to portfolio that doesnt exist $value");
      } else if (_currentPortfolioSource.value.portfolio.id != value) {
        _portfolioChanged(found);
      }
    }
  }

  Future<void> _portfolioChanged(Portfolio found) async {
    _log.fine('Accepted portfolio id change');

    final app = await prefs.setPortfolio(found);
    _currentPortfolioSource.add(ReleasedPortfolio(
        portfolio: found,
        currentPortfolioOrSuperAdmin:
            personState.isPersonSuperUserOrPortfolioAdmin(found.id),
        currentPortfolioFeatureCreator:
            personState.isPersonPortfolioFeatureCreator(found.id),
      currentPortfolioGroupManager: personState.isPersonGroupManagerRole(found.id),
      currentPortfolioStrategyEditDelete: personState.isPortfolioStrategyEditDelete(found.id),
      currentPortfolioStrategyEditor: personState.isPortfolioStrategyEditor(found.id)
    ));

    _routeCheckPortfolioSource.add(found);

    if (currentAppId != app?.id) {
      _log.fine("Setting App ID to ${app?.id} as a result of portfolio change");
      currentAppId = app?.id;
    }

    _currentEnvIdSource.add(null);
  }

  Stream<String?> get currentPortfolioIdStream => _currentPortfolioSource.stream
      .map((p) => p.isNull() ? null : p.portfolio.id);

  Stream<ReleasedApplication> get currentAppStream => _currentAppSource.stream;

  ReleasedApplication get currentApp => _currentAppSource.value;

  final _applicationLoadFailures = StreamController<String>.broadcast();

  /// The id of an application that was chosen and couldn't be loaded, as it fails. The one shown before stays.
  Stream<String> get applicationLoadFailures => _applicationLoadFailures.stream;

  // which request for the current application is the latest: a slower response for an application switched away from
  // must not replace the one switched to
  int _currentAppRequest = 0;
  // the application being loaded, while a request for it is outstanding
  String? _requestedAppId;

  set currentAppId(String? value) {
    if (value != _currentAppSource.value.application.id) {
      _log.fine("Application ID set to $value");
      prefs.setCurrentApplicationId(value);
      final request = ++_currentAppRequest;
      _requestedAppId = value;

      if (value == null) {
        _currentAppSource.add(nullApplication);
      } else {
        applicationServiceApi
            .getApplication(value, includeEnvironments: true)
            .then((app) {
          if (request != _currentAppRequest) {
            _log.fine("ignoring application $value, another has been selected since");
            return;
          }
          _requestedAppId = null;
          _currentAppSource.add(ReleasedApplication(application: app));
          _refreshApplicationIdChanged();
        }).catchError((e, s) {
          if (request != _currentAppRequest) {
            _log.fine("ignoring failure to load application $value, another has been selected since");
            return;
          }
          _requestedAppId = null;
          _applicationLoadFailures.add(value);
          mrClient.dialogError(e, s);
        });
      }
    } else if (_requestedAppId != null && _requestedAppId != value) {
      // switching back to the application already shown while another is loading: that one must not replace it
      _log.fine("Application ID set back to $value, dropping the request for $_requestedAppId");
      _currentAppRequest++;
      _requestedAppId = null;
      prefs.setCurrentApplicationId(value);
    }
  }

  Stream<List<Application>> get currentPortfolioApplicationsStream =>
      _currentPortfolioApplicationsSource.stream;

  List<Application> get currentPortfolioApplications =>
      _currentPortfolioApplicationsSource.value;

  set currentPortfolioApplications(List<Application> value) {
    _currentPortfolioApplicationsSource.add(value);
  }

  Stream<List<Group>> get currentPortfolioGroupsStream =>
      _currentPortfolioGroupsSource.stream;

  final _currentPortfolioServiceAccountsSource =
      BehaviorSubject<List<ServiceAccount>>();

  Stream<List<ServiceAccount>> get currentPortfolioServiceAccountsStream =>
      _currentPortfolioServiceAccountsSource.stream;

  set currentPortfolioServiceAccounts(List<ServiceAccount> value) {
    _currentPortfolioServiceAccountsSource.add(value);
  }

  Stream<List<Environment>> get currentApplicationEnvironmentsStream =>
      _currentApplicationEnvironmentsSource.stream;

  set currentApplicationEnvironments(List<Environment> value) {
    _currentApplicationEnvironmentsSource.add(value);
  }

  Stream<List<ServiceAccount>> get currentEnvironmentServiceAccountStream =>
      _currentEnvironmentServiceAccountSource.stream;

  set currentEnvironmentServiceAccount(List<ServiceAccount> value) {
    _currentEnvironmentServiceAccountSource.add(value);
  }

  bool _includeEnvironmentsInApplicationRequest = false;

  set includeEnvironmentsInApplicationRequest(bool include) {
    // swapping from false to true
    if (_includeEnvironmentsInApplicationRequest != include && include) {
      _includeEnvironmentsInApplicationRequest = include;
      getCurrentPortfolioApplications();
    }
  }

  // the portfolio the application list was last loaded for
  String? _applicationsPortfolioId;

  Future<void> getCurrentPortfolioApplications(
      {FindApplicationsFunc? findApp}) async {
    final portfolioId = currentPortfolioId;
    if (portfolioId != null) {
      List<Application>? appList;
      if (findApp != null) {
        appList = await findApp(portfolioId)
            .then<List<Application>?>((apps) => apps)
            .catchError((e, s) {
          mrClient.dialogError(e, s);
          return null;
        });
      } else {
        appList = await applicationServiceApi
            .findApplications(portfolioId,
                order: SortOrder.DESC,
                includeEnvironments: true,
                includeFeatures: _includeEnvironmentsInApplicationRequest)
            .then<List<Application>?>((apps) => apps)
            .catchError((e, s) {
          mrClient.dialogError(e, s);
          return null;
        });
      }

      if (portfolioId != currentPortfolioId) {
        _log.fine("ignoring the applications of $portfolioId, another portfolio has been selected since");
        return;
      }

      if (appList == null) {
        // a failed refresh says nothing about which applications there are, so the list and selection stay as they
        // were; but another portfolio's list must not stand in for this one's
        if (_applicationsPortfolioId == portfolioId) return;
        appList = <Application>[];
      } else {
        _applicationsPortfolioId = portfolioId;
      }

      currentPortfolioApplications = appList;

      // an application being loaded (one just chosen, such as a search result) is the selection, even though it
      // isn't shown yet
      final selected = _requestedAppId ?? currentAppId;

      // we refreshed the apps, is the current app id in the list anymore? if not
      // we may have changed portfolios or deleted the app
      if (!appList.map((a) => a.id).contains(selected)) {
        if (appList.isNotEmpty) {
          currentAppId = appList[0].id;
        } else {
          currentAppId = null;
        }
      }

      // the environments are those of the application shown: one still loading lists its own once it has loaded, and
      // if it fails to, the one shown stays with its own environments
      final shownId = currentAppId;
      if (shownId != null) {
        final app = appList.firstWhereOrNull((app) => app.id == shownId);
        if (app != null) {
          currentApplicationEnvironments = app.environments;
        } else {
          currentApplicationEnvironments = [];
        }
      }
    } else {
      _applicationsPortfolioId = null;
      currentPortfolioApplications = [];
    }
  }

  String? _lastPortfolioIdGroupChecked;

  Future<List<Group>> getCurrentPortfolioGroups({bool force = false}) async {
    if (currentPortfolioId != _lastPortfolioIdGroupChecked ||
        _lastPortfolioIdGroupChecked == null ||
        force) {
      _lastPortfolioIdGroupChecked = currentPortfolioId;
      // print("current portfolio id is $currentPortfolioId");
      if (currentPortfolioId != null) {
        await portfolioServiceApi
            .getPortfolio(currentPortfolioId!, includeGroups: true)
            .then((portfolio) =>
                _currentPortfolioGroupsSource.add(portfolio.groups))
            .catchError((e, s) {
          mrClient.dialogError(e, s);
        });
      } else {
        _currentPortfolioGroupsSource.add([]);
      }
    }

    return _currentPortfolioGroupsSource.value;
  }

  String? _lastPortfolioIdServiceAccountChecked;

  Future<void> getCurrentPortfolioServiceAccounts({bool force = false}) async {
    if (currentPortfolioId != _lastPortfolioIdServiceAccountChecked ||
        _lastPortfolioIdServiceAccountChecked == null ||
        force) {
      _lastPortfolioIdServiceAccountChecked = currentPortfolioId;

      if (currentPortfolioId != null) {
        await serviceAccountServiceApi
            .searchServiceAccountsInPortfolio(currentPortfolioId!)
            .then((accounts) => currentPortfolioServiceAccounts = accounts)
            .catchError((e, s) {
          mrClient.dialogError(e, s);
          return <ServiceAccount>[];
        });
      } else {
        currentPortfolioServiceAccounts = [];
      }
    }
  }

  Future<List<Environment>> getCurrentApplicationEnvironments() async {
    var envList = <Environment>[];

    if (!_currentAppSource.value.isNull()) {
      envList = await environmentServiceApi
          .findEnvironments(currentAppId!, includeAcls: true)
          .catchError((e, s) {
        mrClient.dialogError(e, s);
        return <Environment>[];
      });
    }

    currentApplicationEnvironments = envList;
    return envList;
  }

  Future<void> getEnvironmentServiceAccountPermissions() async {
    if (!currentApp.isNull() && !currentPortfolio.isNull()) {
      final saList = await serviceAccountServiceApi
          .searchServiceAccountsInPortfolio(currentPortfolioId!,
              includePermissions: true, applicationId: currentAppId!)
          .catchError((e, s) {
        mrClient.dialogError(e, s);
        currentEnvironmentServiceAccount = [];
        return <ServiceAccount>[];
      });
      currentEnvironmentServiceAccount = saList;
    } else {
      currentEnvironmentServiceAccount = [];
    }
  }

  // this is triggered when a person is loaded (i.e. changed)
  // or when new portfolios are created
  Future<List<Portfolio>> loadPortfolios() async {
    _log.finer("loading portfolios");
    final portfolios = await portfolioServiceApi.findPortfolios(
        includeApplications: true, order: SortOrder.ASC);

    _portfoliosSource.add(portfolios);

    final storedPortfolioId = await prefs.currentPortfolioId();
    final matchingPortfolio = storedPortfolioId == null
        ? null
        : portfolios.firstWhereOrNull((p) => p.id == storedPortfolioId);

    _log.fine(
        "loaded portfolios, stored portfolios are $storedPortfolioId, matching is $matchingPortfolio");

    // if the portfolios are empty, there is no
    if (portfolios.isEmpty) {
      _log.fine("no portfolios, current is empty");
      currentPortfolioId = null;
    } else if (matchingPortfolio != null) {
      // they have an existing portfolio they want to be looking at
      _log.fine("we matched one");
      if (!personState.userHasPortfolioPermission(storedPortfolioId)) {
        _log.fine("no permissions to it");
        prefs.setPortfolioAndApplicationId(null, null);
        await _findPossiblePortfolio(portfolios);
      } else {
        _log.fine("matched and storing");
        currentPortfolioId = matchingPortfolio.id;
      }
    } else {
      _log.fine("lets see if we can find something");
      await _findPossiblePortfolio(portfolios);
    }

    return portfolios;
  }

  Future<void> _findPossiblePortfolio(List<Portfolio> portfolios) async {
    // if the current portfolio isn't one of the available ones, we have to change
    if (!portfolios.any((p) => currentPortfolio.portfolio.id == p.id)) {
      _log.fine("no current portfolio");
      // current portfolio no access?
      final portfolio = portfolios.first;
      currentPortfolioId = portfolio.id;
    } else if (!personState.userHasPortfolioPermission(currentPortfolioId)) {
      currentPortfolioId = null;
    }
  }

  bool containsPid(String? pid) {
    if (pid == null) return false;
    return _portfoliosSource.hasValue &&
        _portfoliosSource.value.any((p) => p.id == pid);
  }

  /*
   * This is used to allow forcing global things, e.g. portfolios, users and
   * admin service accounts.
   */
  void triggerGlobalRefresh(String? id) {
    _globalRefresherSource.add(id);
  }
}
