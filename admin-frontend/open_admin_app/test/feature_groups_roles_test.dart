import 'dart:async';
import 'dart:convert';

import 'package:dio/dio.dart' show Options;
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_groups_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

const _pastry = 'app-kwong-pastry';
const _isaan = 'env-isaan';
const _khonKaen = 'env-khon-kaen';

/// The server: what the person may do in each environment of the application, and no feature groups.
class _Server extends ApiClient {
  final roles = <String, List<RoleType>>{
    _isaan: [RoleType.READ],
    _khonKaen: [RoleType.READ, RoleType.CHANGE_VALUE],
  };

  /// the permissions of these applications are only answered once their completer is completed
  final slow = <String, Completer<void>>{};

  @override
  Future<ApiResponse> invokeAPI(String path, Iterable<QueryParam> queryParams,
      Object? body, List<String> authNames, Options options) async {
    final Object json;
    if (path.endsWith('/permissions')) {
      for (final app in slow.entries) {
        if (path.contains(app.key)) await app.value.future;
      }
      json = ApplicationPermissions(applicationRoles: [], environments: [
        if (path.contains(_pastry))
          for (final e in roles.entries)
            EnvironmentPermission(id: e.key, name: e.key, roles: e.value)
      ]).toJson();
    } else {
      json = {'max': 0, 'featureGroups': []};
    }
    return ApiResponse(200, {}, Stream.value(utf8.encode(jsonEncode(json))));
  }
}

class _StreamValley implements StreamValley {
  final appId = BehaviorSubject<String?>();
  final envId = BehaviorSubject<String?>();

  @override
  Stream<String?> get currentAppIdStream => appId.stream;

  @override
  Stream<String?> get currentEnvIdStream => envId.stream;

  @override
  Stream<List<Application>> get currentPortfolioApplicationsStream =>
      const Stream.empty();

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final _Server apiClient = _Server();

  @override
  final _StreamValley streamValley = _StreamValley();

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

void main() {
  late _Client client;
  late FeatureGroupsBloc bloc;

  setUp(() {
    TestWidgetsFlutterBinding.ensureInitialized();
    client = _Client();
    bloc = FeatureGroupsBloc(client);
  });

  tearDown(() => bloc.dispose());

  test(
      'the roles follow an environment chosen after the application\'s permissions arrived',
      () async {
    // the page opens on the environment of the application chosen before, then picks one of this application's
    client.streamValley.envId.add('env-chago');
    client.streamValley.appId.add(_pastry);
    await pumpEventQueue();
    expect(bloc.envRoleTypeStream.value, isEmpty);

    client.streamValley.envId.add(_khonKaen);
    await pumpEventQueue();

    expect(bloc.envRoleTypeStream.value, contains(RoleType.CHANGE_VALUE));
  });

  test('moving to an environment where the person may do less takes the roles away',
      () async {
    client.streamValley.envId.add(_khonKaen);
    client.streamValley.appId.add(_pastry);
    await pumpEventQueue();
    expect(bloc.envRoleTypeStream.value, contains(RoleType.CHANGE_VALUE));

    client.streamValley.envId.add(_isaan);
    await pumpEventQueue();

    expect(bloc.envRoleTypeStream.value, [RoleType.READ]);
  });

  test('the permissions of an application left meanwhile are ignored when they arrive late',
      () async {
    final left = client.apiClient.slow['app-omu-and-co'] = Completer();
    client.streamValley.appId.add('app-omu-and-co');
    await pumpEventQueue();
    client.streamValley.appId.add(_pastry);
    client.streamValley.envId.add(_khonKaen);
    await pumpEventQueue();
    expect(bloc.envRoleTypeStream.value, contains(RoleType.CHANGE_VALUE));

    left.complete();
    await pumpEventQueue();

    expect(bloc.envRoleTypeStream.value, contains(RoleType.CHANGE_VALUE));
  });

  test('the permissions of an application left for none are ignored when they arrive late',
      () async {
    final left = client.apiClient.slow[_pastry] = Completer();
    client.streamValley.envId.add(_khonKaen);
    client.streamValley.appId.add(_pastry);
    await pumpEventQueue();
    client.streamValley.appId.add(null);
    await pumpEventQueue();

    left.complete();
    await pumpEventQueue();

    expect(bloc.userRoles, isNull);
    expect(bloc.envRoleTypeStream.value, isEmpty);
  });

  group('the settings page of a group, which asks for its environment\'s roles',
      () {
    test('keeps them when another environment is current, or becomes so',
        () async {
      client.streamValley.envId.add(_isaan);
      client.streamValley.appId.add(_pastry);
      await pumpEventQueue();

      await bloc.getPermissions(_pastry, envId: _khonKaen);
      expect(bloc.envRoleTypeStream.value, contains(RoleType.CHANGE_VALUE));

      client.streamValley.envId.add(_isaan);
      await pumpEventQueue();
      expect(bloc.envRoleTypeStream.value, contains(RoleType.CHANGE_VALUE));
    });

    test('keeps them when the application\'s own permissions arrive later',
        () async {
      client.streamValley.envId.add('env-chago');
      await bloc.getPermissions(_pastry, envId: _khonKaen);

      client.streamValley.appId.add(_pastry);
      await pumpEventQueue();

      expect(bloc.envRoleTypeStream.value, contains(RoleType.CHANGE_VALUE));
    });

    test('keeps them when another application is current', () async {
      await bloc.getPermissions(_pastry, envId: _khonKaen);

      client.streamValley.appId.add('app-omu-and-co');
      await pumpEventQueue();

      expect(bloc.envRoleTypeStream.value, contains(RoleType.CHANGE_VALUE));
    });

    test('has no roles for an environment the person can\'t see', () async {
      client.streamValley.envId.add(_khonKaen);
      client.streamValley.appId.add(_pastry);
      await pumpEventQueue();

      await bloc.getPermissions(_pastry, envId: 'env-chago');

      expect(bloc.envRoleTypeStream.value, isEmpty);
    });
  });
}
