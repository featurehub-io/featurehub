import 'package:logging/logging.dart';
import 'package:mrapi/api.dart';
import 'package:shared_preferences/shared_preferences.dart';

abstract class FHSharedPrefsContract {
  Future<void> saveInt(String key, int value);
  Future<int?> getInt(String key);
  Future<bool?> getBool(String key);
  Future<void> saveBool(String key, bool value);
  Future<String?> getString(String key);
  Future<void> saveString(String key, String? value);

  Future<String?> getEmail();
  Future<void> setEmail(String value);
  Future<String?> currentPortfolioId();
  Future<void> setCurrentPortfolioId(String? id);
  Future<String?> currentApplicationId();
  Future<String?> currentEnvId();
  Future<void> setCurrentApplicationId(String? id);
  Future<void> setCurrentEnvId(String? id);

  Future<void> setPortfolioAndApplicationId(
      String? portfolioId, String? applicationId);
  // store the portfolio and return the application id
  Future<Application?> setPortfolio(Portfolio portfolio);
}

final _log = Logger('FHSharedPrefs');

FHSharedPrefs prefs = FHSharedPrefs();

// every use waits for the shared preferences to load: the first ones (restoring the portfolio and application at
// start up) used to run before they had, and quietly did nothing. If they can't be loaded, nothing is remembered.
Future<_FHSharedPrefs?>? _prefsLoading;

Future<_FHSharedPrefs?> get _loadedPrefs =>
    _prefsLoading ??= _FHSharedPrefs.getSharedInstance()
        .then<_FHSharedPrefs?>((p) => p)
        .catchError((e, s) {
      _log.warning('unable to load shared preferences', e, s);
      return null;
    });

class FHSharedPrefs extends FHSharedPrefsContract {
  FHSharedPrefs() {
    _loadedPrefs;
  }

  @override
  Future<String?> currentApplicationId() async =>
      (await _loadedPrefs)?.currentApplicationId();

  @override
  Future<String?> currentEnvId() async => (await _loadedPrefs)?.currentEnvId();

  @override
  Future<String?> currentPortfolioId() async =>
      (await _loadedPrefs)?.currentPortfolioId();

  @override
  Future<bool?> getBool(String key) async => (await _loadedPrefs)?.getBool(key);

  @override
  Future<String?> getEmail() async => (await _loadedPrefs)?.getEmail();

  @override
  Future<int?> getInt(String key) async => (await _loadedPrefs)?.getInt(key);

  @override
  Future<void> saveBool(String key, bool value) async =>
      (await _loadedPrefs)?.saveBool(key, value);

  @override
  Future<void> saveInt(String key, int value) async =>
      (await _loadedPrefs)?.saveInt(key, value);

  @override
  Future<void> setCurrentApplicationId(String? id) async =>
      (await _loadedPrefs)?.setCurrentApplicationId(id);

  @override
  Future<void> setCurrentPortfolioId(String? id) async =>
      (await _loadedPrefs)?.setCurrentPortfolioId(id);

  @override
  Future<void> setEmail(String value) async => (await _loadedPrefs)?.setEmail(value);

  @override
  Future<void> setPortfolioAndApplicationId(
          String? portfolioId, String? applicationId) async =>
      (await _loadedPrefs)?.setPortfolioAndApplicationId(portfolioId, applicationId);

  @override
  Future<Application?> setPortfolio(Portfolio portfolio) async =>
      (await _loadedPrefs)?.setPortfolio(portfolio);

  void saveCurrentRoute(String json) =>
      _loadedPrefs.then((p) => p?.saveCurrentRoute(json));

  @override
  Future<String?> getString(String key) async => (await _loadedPrefs)?.getString(key);

  @override
  Future<void> saveString(String key, String? value) async =>
      (await _loadedPrefs)?.saveString(key, value);

  @override
  Future<void> setCurrentEnvId(String? id) async =>
      (await _loadedPrefs)?.setCurrentEnvId(id);
}

/// The language chosen in this browser, stored by [DynamicLocale].
const keyLocale = 'locale';

/// Whether dark mode was chosen in this browser, stored by [DynamicTheme].
const keyIsDark = 'isDark';

