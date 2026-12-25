import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_env_bloc.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_environment_widget.dart';
import 'package:rxdart/rxdart.dart';

final _webhook = WebhookTypeDetail(
    messageType: 'webhook-environment-result-v1',
    description: 'Webhook: Feature updates',
    envPrefix: 'webhook.features');
final _other = WebhookTypeDetail(
    messageType: 'integration/chago-v1',
    description: 'Tell Chago',
    envPrefix: 'integration.chago');
final _environment = Environment(
    id: 'e1', name: 'Kwong Pastry', version: 1, applicationId: 'a1');

class _FakeValley implements StreamValley {
  final types = BehaviorSubject<List<WebhookTypeDetail>?>.seeded(null);

  @override
  Stream<List<WebhookTypeDetail>?> get webhookTypeStream => types.stream;
  @override
  WebhookTypeDetail? get firstWebhookType => types.value?.first;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _FakeEnvironmentApi implements EnvironmentServiceApi {
  @override
  dynamic noSuchMethod(Invocation invocation) =>
      invocation.memberName == #getEnvironment
          ? Future.value(_environment)
          : super.noSuchMethod(invocation);
}

class _FakeWebhookApi implements WebhookServiceApi {
  @override
  dynamic noSuchMethod(Invocation invocation) =>
      invocation.memberName == #listWebhooks
          ? Future.value(WebhookSummary(max: 0, results: []))
          : super.noSuchMethod(invocation);
}

// the environment as it is now, at a later version than the page has, and the updates sent
class _NewerEnvironmentApi implements EnvironmentServiceApi {
  final sent = <UpdateEnvironmentV2>[];

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName == #getEnvironment) {
      return Future.value(Environment(
          id: 'e1', name: 'Kwong Pastry', version: 3, applicationId: 'a1',
          webhookEnvironmentInfo: {'integration.chago.url': 'https://chago.example'}));
    }
    if (invocation.memberName == #updateEnvironmentOnApplication) {
      sent.add(invocation.positionalArguments[1] as UpdateEnvironmentV2);
      return Future.value(Environment(
          id: 'e1', name: 'Kwong Pastry', version: 4, applicationId: 'a1'));
    }
    return super.noSuchMethod(invocation);
  }
}

class _FakeClient implements ManagementRepositoryClientBloc {
  final valley = _FakeValley();
  EnvironmentServiceApi environmentApi = _FakeEnvironmentApi();

  @override
  StreamValley get streamValley => valley;
  @override
  EnvironmentServiceApi get environmentServiceApi => environmentApi;
  @override
  WebhookServiceApi get webhookServiceApi => _FakeWebhookApi();
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  late _FakeClient client;

  setUp(() => client = _FakeClient());

  Future<void> open(WidgetTester tester) async {
    await tester.pumpWidget(MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
          body: SingleChildScrollView(
              child: BlocProvider<WebhookEnvironmentBloc>(
                  creator: (_, _) =>
                      WebhookEnvironmentBloc(client, [_environment], 'a1'),
                  child: const WebhookEnvironment()))),
    ));
    await tester.pumpAndSettle();
  }

  WebhookTypeDetail? selected(WidgetTester tester) => tester
      .widget<DropdownButton<WebhookTypeDetail>>(
          find.byType(DropdownButton<WebhookTypeDetail>))
      .value;

  testWidgets('types that are already loaded: the first is selected',
      (tester) async {
    client.valley.types.add([_webhook, _other]);
    await open(tester);

    expect(selected(tester), _webhook);
    expect(find.text('HTTP Code'), findsOneWidget);
  });

  testWidgets('types that load after the page is drawn: the first is selected',
      (tester) async {
    await open(tester);
    expect(find.text('HTTP Code'), findsNothing);

    client.valley.types.add([_webhook, _other]);
    await tester.pumpAndSettle();

    expect(selected(tester), _webhook);
    expect(find.text('HTTP Code'), findsOneWidget);
  });

  testWidgets('a type someone chose is kept when the types load again',
      (tester) async {
    client.valley.types.add([_webhook, _other]);
    await open(tester);

    await tester.tap(find.byType(DropdownButton<WebhookTypeDetail>));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Tell Chago').last);
    await tester.pumpAndSettle();
    expect(selected(tester), _other);
    expect(find.text('HTTP Code'), findsNothing);

    client.valley.types.add([_webhook, _other]);
    await tester.pumpAndSettle();
    expect(selected(tester), _other);
  });

  test('saving one webhook\'s settings sends the version it read them at, not the page\'s older one', () async {
    final api = _NewerEnvironmentApi();
    client.environmentApi = api;
    final bloc = WebhookEnvironmentBloc(client, [_environment], 'a1');

    await bloc.updateEnvironmentWithWebhookData(
        _environment, {'webhook.features.url': 'https://ling.example'}, 'webhook.features');

    expect(api.sent.single.version, 3);
    expect(api.sent.single.webhookEnvironmentInfo, {
      'integration.chago.url': 'https://chago.example',
      'webhook.features.url': 'https://ling.example'
    });
  });
}
