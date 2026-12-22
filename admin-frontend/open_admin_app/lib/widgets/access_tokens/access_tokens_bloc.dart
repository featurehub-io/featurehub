import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

class AccessTokens {
  final List<PersonalAccessToken> tokens;

  /// whether expired and revoked tokens are among them
  final bool includesEnded;

  /// only for the person's own tokens: whether they can create one
  final PersonalAccessTokenAvailability? availability;

  /// the scopes a new token may have: for the person's own tokens, and an admin service account's
  final List<PersonalAccessTokenScopeInfo> scopes;

  AccessTokens(this.tokens,
      {required this.includesEnded, this.availability, this.scopes = const []});
}

/// One person's access tokens: the signed-in person's own, or those of [personId] (anyone's for a superuser, or an
/// admin service account's for an admin who manages it). An admin service account's tokens are created here too.
class AccessTokensBloc implements Bloc {
  final ManagementRepositoryClientBloc mrClient;
  final String? personId;

  /// whether [personId] is an admin service account, whose tokens its admins create
  final bool serviceAccount;
  final PersonalAccessTokenServiceApi _api;
  final _tokens = BehaviorSubject<AccessTokens>();
  bool _includeEnded = false;
  int _loads = 0;

  Stream<AccessTokens> get tokens => _tokens.stream;

  AccessTokensBloc(this.mrClient,
      {this.personId,
      this.serviceAccount = false,
      PersonalAccessTokenServiceApi? api})
      : _api = api ?? PersonalAccessTokenServiceApi(mrClient.apiClient) {
    load();
  }

  bool get isOwn => personId == null;

  Future<void> load() async {
    // a slower answer to an earlier question must not replace the answer to the latest one
    final load = ++_loads;
    final includeEnded = _includeEnded;

    try {
      final AccessTokens found;
      if (isOwn) {
        final tokens = _api.listOwnAccessTokens(includeExpired: includeEnded);
        final availability = _api.getAccessTokenAvailability();
        final scopes = _api.listAccessTokenScopes();
        await Future.wait([tokens, availability, scopes]);
        found = AccessTokens(await tokens,
            includesEnded: includeEnded,
            availability: await availability,
            scopes: await scopes);
      } else if (serviceAccount) {
        final tokens =
            _api.listPersonAccessTokens(personId!, includeExpired: includeEnded);
        final scopes = _api.listAccessTokenScopes();
        await Future.wait([tokens, scopes]);
        found = AccessTokens(await tokens,
            includesEnded: includeEnded, scopes: await scopes);
      } else {
        found = AccessTokens(
            await _api.listPersonAccessTokens(personId!,
                includeExpired: includeEnded),
            includesEnded: includeEnded);
      }
      if (load == _loads && !_tokens.isClosed) _tokens.add(found);
    } catch (e, s) {
      if (load == _loads && !_tokens.isClosed) _tokens.addError(e, s);
    }
  }

  Future<void> showEnded(bool show) {
    _includeEnded = show;
    return load();
  }

  /// the new token, with the only copy of its value there will ever be: it isn't kept here
  Future<CreatedPersonalAccessToken> create(
      String name, List<String> scopes, DateTime expiresAt) async {
    final request = CreatePersonalAccessToken(
        name: name, scopes: scopes, expiresAt: expiresAt.toUtc());
    final created = isOwn
        ? await _api.createOwnAccessToken(request)
        : await _api.createPersonAccessToken(personId!, request);
    load();
    return created;
  }

  Future<void> revoke(PersonalAccessToken token) async {
    if (isOwn) {
      await _api.revokeOwnAccessToken(token.id);
    } else {
      await _api.revokePersonAccessToken(personId!, token.id);
    }
    await load();
  }

  Future<void> revokeAll() async {
    await _api.revokeAllPersonAccessTokens(personId!);
    await load();
  }

  @override
  void dispose() {
    _tokens.close();
  }
}
