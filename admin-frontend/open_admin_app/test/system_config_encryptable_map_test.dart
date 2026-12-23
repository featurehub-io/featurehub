import 'dart:async';

import 'package:dio/dio.dart';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/systemconfig/system_config_encryptable_map.dart';
import 'package:open_admin_app/widgets/systemconfig/systemconfig_bloc.dart';

/// Answers each decrypt with a future the test completes when it chooses.
class _SlowDecrypt implements SystemConfigServiceApi {
  final pending = <String, Completer<SystemConfigDecryptResult>>{};

  @override
  Future<SystemConfigDecryptResult> decryptSystemConfig(String key, {Options? options, String? mapKey}) {
    return (pending[mapKey!] = Completer<SystemConfigDecryptResult>()).future;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Bloc implements SystemConfigBloc {
  @override
  final SystemConfigServiceApi systemConfigServiceApi;

  _Bloc(this.systemConfigServiceApi);

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  test('a decrypted value lands in its own row when an earlier row is deleted while it is decrypted', () async {
    final api = _SlowDecrypt();
    final l10n = lookupAppLocalizations(const Locale('en'));
    final source = SystemConfigDataSource(
        'webhook.headers',
        true,
        {'chago': 'ENCRYPTED-TEXT', 'kwong': 'ENCRYPTED-TEXT', 'orm': 'plain', 'webhook.headers.encrypt': 'chago,kwong'},
        'key',
        'value',
        _Bloc(api),
        l10n);

    String valueOf(String key) =>
        source.rows.firstWhere((r) => r.getCells()[0].value == key).getCells()[1].value as String;

    final decrypting = source.decrypt(1); // kwong
    source.rows.removeAt(0); // chago is deleted while kwong's request is in flight
    api.pending['kwong']!.complete(SystemConfigDecryptResult(result: 'ling-secret'));
    await decrypting;

    expect(valueOf('kwong'), 'ling-secret');
    expect(valueOf('orm'), 'plain');
    expect(source.encryptedRows, isNot(contains('kwong')));
    expect(source.encryptedRows, contains('chago'));
  });

  test('a row deleted while it is decrypted stays deleted, and no other row changes', () async {
    final api = _SlowDecrypt();
    final source = SystemConfigDataSource('webhook.headers', true,
        {'fiona': 'ENCRYPTED-TEXT', 'uni': 'plain', 'webhook.headers.encrypt': 'fiona'}, 'key', 'value', _Bloc(api),
        lookupAppLocalizations(const Locale('en')));

    final decrypting = source.decrypt(0); // fiona
    source.rows.removeAt(0);
    api.pending['fiona']!.complete(SystemConfigDecryptResult(result: 'juad'));
    await decrypting;

    expect(source.rows.map((r) => r.getCells()[1].value), ['plain']);
  });
}
