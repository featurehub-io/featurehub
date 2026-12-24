import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

/// What a FeatureHub group is, for mapping a directory group to it: the admin kinds each need a System Config switch.
/// A group whose members manage the portfolio's group members needs the portfolio admin one, as they can add anyone
/// to the portfolio's admin group.
enum ScimGroupKind { ordinary, memberManager, portfolioAdmin, superuser }

/// A FeatureHub group a directory group can be mapped to.
class ScimGroupChoice {
  final String id;
  final String name;
  final String? portfolioName;
  final ScimGroupKind kind;

  const ScimGroupChoice(this.id, this.name, this.portfolioName, this.kind);
}

/// The SCIM settings a superuser can change on the page, as System Config settings.
class ScimSettingsChange {
  final bool enabled;

  /// null: no cap
  final int? seatCap;
  final bool allowSuperuserMapping;
  final bool allowPortfolioAdminMapping;
  final bool allowSuperuserEmailChange;

  const ScimSettingsChange(
      {required this.enabled,
      required this.seatCap,
      required this.allowSuperuserMapping,
      required this.allowPortfolioAdminMapping,
      required this.allowSuperuserEmailChange});
}

/// User provisioning through SCIM, for superusers: its settings, its tokens, and the directory groups the identity
/// provider has pushed, with the FeatureHub groups each is mapped to.
class ScimBloc implements Bloc {
  static const pageSize = 20;
  static const keyEnabled = 'scim.enabled';
  static const keySeatCap = 'scim.seat-cap';
  static const keyAllowSuperuser = 'scim.mapping.allow-superuser';
  static const keyAllowPortfolioAdmin = 'scim.mapping.allow-portfolio-admin';
  static const keyAllowSuperuserEmail = 'scim.allow-superuser-email-change';

  final ManagementRepositoryClientBloc mrClient;
  final ScimServiceApi _api;
  final SystemConfigServiceApi _configApi;
  final PortfolioServiceApi _portfolioApi;

  final _config = BehaviorSubject<ScimConfig>();

  /// the versions of the stored settings, as they were when each config shown was loaded: a save is made at these, so
  /// a setting someone else changed since is refused by the server rather than overwritten
  final _versionsOf = Expando<Map<String, int>>();
  final _directoryGroups = BehaviorSubject<DirectoryGroups>();
  String _filter = '';
  int _page = 0;
  int _loads = 0;

  Stream<ScimConfig> get config => _config.stream;

  Stream<DirectoryGroups> get directoryGroups => _directoryGroups.stream;

  int get page => _page;

  ScimBloc(this.mrClient,
      {ScimServiceApi? api,
      SystemConfigServiceApi? configApi,
      PortfolioServiceApi? portfolioApi})
      : _api = api ?? ScimServiceApi(mrClient.apiClient),
        _configApi = configApi ?? SystemConfigServiceApi(mrClient.apiClient),
        _portfolioApi = portfolioApi ?? PortfolioServiceApi(mrClient.apiClient) {
    load();
    loadDirectoryGroups();
  }

  Future<void> load() async {
    try {
      // the versions are read before the values: a setting someone saves between the two reads then shows its new value
      // at its old version, which the server refuses when it is saved here, rather than its old value at its new
      // version, which would overwrite their change. Without the versions, nothing could be saved safely, so the page
      // doesn't load
      final stored = await _configApi.getSystemConfig(filters: ['scim.']);
      final config = await _api.getScimConfig();
      final byKey = {for (final cfg in stored.configs) cfg.key: cfg};
      // the server remembers whether SCIM is on and its cap for a while, and a server that didn't take a save keeps the
      // old ones until then, so those two are shown as stored, with the versions they are saved at. A setting never
      // stored has nothing newer than what the server says
      final enabled = byKey[keyEnabled];
      if (enabled != null) config.enabled = enabled.value == true || enabled.value?.toString() == 'true';
      final seatCap = byKey[keySeatCap];
      if (seatCap != null) config.seatCap = _seatCap(seatCap.value);
      _versionsOf[config] = {for (final cfg in stored.configs) cfg.key: cfg.version};
      if (!_config.isClosed) _config.add(config);
    } catch (e, s) {
      if (!_config.isClosed) _config.addError(e, s);
    }
  }

  /// a stored seat cap: a number, as the server keeps it, or nothing (or anything that isn't one) for no cap
  static int? _seatCap(dynamic value) =>
      value is num ? value.toInt() : int.tryParse(value?.toString().trim() ?? '');

