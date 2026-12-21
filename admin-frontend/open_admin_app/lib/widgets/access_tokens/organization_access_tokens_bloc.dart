import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

/// Everyone in the organisation who has active access tokens, a page at a time. Superusers only.
class OrganizationAccessTokensBloc implements Bloc {
  static const pageSize = 20;
  static const expiringSoonDays = 30;

  final ManagementRepositoryClientBloc mrClient;
  final PersonalAccessTokenServiceApi _api;
  final _people = BehaviorSubject<PersonAccessTokensResult>();
  int _page = 0;
  bool _expiringSoon = false;
  int _loads = 0;

  Stream<PersonAccessTokensResult> get people => _people.stream;

  bool get expiringSoon => _expiringSoon;

  OrganizationAccessTokensBloc(this.mrClient,
      {PersonalAccessTokenServiceApi? api})
      : _api = api ?? PersonalAccessTokenServiceApi(mrClient.apiClient) {
    load();
  }

  Future<void> load() async {
    final load = ++_loads;
    try {
      var found = await _find();
      // revoking the last tokens of a page leaves it empty: show the one before it
      while (found.people.isEmpty && _page > 0 && load == _loads) {
        _page--;
        found = await _find();
      }
      if (load == _loads && !_people.isClosed) _people.add(found);
    } catch (e, s) {
      if (load == _loads && !_people.isClosed) _people.addError(e, s);
    }
  }

  Future<PersonAccessTokensResult> _find() => _api.listOrganisationAccessTokens(
      expiresWithinDays: _expiringSoon ? expiringSoonDays : null,
      page: _page,
      pageSize: pageSize);

  Future<void> showPage(int page) {
    _page = page;
    return load();
  }

  Future<void> showExpiringSoon(bool only) {
    _expiringSoon = only;
    _page = 0;
    return load();
  }

  Future<void> revoke(AccessTokenOwner owner, PersonalAccessToken token) async {
    await _api.revokePersonAccessToken(owner.id, token.id);
    await load();
  }

  Future<void> revokeAll(AccessTokenOwner owner) async {
    await _api.revokeAllPersonAccessTokens(owner.id);
    await load();
  }

  @override
  void dispose() {
    _people.close();
  }
}
