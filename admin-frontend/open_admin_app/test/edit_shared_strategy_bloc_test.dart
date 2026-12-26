import 'dart:convert';

import 'package:dio/dio.dart' show Options;
import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widgets/application-strategies/edit_application_strategy_bloc.dart';
import 'package:open_admin_app/widgets/portfolio_strategies/edit_portfolio_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:openapi_dart_common/openapi.dart';

/// The server, with one shared strategy, which is on or off. Keeps what it is sent when the strategy is saved.
class _Server extends ApiClient {
  bool disabled = true;
  Map<String, dynamic>? saved;

  @override
  Future<ApiResponse> invokeAPI(String path, Iterable<QueryParam> queryParams,
      Object? body, List<String> authNames, Options options) async {
    if (options.method == 'PUT') {
      saved = jsonDecode(jsonEncode(body)) as Map<String, dynamic>;
    }
    final json = {
      'id': '6b7c1c0e-6a3f-4a3a-9b8e-0f5f6a1d2c3b',
      'name': 'kwong pastry',
      'disabled': disabled,
      'attributes': [
        {
          'id': 'uni',
          'conditional': 'REGEX',
          'fieldName': 'city',
          'type': 'STRING',
          'values': [r'^(a+)+$']
        }
      ],
    };
    return ApiResponse(200, {}, Stream.value(utf8.encode(jsonEncode(json))));
  }
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final _Server apiClient = _Server();

  @override
  String? currentAid = 'chago';

  @override
  String? currentPid = 'omu-and-co';

  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle,
          bool showDetails = true,
          String messageBody = ''}) async =>
      fail('$e\n$s');

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// The Admin UI has no switch for a strategy that is off, so opening and saving one must leave it off.
void main() {
  late _Client client;

  setUp(() => client = _Client());

  for (final disabled in [true, false]) {
    test(
        'an application strategy that is ${disabled ? 'off' : 'on'} is opened and saved as that',
        () async {
      client.apiClient.disabled = disabled;
      final bloc = EditApplicationStrategyBloc(client,
          strategyId: 'ling', applicationId: 'chago');

      final editing = (await bloc.getStrategy('ling', 'chago')).toEditing();
      expect(editing.disabled, disabled);

      await bloc.addStrategy(editing.copy(name: 'lingling'));
      expect(client.apiClient.saved!['name'], 'lingling');
      expect(client.apiClient.saved!['disabled'], disabled);
    });

    test(
        'a portfolio strategy that is ${disabled ? 'off' : 'on'} is opened and saved as that',
        () async {
      client.apiClient.disabled = disabled;
      final bloc = EditPortfolioStrategyBloc(client,
          strategyId: 'orm', portfolioId: 'omu-and-co');

      final editing = (await bloc.getStrategy('orm', 'omu-and-co')).toEditing();
      expect(editing.disabled, disabled);

      await bloc.addStrategy(editing.copy(name: 'ormkorn'));
      expect(client.apiClient.saved!['name'], 'ormkorn');
      expect(client.apiClient.saved!['disabled'], disabled);
    });
  }
}