/// Whether the features table's rows are comfortable rather than compact in this browser, stored by
/// [FeaturesDataTable].
const keyFeaturesComfortable = 'features_comfortable';

/// How this browser shows the Admin UI, which stays whoever signs in.
const _keptForEveryone = {keyLocale, keyIsDark, keyFeaturesComfortable};

const _keyEmail = 'lastUsername';
const _keyApplicationId = 'currentAid';
const _keyEnvId = 'currentEid';
const _keyPortfolioId = 'currentPid';
const _keyCurrentRoute = 'current-route';

class _FHSharedPrefs extends FHSharedPrefsContract {
  final SharedPreferences _prefs;

  static Future<_FHSharedPrefs> getSharedInstance(
      {SharedPreferences? prefs}) async {
    final sharedPrefs = prefs ?? await SharedPreferences.getInstance();
    return Future.value(_FHSharedPrefs._internal(sharedPrefs));
  }

  _FHSharedPrefs._internal(this._prefs);

  /// Forgets everything stored for the last person, except how this browser shows the Admin UI ([_keptForEveryone]):
  /// whoever is signing in has just read the sign-in page that way.
  Future<void> _forgetLastPerson() async {
    // another tab may have stored something since this one read them
    await _prefs.reload();
    await Future.wait([
      for (final key in _prefs.getKeys())
        if (!_keptForEveryone.contains(key)) _prefs.remove(key)
    ]);
  }

  @override
  Future<String?> getEmail() async {
    return _prefs.getString(_keyEmail);
  }

  @override
  Future<void> setEmail(String value) async {
    final previousPerson = await getEmail();

    if (value != previousPerson) {
      await _forgetLastPerson();
    }

    await _prefs.setString(_keyEmail, value);
  }

  @override
  Future<int?> getInt(String key) async {
    return _prefs.getInt(key);
  }

  @override
  Future<void> saveInt(String key, int value) async {
    await _prefs.setInt(key, value);
  }

  @override
  Future<bool?> getBool(String key) async {
    return _prefs.getBool(key);
  }

  @override
  Future<void> saveBool(String key, bool value) async {
    await _prefs.setBool(key, value);
  }

  @override
  Future<String?> currentEnvId() async => _prefs.getString(_keyEnvId);

  @override
  Future<String?> currentApplicationId() async =>
      _prefs.getString(_keyApplicationId);

  @override
  Future<String?> currentPortfolioId() async =>
      _prefs.getString(_keyPortfolioId);

  @override
  Future<void> setCurrentEnvId(String? id) async {
    if (id == null) {
      await _prefs.remove(_keyEnvId);
    } else {
      await _prefs.setString(_keyEnvId, id);
    }
  }

  @override
  Future<void> setCurrentApplicationId(String? id) async {
    if (id == null) {
      await _prefs.remove(_keyApplicationId);
    } else {
      await _prefs.setString(_keyApplicationId, id);
    }
  }

  @override
  Future<void> setCurrentPortfolioId(String? id) async {
    if (id == null) {
      await _prefs.remove(_keyPortfolioId);
    } else {
      await _prefs.setString(_keyPortfolioId, id);
    }
  }

  @override
  Future<void> setPortfolioAndApplicationId(
      String? portfolioId, String? applicationId) async {
    await setCurrentPortfolioId(portfolioId);
    await setCurrentApplicationId(applicationId);
  }

  @override
  Future<Application?> setPortfolio(Portfolio portfolio) async {
    await setCurrentPortfolioId(portfolio.id);

    if (portfolio.applications.isEmpty) {
      await setCurrentApplicationId(null);
      return null;
    }

    final appId = await currentApplicationId();
    final app = appId == null
        ? portfolio.applications[0]
        : portfolio.applications.firstWhere((a) => a.id == appId,
            orElse: () => portfolio.applications[0]);

    if (app.id != appId) {
      await setCurrentApplicationId(app.id);
    }

    return app;
  }

  void saveCurrentRoute(String json) {
    _prefs.setString(_keyCurrentRoute, json);
  }

  @override
  Future<String?> getString(String key) async => _prefs.getString(key);

  @override
  Future<void> saveString(String key, String? value) async {
    if (value == null) {
      _prefs.remove(key);
    } else {
      _prefs.setString(key, value);
    }
  }
}
