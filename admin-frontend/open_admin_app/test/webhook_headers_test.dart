import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_en.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_configuration_widget.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_env_bloc.dart';

import 'labelled_checkbox_semantics.dart';

class _Providers implements ServerCapabilities {
  @override
  bool get capabilityWebhookEncryption => true;
  @override
  bool get capabilityWebhookDecryption => true;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final ServerCapabilities identityProviders = _Providers();
  final errors = <Object?>[];
  @override
  void addSnackbar(Widget? content) {}
  @override
  Future<void> dialogError(Object? e, StackTrace? s,
      {String? messageTitle, bool showDetails = true, String messageBody = ''}) async {
    errors.add(e);
  }
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Bloc implements WebhookEnvironmentBloc {
  @override
  final _Client mrBloc = _Client();
  Map<String, String>? saved;

  Object? refusal;

  @override
  Future<void> updateWebhookSettings(Environment env, Map<String, String> settings) async {
    if (refusal != null) throw refusal!;
    saved = settings;
  }
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

const _headers = 'webhook.features.headers.';

void main() {
  late _Bloc bloc;

  /// opens the page with these headers, 'secret' ones being encrypted
  Future<void> open(WidgetTester tester, Map<String, String> headers,
      {String encrypt = '', Map<String, String> others = const {}}) async {
    bloc = _Bloc();
    final environment = Environment(
        id: 'e1',
        name: 'Kwong Pastry',
        version: 1,
        applicationId: 'a1',
        webhookEnvironmentInfo: {
          'webhook.features.enabled': 'true',
          'webhook.features.endpoint': 'https://ling.example',
          'webhook.features.encrypt': encrypt,
          for (final h in headers.entries) '$_headers${h.key}': h.value,
          ...others,
        });
    await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
            body: SingleChildScrollView(
                child: WebhookConfiguration(
                    environment,
                    WebhookTypeDetail(
                        messageType: 'm',
                        description: 'd',
                        envPrefix: 'webhook.features'),
                    bloc)))));
  }

  /// the headers sent when it is saved, by their names
  Future<Map<String, String>> save(WidgetTester tester) async {
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    return {
      for (final e in bloc.saved!.entries)
        if (e.key.startsWith(_headers))
          e.key.substring(_headers.length): e.value
    };
  }

  Finder field(String shown) => find.widgetWithText(TextField, shown);

  testWidgets('headers are shown, added, changed and saved', (tester) async {
    await open(tester, {'X-Orm': 'laksa'});
    await tester.enterText(field('laksa'), 'ramen');
    await tester.tap(find.text('Add HTTP Header'));
    await tester.tap(find.text('Add HTTP Header'));
    await tester.pump();
    await tester.enterText(field('X-NewHeader'), 'X-Juad');
    await tester.pump();

    expect(await save(tester),
        {'X-Orm': 'ramen', 'X-Juad': 'value', 'X-NewHeader-2': 'value'});
    expect(bloc.saved!['webhook.features.endpoint'], 'https://ling.example');
  });

  testWidgets('what the page read of other integrations is not sent, as it may have changed since', (tester) async {
    await open(tester, {'X-Orm': 'laksa'}, others: {
      'integration.slack.channel_name': 'C-OLD-TOFU',
      'integration.slack.token': 'ENCRYPTED-TEXT',
      'integration.slack.encrypt': 'integration.slack.token',
      // begins as this one's do, but isn't this one's
      'webhook.features-chago.endpoint': 'https://chago.example',
    });
    await save(tester);
    expect(bloc.saved, {
      'webhook.features.enabled': 'true',
      'webhook.features.endpoint': 'https://ling.example',
      'webhook.features.headers.X-Orm': 'laksa',
      'webhook.features.encrypt': '',
    });
  });

  testWidgets('a save that is refused keeps what was typed, and Cancel goes back to what is stored', (tester) async {
    await open(tester, {'X-Orm': 'laksa'});
    bloc.refusal = 'keep silent';
    await tester.enterText(field('laksa'), 'ramen');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(bloc.mrBloc.errors, ['keep silent']);
    expect(field('ramen'), findsOneWidget);

    await tester.tap(find.text('Cancel'));
    await tester.pumpAndSettle();
    expect(field('laksa'), findsOneWidget);
  });

  testWidgets('a renamed header no longer goes by its old name', (tester) async {
    await open(tester, {'X-Orm': 'laksa'});
    await tester.enterText(field('X-Orm'), 'X-Juad');
    await tester.pump();
    // the server adds what it is sent to what it has, less what is marked as deleted
    expect(await save(tester), {'X-Juad': 'laksa', 'X-Orm.deleted': ''});
  });

  testWidgets('a header deleted and then added again is kept', (tester) async {
    await open(tester, {'X-NewHeader': 'laksa', 'X-Orm': 'ramen'});
    await tester.tap(find.byTooltip('Remove HTTP header').first);
    await tester.pump();
    expect(await save(tester), {'X-Orm': 'ramen', 'X-NewHeader.deleted': ''});

    await tester.tap(find.text('Add HTTP Header'));
    await tester.pump();
    expect(await save(tester), {'X-Orm': 'ramen', 'X-NewHeader': 'value'});
  });

  testWidgets('a header is encrypted by its name, also when renamed', (tester) async {
    await open(tester, {'X-Orm': 'laksa'});
    await tester.tap(find.byWidgetPredicate(
        (w) => w is Checkbox && w.semanticLabel == 'Encrypt X-Orm'));
    await tester.pump();
    await tester.enterText(field('X-Orm'), 'X-Juad');
    await tester.pump();
    await save(tester);
    expect(bloc.saved!['webhook.features.encrypt'], 'webhook.features.headers.X-Juad');
  });

  testWidgets('spaces around a name are dropped, as the server wouldn\'t encrypt it with them', (tester) async {
    await open(tester, {'X-Orm': 'laksa', 'X-Juad': 'ramen', 'X-Tofu ': 'silken'});
    for (final name in ['X-Orm', 'X-Tofu ']) {
      await tester.tap(find.byWidgetPredicate(
          (w) => w is Checkbox && w.semanticLabel == 'Encrypt $name'));
      await tester.pump();
    }
    await tester.enterText(field('X-Orm'), ' X-Key ');
    await tester.pump();
    expect(await save(tester), {
      'X-Key': 'laksa',
      'X-Juad': 'ramen',
      'X-Tofu': 'silken',
      'X-Orm.deleted': '',
      'X-Tofu .deleted': '',
    });
    expect(bloc.saved!['webhook.features.encrypt'],
        'webhook.features.headers.X-Key,webhook.features.headers.X-Tofu');

    bloc.saved = null;
    await tester.enterText(field('X-Juad'), 'X-Key');
    await tester.pump();
    expect(find.text(AppLocalizationsEn().tableNameRepeated), findsWidgets);
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(bloc.saved, isNull);
  });

  testWidgets('a secret stored with a space before its name keeps it', (tester) async {
    const encrypt = 'webhook.features.headers. X-Orm';
    await open(tester, {' X-Orm': 'ENCRYPTED-TEXT'}, encrypt: encrypt);
    expect(await save(tester), {' X-Orm': 'ENCRYPTED-TEXT'});
    expect(bloc.saved!['webhook.features.encrypt'], encrypt);
  });

  testWidgets('an encrypted header can only be cleared or removed', (tester) async {
    await open(tester, {'X-Orm': 'ENCRYPTED-TEXT'},
        encrypt: 'webhook.features.headers.X-Orm');
    expect(tester.widget<TextField>(field('X-Orm')).enabled, isFalse);
    expect(tester.widget<TextField>(field('ENCRYPTED-TEXT')).enabled, isFalse);
    expect(await save(tester), {'X-Orm': 'ENCRYPTED-TEXT'});
    expect(bloc.saved!['webhook.features.encrypt'], 'webhook.features.headers.X-Orm');

    await tester.tap(find.byTooltip('Clear HTTP header'));
    await tester.pump();
    await tester.enterText(field('value'), 'ramen');
    await tester.pump();
    expect(await save(tester), {'X-Orm': 'ramen'});
    expect(bloc.saved!['webhook.features.encrypt'], '');
  });

  testWidgets('typing a name through a secret header\'s leaves the secret alone', (tester) async {
    await open(tester, {'Auth': 'ENCRYPTED-TEXT'},
        encrypt: 'webhook.features.endpoint,webhook.features.headers.Auth');
    await tester.tap(find.text('Add HTTP Header'));
    await tester.pump();
    for (final (from, to) in [('X-NewHeader', 'Auth'), ('Auth', 'Autho'), ('Autho', 'Authorization')]) {
      await tester.enterText(field(from).last, to);
      await tester.pump();
    }
    expect(await save(tester), {'Auth': 'ENCRYPTED-TEXT', 'Authorization': 'value'});
    expect(bloc.saved!['webhook.features.encrypt'],
        'webhook.features.endpoint,webhook.features.headers.Auth');
  });

  testWidgets('a header stored with an encoded name keeps it, and its secret, until it is renamed',
      (tester) async {
    const encrypt = 'webhook.features.headers.X%41';
    await open(tester, {'X%41': 'ENCRYPTED-TEXT'}, encrypt: encrypt);
    expect(field('XA'), findsOneWidget);
    expect(await save(tester), {'X%41': 'ENCRYPTED-TEXT'});
    expect(bloc.saved!['webhook.features.encrypt'], encrypt);

    await tester.tap(find.byTooltip('Clear HTTP header'));
    await tester.pump();
    await tester.enterText(field('XA'), 'X-B');
    await tester.pump();
    expect(await save(tester), {'X-B': 'value', 'X%41.deleted': ''});
  });

  testWidgets('a name can\'t be what another header is stored by', (tester) async {
    await open(tester, {'X%41': 'laksa', 'X-Juad': 'ramen'});
    await tester.enterText(field('X-Juad'), 'X%41');
    await tester.pump();
    expect(find.text(AppLocalizationsEn().tableNameRepeated), findsWidgets);
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(bloc.saved, isNull);
  });

  testWidgets('a name that is empty or repeated says so, and isn\'t saved', (tester) async {
    await open(tester, {'X-Orm': 'laksa', 'X-Juad': 'ramen'});
    for (final (name, error) in [
      ('X-Orm', AppLocalizationsEn().tableNameRepeated),
      (' ', AppLocalizationsEn().tableNameRequired),
    ]) {
      await tester.enterText(find.byType(TextField).at(3), name);
      await tester.pump();
      expect(find.text(error), findsWidgets);
      await tester.tap(find.text('Save'));
      await tester.pumpAndSettle();
      expect(bloc.saved, isNull);
    }
    await tester.enterText(find.byType(TextField).at(3), 'X-Kwong');
    await tester.pump();
    expect(await save(tester), {'X-Orm': 'laksa', 'X-Kwong': 'ramen', 'X-Juad.deleted': ''});
  });

  testWidgets('showing encrypted values isn\'t offered once there are none', (tester) async {
    await open(tester, {'X-Orm': 'ENCRYPTED-TEXT'},
        encrypt: 'webhook.features.headers.X-Orm');
    expect(find.text('Show encrypted values'), findsOneWidget);
    await tester.tap(find.byTooltip('Clear HTTP header'));
    await tester.pump();
    expect(find.text('Show encrypted values'), findsNothing);
  });

  testWidgets('a value with a % in it is shown', (tester) async {
    await open(tester, {'X-Orm': '50% off'});
    expect(field('50% off'), findsOneWidget);
    expect(await save(tester), {'X-Orm': '50% off'});
  });

  testWidgets('the Enabled and Encrypt URL checkboxes have their labels as their names, and do not cover the rest',
      (tester) async {
    final handle = tester.ensureSemantics();
    await open(tester, {});
    expectLabelledCheckbox(tester, 'Enabled');
    expectLabelledCheckbox(tester, 'Encrypt URL');
    handle.dispose();
  });
}
