import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:dio/dio.dart';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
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

class _Client implements ManagementRepositoryClientBloc {
  @override
  final ServerCapabilities identityProviders;

  _Client(bool decryptable) : identityProviders = _Providers(decryptable);

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Providers implements ServerCapabilities {
  @override
  final bool capabilityWebhookDecryption;

  _Providers(this.capabilityWebhookDecryption);

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Bloc implements SystemConfigBloc {
  @override
  final SystemConfigServiceApi systemConfigServiceApi;

  @override
  final ManagementRepositoryClientBloc mrClient;

  _Bloc(this.systemConfigServiceApi, [ManagementRepositoryClientBloc? client])
      : mrClient = client ?? _Client(true);

  @override
  void dispose() {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  test('a decrypted value lands in its own row when an earlier row is deleted while it is decrypted', () async {
    final api = _SlowDecrypt();
    final source = SystemConfigDataSource(
        'webhook.headers',
        true,
        {'chago': 'ENCRYPTED-TEXT', 'kwong': 'ENCRYPTED-TEXT', 'orm': 'plain', 'webhook.headers.encrypt': 'chago,kwong'},
        _Bloc(api));

    String valueOf(String key) =>
        source.rows.firstWhere((r) => r.key == key).value;

    final decrypting = source.decrypt(source.rows[1]); // kwong
    source.delete(source.rows[0]); // chago is deleted while kwong's request is in flight
    api.pending['kwong']!.complete(SystemConfigDecryptResult(result: 'ling-secret'));
    await decrypting;

    expect(valueOf('kwong'), 'ling-secret');
    expect(valueOf('orm'), 'plain');
    expect(source.sourceData, {
      'kwong': 'ling-secret',
      'orm': 'plain',
      'webhook.headers.encrypt': 'kwong',
      'webhook.headers.deleted': 'chago',
    });
  });

  test('a row deleted while it is decrypted stays deleted, and no other row changes', () async {
    final api = _SlowDecrypt();
    final source = SystemConfigDataSource('webhook.headers', true,
        {'fiona': 'ENCRYPTED-TEXT', 'uni': 'plain', 'webhook.headers.encrypt': 'fiona'}, _Bloc(api));

    final decrypting = source.decrypt(source.rows[0]); // fiona
    source.delete(source.rows[0]);
    api.pending['fiona']!.complete(SystemConfigDecryptResult(result: 'juad'));
    await decrypting;

    expect(source.rows.map((r) => r.value), ['plain']);
  });

  test('a value given to a cleared row isn\'t replaced by the one that was being decrypted', () async {
    final api = _SlowDecrypt();
    final source = SystemConfigDataSource('webhook.headers', true,
        {'fiona': 'ENCRYPTED-TEXT', 'webhook.headers.encrypt': 'fiona'}, _Bloc(api));

    final row = source.rows.single;
    final decrypting = source.decrypt(row);
    source.clear(row);
    source.setValue(row, 'new-token');
    api.pending['fiona']!.complete(SystemConfigDecryptResult(result: 'old-token'));
    await decrypting;

    expect(source.sourceData, {'fiona': 'new-token', 'webhook.headers.encrypt': ''});
  });

  test('nor when it is given the placeholder itself', () async {
    final api = _SlowDecrypt();
    final source = SystemConfigDataSource('webhook.headers', true,
        {'fiona': 'ENCRYPTED-TEXT', 'webhook.headers.encrypt': 'fiona'}, _Bloc(api));

    final row = source.rows.single;
    final decrypting = source.decrypt(row);
    source.clear(row);
    source.setValue(row, 'ENCRYPTED-TEXT');
    api.pending['fiona']!.complete(SystemConfigDecryptResult(result: 'old-token'));
    await decrypting;

    // it is no longer encrypted, so the old secret would be saved in plain text
    expect(source.sourceData, {'fiona': 'ENCRYPTED-TEXT', 'webhook.headers.encrypt': ''});
  });

  group('on the page', () {
    final l10n = lookupAppLocalizations(const Locale('en'));
    late _SlowDecrypt api;
    late SystemConfig field;
    late SystemConfigEncryptionController controller;
    late StateSetter redraw;
    late GlobalKey<FormState> form;

    /// what would be saved
    Map<String, String> saved() {
      controller.submit();
      return Map.of(field.value as Map<String, String>);
    }

    Future<void> open(WidgetTester tester, Map<String, dynamic> value,
        {bool decryptable = true}) async {
      api = _SlowDecrypt();
      form = GlobalKey();
      field = SystemConfig(key: 'h', version: 1, value: value, encrypted: true);
      controller = SystemConfigEncryptionController();
      await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: Form(key: form, child: BlocProvider<SystemConfigBloc>(
            creator: (_, _) => _Bloc(api, _Client(decryptable)),
            child: StatefulBuilder(builder: (context, setState) {
              redraw = setState;
              return SingleChildScrollView(
                child: SystemConfigEncryptableMapWidget(
                    field: field,
                    controller: controller,
                    keyHeaderName: 'Header',
                    valueHeaderName: 'Value',
                    defaultNewKeyName: 'X-Header',
                    defaultNewValueName: 'value'),
              );
            }),
          )),
        ),
      ));
    }

    Finder text(String shown) => find.widgetWithText(TextField, shown);

    testWidgets('a header is added, named and given a value', (tester) async {
      await open(tester, {'orm': 'plain'});
      await tester.tap(find.text(l10n.addRowButton('Header')));
      await tester.pump();
      await tester.enterText(text('X-Header'), 'juad');
      await tester.enterText(text('value'), 'tofu');
      await tester.pump();

      expect(saved(), {'orm': 'plain', 'juad': 'tofu', 'h.encrypt': ''});
    });

    testWidgets('spaces around a name are dropped, as the server wouldn\'t encrypt it with them', (tester) async {
      await open(tester, {'orm': 'secret', 'juad': 'plain'});
      await tester.enterText(text('orm'), 'X-Key ');
      await tester.pump();
      await tester.tap(find.text(l10n.encryptAction).last);
      await tester.pump();
      expect(saved(), {'juad': 'plain', 'X-Key': 'secret', 'h.encrypt': 'X-Key', 'h.deleted': 'orm'});

      await tester.enterText(text('juad'), 'X-Key');
      await tester.pump();
      expect(form.currentState!.validate(), isFalse);
    });

    testWidgets('typing a name past another header\'s leaves that one alone', (tester) async {
      await open(tester, {'a': 'one', 'b': 'two'});
      await tester.enterText(text('b'), 'a');
      await tester.enterText(text('a').last, 'ab');
      await tester.pump();
      expect(saved(), {'a': 'one', 'ab': 'two', 'h.encrypt': '', 'h.deleted': 'b'});
    });

    testWidgets('a deleted header is removed, unless one of its name is added again', (tester) async {
      await open(tester, {'X-Header': 'old', 'orm': 'plain'});
      await tester.tap(find.text(l10n.delete).first);
      await tester.pump();
      expect(saved(), {'orm': 'plain', 'h.encrypt': '', 'h.deleted': 'X-Header'});

      await tester.tap(find.text(l10n.addRowButton('Header')));
      await tester.pump();
      expect(saved(), {'orm': 'plain', 'X-Header': 'value', 'h.encrypt': ''});
    });

    testWidgets('an encrypted header can\'t be edited until it is cleared, which is saved', (tester) async {
      await open(tester, {'uni': 'ENCRYPTED-TEXT', 'h.encrypt': 'uni'}, decryptable: false);
      expect(tester.widget<TextField>(text('uni')).enabled, isFalse);
      expect(tester.widget<TextField>(text('ENCRYPTED-TEXT')).enabled, isFalse);
      expect(find.text(l10n.decryptAction), findsNothing);
      expect(saved(), {'uni': 'ENCRYPTED-TEXT', 'h.encrypt': 'uni'});

      await tester.tap(find.text(l10n.clearAction));
      await tester.pump();
      expect(saved(), {'uni': '', 'h.encrypt': ''});
      await tester.enterText(find.byType(TextField).last, 'new');
      await tester.pump();
      await tester.tap(find.text(l10n.encryptAction));
      await tester.pump();
      expect(find.text('new'), findsNothing);
      expect(saved(), {'uni': 'new', 'h.encrypt': 'uni'});

      await tester.tap(find.text(l10n.showAction));
      await tester.pump();
      expect(text('new'), findsOneWidget);
    });

    testWidgets('typing a name through a secret header\'s leaves the secret alone', (tester) async {
      await open(tester, {'X-Api-Key': 'ENCRYPTED-TEXT', 'h.encrypt': 'X-Api-Key'});
      await tester.tap(find.text(l10n.addRowButton('Header')));
      await tester.pump();
      await tester.enterText(text('X-Header'), 'X-Api-Key');
      await tester.pump();
      expect(tester.widget<TextField>(text('X-Api-Key').last).enabled, isTrue);
      expect(find.text(l10n.tableNameRepeated), findsNWidgets(2));
      expect(form.currentState!.validate(), isFalse);

      await tester.enterText(text('X-Api-Key').last, 'X-Api-Key-2');
      await tester.pump();
      expect(form.currentState!.validate(), isTrue);
      expect(saved(), {'X-Api-Key': 'ENCRYPTED-TEXT', 'X-Api-Key-2': 'value', 'h.encrypt': 'X-Api-Key'});
    });

    testWidgets('a decrypted value is what is saved, encrypted again', (tester) async {
      await open(tester, {'uni': 'ENCRYPTED-TEXT', 'h.encrypt': 'uni'});
      await tester.tap(find.text(l10n.decryptAction));
      api.pending['uni']!.complete(SystemConfigDecryptResult(result: 'secret'));
      await tester.pumpAndSettle();
      expect(text('secret'), findsOneWidget);
      expect(saved(), {'uni': 'secret', 'h.encrypt': 'uni'});

      await tester.tap(find.text(l10n.hideAction));
      await tester.pump();
      expect(text('secret'), findsNothing);
      expect(saved(), {'uni': 'secret', 'h.encrypt': 'uni'});
    });

    testWidgets('changes are kept when the page is drawn again, and replaced by what is loaded after saving', (tester) async {
      await open(tester, {'uni': 'plain', 'orm': 'plain-2'});
      await tester.enterText(text('plain'), 'changed');
      await tester.tap(find.text(l10n.delete).first); // orm
      await tester.pump();
      redraw(() {});
      await tester.pump();
      expect(text('changed'), findsOneWidget);
      expect(saved(), {'uni': 'changed', 'h.encrypt': '', 'h.deleted': 'orm'});

      field = SystemConfig(key: 'h', version: 2, value: {'uni': 'changed'}, encrypted: true);
      redraw(() {});
      await tester.pump();
      expect(saved(), {'uni': 'changed', 'h.encrypt': ''});
    });
  });
}