  Future<void> loadDirectoryGroups() async {
    final load = ++_loads;
    try {
      var found = await _findGroups();
      // the last group of a page went (the identity provider deleted it): show the page before
      while (found.groups.isEmpty && _page > 0 && load == _loads) {
        _page--;
        found = await _findGroups();
      }
      if (load == _loads && !_directoryGroups.isClosed) {
        _directoryGroups.add(found);
      }
    } catch (e, s) {
      if (load == _loads && !_directoryGroups.isClosed) {
        _directoryGroups.addError(e, s);
      }
    }
  }

  Future<DirectoryGroups> _findGroups() => _api.listDirectoryGroups(
      filter: _filter.isEmpty ? null : _filter, max: pageSize, page: _page);

  Future<void> search(String filter) {
    _filter = filter.trim();
    _page = 0;
    return loadDirectoryGroups();
  }

  Future<void> showPage(int page) {
    _page = page;
    return loadDirectoryGroups();
  }

  /// Saves the settings [change] makes to [base], the config the page showed, at the versions they had when [base] was
  /// loaded, then shows the result. Only what was changed on the page is sent, so a setting someone else changed
  /// meanwhile isn't put back; and one they changed that this changes too is refused by the server as changed elsewhere.
  Future<bool> saveSettings(ScimSettingsChange change, ScimConfig base) async {
    // every config shown was loaded with its versions: later ones would hide a change made since it was shown
    final versions = _versionsOf[base];
    if (versions == null) throw StateError('the settings shown were not loaded with their versions');
    final updates = <UpdatedSystemConfig>[];
    void put(String key, dynamic value, dynamic was) {
      if (value == was) return;
      updates.add(UpdatedSystemConfig(key: key, version: versions[key] ?? -1, value: value));
    }

    put(keyEnabled, change.enabled, base.enabled);
    put(keySeatCap, change.seatCap, base.seatCap);
    put(keyAllowSuperuser, change.allowSuperuserMapping, base.allowSuperuserMapping);
    put(keyAllowPortfolioAdmin, change.allowPortfolioAdminMapping, base.allowPortfolioAdminMapping);
    put(keyAllowSuperuserEmail, change.allowSuperuserEmailChange, base.allowSuperuserEmailChange);
    if (updates.isEmpty) return false;

    try {
      await _configApi
          .createOrUpdateSystemConfigs(UpdatedSystemConfigs(configs: updates));
    } finally {
      await load();
    }
    return true;
  }

  Future<CreatedScimToken> createToken(String name, DateTime? expiresAt) async {
    try {
      return await _api.createScimToken(
          CreateScimToken(name: name, expiresAt: expiresAt?.toUtc()));
    } finally {
      await load();
    }
  }

  Future<void> revokeToken(ScimToken token) async {
    try {
      await _api.revokeScimToken(token.id);
    } finally {
      await load();
    }
  }

  /// Every FeatureHub group, the superuser group first, then each portfolio's (its admin group among them).
  Future<List<ScimGroupChoice>> groupChoices() async {
    final portfolios = await _portfolioApi.findPortfolios(
        includeGroups: true, order: SortOrder.ASC);
    final superusers = mrClient.personState.personInSuperuserGroup();
    return [
      if (superusers != null)
        ScimGroupChoice(
            superusers.id, superusers.name, null, ScimGroupKind.superuser),
      for (final portfolio in portfolios)
        if (portfolio.whenArchived == null)
          for (final group in portfolio.groups)
            if (group.whenArchived == null)
              ScimGroupChoice(
                  group.id,
                  group.name,
                  portfolio.name,
                  group.admin == true
                      ? ScimGroupKind.portfolioAdmin
                      : (group.portfolioRoles ?? const <PortfolioGroupRoleType>{})
                              .contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER)
                          ? ScimGroupKind.memberManager
                          : ScimGroupKind.ordinary),
    ];
  }

  Future<DirectoryGroup> setMappings(
      DirectoryGroup group, List<String> groupIds) async {
    try {
      return await _api.setDirectoryGroupMappings(
          // made from the mappings as [group] has them: if they have changed since, the server refuses it with 409
          group.id, DirectoryGroupMappings(groupIds: groupIds, version: group.mappingsVersion));
    } finally {
      await loadDirectoryGroups();
    }
  }

  @override
  void dispose() {
    _config.close();
    _directoryGroups.close();
  }
}
