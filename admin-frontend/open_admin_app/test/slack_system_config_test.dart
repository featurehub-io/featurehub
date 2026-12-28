import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/systemconfig/slack/slack_system_config_widget.dart';
import 'package:open_admin_app/widgets/systemconfig/systemconfig_bloc.dart';

import 'labelled_checkbox_semantics.dart';

// The system's Slack configuration, before Slack has been set up.

class _ConfigApi implements SystemConfigServiceApi {
  // the site that connects to Slack for them, if there is one
  String? knownSite;
  final saved = <UpdatedSystemConfig>[];

  // as the server does, what was saved is sent back, but not a secret
  SystemConfig _config(String key, {bool encrypted = false, Object? otherwise}) {
    final stored = saved.where((c) => c.key == key).lastOrNull;
    return SystemConfig(
        key: key,
        version: stored == null ? -1 : 1,
        encrypted: encrypted,
        value: stored == null ? otherwise : (encrypted ? 'ENCRYPTED-TEXT' : stored.value));
  }

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName == #getSystemConfig) {
      return Future.value(SystemConfigs(configs: [
        _config('slack.enabled', otherwise: false),
        _config('slack.bearerToken', encrypted: true),
        _config('slack.defaultChannel'),
        if (knownSite != null) _config('knownsite.url', otherwise: knownSite),
      ]));
    }
    if (invocation.memberName == #createOrUpdateSystemConfigs) {
      saved.addAll((invocation.positionalArguments[0] as UpdatedSystemConfigs).configs);
      return Future.value(SystemConfigs(configs: []));
    }
    return super.noSuchMethod(invocation);
  }
}

class _Capabilities implements ServerCapabilities {
  @override
  bool get capabilityWebhookEncryption => true;
  @override
  bool get capabilityWebhookDecryption => false;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  ServerCapabilities get identityProviders => _Capabilities();
  @override
  void addSnackbar(Widget? content) {}
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _ConfigBloc implements SystemConfigBloc {
  @override
  final _ConfigApi systemConfigServiceApi = _ConfigApi();
  @override
  final ManagementRepositoryClientBloc mrClient = _Client();
  @override
  void dispose() {}
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  late _ConfigBloc bloc;
  setUp(() => bloc = _ConfigBloc());

  Future<void> open(WidgetTester tester) async {
    await tester.binding.setSurfaceSize(const Size(1600, 1000));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
            body: SingleChildScrollView(
                child: BlocProvider<SystemConfigBloc>(
                    creator: (_, _) => bloc,
                    child: const SlackSystemConfigWidget(knownConfigs: []))))));
    await tester.pumpAndSettle();
  }

  testWidgets('Slack is enabled in the same save as its token and channel', (tester) async {
    await open(tester);
    expect(find.text('Enable Slack'), findsOneWidget);

    await tester.tap(find.byType(Checkbox));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextFormField).last, 'C-LINGORM');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(bloc.systemConfigServiceApi.saved, isEmpty, reason: 'it needs a token');

    await tester.enterText(find.byType(TextFormField).first, 'xoxb-always-wonder');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect({for (final c in bloc.systemConfigServiceApi.saved) c.key: c.value}, {
      'slack.enabled': true,
      'slack.bearerToken': 'xoxb-always-wonder',
      'slack.defaultChannel': 'C-LINGORM',
    });
  });

  testWidgets('the checkbox has its label as its name, and does not cover the rest', (tester) async {
    final handle = tester.ensureSemantics();
    await open(tester);
    expectLabelledCheckbox(tester, 'Enable Slack');
    handle.dispose();
  });

  testWidgets('it is not offered before connecting, where the token comes from the "Connect to Slack" button',
      (tester) async {
    bloc.systemConfigServiceApi.knownSite = 'https://omu.example';
    await open(tester);
    expect(find.text('Connect to Slack'), findsOneWidget);
    expect(find.text('Enable Slack'), findsNothing);
  });
}
