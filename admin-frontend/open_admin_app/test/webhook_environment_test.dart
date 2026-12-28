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
  var sent = <WebhookSummaryItem>[];
  WebhookDetail? detail;

  @override
  dynamic noSuchMethod(Invocation invocation) => switch (invocation.memberName) {
        #listWebhooks => Future.value(WebhookSummary(max: sent.length, results: sent)),
        #getWebhookDetails => detail == null
            ? Future<WebhookDetail>.error('chago ate it')
            : Future.value(detail!),
        _ => super.noSuchMethod(invocation),
      };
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
  final webhookApi = _FakeWebhookApi();
  final overlay = BehaviorSubject<WidgetBuilder?>.seeded(null);
  final errors = <Object>[];

  @override
  StreamValley get streamValley => valley;
  @override
  EnvironmentServiceApi get environmentServiceApi => environmentApi;
  @override
  WebhookServiceApi get webhookServiceApi => webhookApi;
  @override
  void addOverlay(WidgetBuilder builder) => overlay.add(builder);
  @override
  void removeOverlay() => overlay.add(null);
  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName == #dialogError) {
      errors.add(invocation.positionalArguments.first);
      return Future<void>.value();
    }
    return super.noSuchMethod(invocation);
  }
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

  group('the details of a webhook that was sent', () {
    Future<void> openDetails(WidgetTester tester) async {
      client.webhookApi.sent = [
        WebhookSummaryItem(id: 'w1', method: 'POST', status: 200, type: 'webhook-environment-result-v1',
            whenSent: DateTime.utc(2026, 12, 28))
      ];
      client.valley.types.add([_webhook, _other]);
      await open(tester);
      await tester.ensureVisible(find.byTooltip('View webhook details'));
      await tester.tap(find.byTooltip('View webhook details'));
      await tester.pumpAndSettle();
    }

    testWidgets('are taken away when they are closed, so they no longer have the keyboard', (tester) async {
      client.webhookApi.detail = WebhookDetail(method: 'POST', status: 200, result: '',
          sourceSystem: 'featurehub', whenSent: DateTime.utc(2026, 12, 28), content: 'kwong pastry',
          deliveredDataCloudEventType: 'enriched', cloudEventType: 'webhook');
      await openDetails(tester);
      final dialog = client.overlay.value!;

      await tester.pumpWidget(MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Scaffold(body: Builder(builder: dialog))));
      expect(find.text('kwong pastry'), findsOneWidget);
      await tester.tap(find.text('Close'));
      expect(client.overlay.value, isNull);
    });

    testWidgets('that cannot be read say so, and leave nothing over the page', (tester) async {
      await openDetails(tester);
      expect(client.errors, ['chago ate it']);
      expect(client.overlay.value, isNull);
    });
  });

  group('saving an integration\'s settings', () {
    late _NewerEnvironmentApi api;
    late WebhookEnvironmentBloc bloc;
    const settings = {'webhook.features.endpoint': 'https://ling.example'};

    setUp(() {
      client.environmentApi = api = _NewerEnvironmentApi();
      bloc = WebhookEnvironmentBloc(client, [_environment], 'a1');
      addTearDown(bloc.dispose);
    });

    test('over the latest sends the version it has now, not the page\'s older one, and only those settings', () async {
      await bloc.updateLatestWebhookSettings(_environment, settings);
      expect(api.sent.single.version, 3);
      expect(api.sent.single.webhookEnvironmentInfo, settings);
    });

    test('otherwise sends the page\'s version, so that it is refused if that is old', () async {
      await bloc.updateWebhookSettings(_environment, settings);
      expect(api.sent.single.version, 1);
      expect(api.sent.single.webhookEnvironmentInfo, settings);
    });
  });
}
