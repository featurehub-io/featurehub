import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/apps/webhook/slack_panel_widget.dart';
import 'package:open_admin_app/widgets/apps/webhook/track_events_panel_widget.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_env_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

import 'labelled_checkbox_semantics.dart';

// The Slack settings of an environment, and the delivery status of its messages below them.

final _slack = WebhookTypeDetail(
    messageType: 'integration/slack-v1', description: 'Slack', envPrefix: 'integration.slack');

Environment _environment(String id, Map<String, String> info) => Environment(
    id: id, name: id, version: 1, applicationId: 'a-omu', webhookEnvironmentInfo: info);

class _Valley implements StreamValley {
  @override
  Stream<List<WebhookTypeDetail>?> get webhookTypeStream => Stream.value([_slack]);
  @override
  WebhookTypeDetail? get firstWebhookType => _slack;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _EnvironmentApi implements EnvironmentServiceApi {
  // the answer to the save. Late, so that it is made in the test's own zone, whose clock it then runs on
  late final save = Completer<Environment>();
  final sent = <UpdateEnvironmentV2>[];

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName == #getEnvironment) {
      return Future.value(_environment(invocation.positionalArguments[0] as String, {}));
    }
    if (invocation.memberName == #updateEnvironmentOnApplication) {
      sent.add(invocation.positionalArguments[1] as UpdateEnvironmentV2);
      return save.future;
    }
    return super.noSuchMethod(invocation);
  }
}

/// has [total] messages for every environment, each saying which it is, and notes which pages it is asked for
class _TrackEventsApi implements TrackEventsServiceApi {
  int total = 0;
  bool failing = false;
  final asked = <String>[];
  // when set, the answers wait for it
  Completer<void>? hold;

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName != #getTrackedEvents) return super.noSuchMethod(invocation);
    final [String env, _, int page, int pageSize, String type] = invocation.positionalArguments;
    asked.add('$env/$type/$page');
    return _answer(env, page, pageSize, failing, hold);
  }

  Future<TrackEventsSummary> _answer(String env, int page, int size, bool fail, Completer<void>? hold) async {
    await hold?.future;
    if (fail) throw ApiException(503, 'keep silent');
    return TrackEventsSummary(count: total, items: [
      for (var i = page * size; i < total && i < (page + 1) * size; i++)
        TrackEventsSummaryItem(id: '$env-$i', whenSent: DateTime.utc(2026, 12, 28))
    ]);
  }
}

class _Client implements ManagementRepositoryClientBloc {
  final environmentApi = _EnvironmentApi();
  final trackEventsApi = _TrackEventsApi();
  final said = <String>[];
  final errors = <Object?>[];

  @override
  final StreamValley streamValley = _Valley();
  @override
  EnvironmentServiceApi get environmentServiceApi => environmentApi;
  @override
  TrackEventsServiceApi get trackEventsServiceApi => trackEventsApi;
  @override
  void addSnackbar(Widget? content) => said.add((content as Text).data!);
  @override
  Future<void> dialogError(Object? e, StackTrace? s,
      {String? messageTitle, bool showDetails = true, String messageBody = ''}) async {
    errors.add(e);
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  late _Client client;
  late WebhookEnvironmentBloc bloc;

  setUp(() {
    client = _Client();
    bloc = WebhookEnvironmentBloc(client, [], 'a-omu');
    addTearDown(bloc.dispose);
  });

  Future<void> show(WidgetTester tester, Widget child) async {
    await tester.binding.setSurfaceSize(const Size(1600, 1000));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(body: SingleChildScrollView(child: child))));
  }

  group('saving the settings', () {
    late Environment pastry;

    Future<void> enableAndSave(WidgetTester tester) async {
      pastry = _environment('e-pastry', {'integration.slack.enabled': 'false'});
      await show(tester, SlackPanelWidget(EnvironmentAndWebhookType(_slack, pastry), bloc));
      await tester.pumpAndSettle();
      await tester.tap(find.byType(Checkbox));
      await tester.enterText(find.byType(TextFormField), 'C-LINGORM');
      await tester.tap(find.text('Save'));
      await tester.pumpAndSettle();
    }

    testWidgets('it says that they were updated once they are', (tester) async {
      await enableAndSave(tester);

      expect(client.environmentApi.sent.single.webhookEnvironmentInfo, {
        'integration.slack.enabled': 'true',
        'integration.slack.token': '',
        'integration.slack.channel_name': 'C-LINGORM',
        'integration.slack.encrypt': 'integration.slack.token',
      });
      expect(client.said, isEmpty, reason: 'the server has not answered yet');

      client.environmentApi.save.complete(pastry);
      await tester.pumpAndSettle();
      expect(client.said, ['Slack settings have been updated']);
      expect(client.errors, isEmpty);
    });

    testWidgets('what the page read of other integrations is not sent, as it may have changed since', (tester) async {
      await show(tester, SlackPanelWidget(EnvironmentAndWebhookType(_slack, _environment('e-pastry', {
        'webhook.features.endpoint': 'https://old-tofu.example',
        'webhook.features.headers.X-Orm': 'ENCRYPTED-TEXT',
        'webhook.features.encrypt': 'webhook.features.headers.X-Orm',
        // begins as Slack's do, but isn't Slack's
        'integration.slack-chago.token': 'keep silent',
        'integration.slack.channel_name': 'C-LINGORM',
      })), bloc));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Save'));
      await tester.pumpAndSettle();

      expect(client.environmentApi.sent.single.webhookEnvironmentInfo, {
        'integration.slack.enabled': 'false',
        'integration.slack.token': '',
        'integration.slack.channel_name': 'C-LINGORM',
        'integration.slack.encrypt': 'integration.slack.token',
      });
    });

    testWidgets('a save that fails shows the error, and leaves what was typed and the environment alone',
        (tester) async {
      await enableAndSave(tester);
      final refused = ApiException(409, 'tofu');
      client.environmentApi.save.completeError(refused);
      await tester.pumpAndSettle();

      expect(client.said, isEmpty);
      expect(client.errors, [refused]);
      expect(find.text('C-LINGORM'), findsOneWidget);
      expect(tester.widget<Checkbox>(find.byType(Checkbox)).value, isTrue);
      expect(pastry.webhookEnvironmentInfo, {'integration.slack.enabled': 'false'});
    });
  });

  testWidgets('the Enabled checkbox has its label as its name, and does not cover the rest', (tester) async {
    final handle = tester.ensureSemantics();
    await show(tester, SlackPanelWidget(EnvironmentAndWebhookType(_slack, _environment('e-pastry', {})), bloc));
    await tester.pumpAndSettle();
    expectLabelledCheckbox(tester, 'Enabled');
    handle.dispose();
  });

  group('message delivery status', () {
    late _TrackEventsApi api;
    setUp(() => api = client.trackEventsApi);

    Future<void> showEvents(WidgetTester tester,
            {String env = 'e-pastry', String type = 'integration/slack-v1'}) =>
        show(tester, TrackingEventPanelListViewWidget(bloc: bloc, envId: env, cloudEventType: type));

    List<String> shown(WidgetTester tester) => [
          for (final item in tester.widgetList<TrackEventItemWidget>(find.byType(TrackEventItemWidget)))
            item.event.id
        ];
    List<String> events(String env, int count) => [for (var i = 0; i < count; i++) '$env-$i'];

    Future<void> press(WidgetTester tester, String button) async {
      await tester.ensureVisible(find.text(button));
      await tester.tap(find.text(button));
      await tester.pumpAndSettle();
    }

    testWidgets('each page is shown once, to the last', (tester) async {
      api.total = 45;
      await showEvents(tester);
      await tester.pumpAndSettle();
      expect(shown(tester), events('e-pastry', 20));

      await press(tester, 'More records');
      await press(tester, 'More records');
      expect(shown(tester), events('e-pastry', 45));
      expect(find.text('More records'), findsNothing);
      expect(api.asked, [for (var i = 0; i < 3; i++) 'e-pastry/integration/slack-v1/$i']);
    });

    testWidgets('Retry asks for the page that failed', (tester) async {
      api.total = 25;
      api.failing = true;
      await showEvents(tester);
      await tester.pumpAndSettle();
      expect(shown(tester), isEmpty);

      api.failing = false;
      await press(tester, 'Retry');
      expect(shown(tester), events('e-pastry', 20));

      api.failing = true;
      await press(tester, 'More records');
      expect(shown(tester), events('e-pastry', 20));

      api.failing = false;
      await press(tester, 'Retry');
      expect(shown(tester), events('e-pastry', 25));
    });

    testWidgets('Refresh starts again from the first page', (tester) async {
      api.total = 25;
      await showEvents(tester);
      await tester.pumpAndSettle();
      await press(tester, 'More records');

      await press(tester, 'Refresh');
      expect(shown(tester), events('e-pastry', 20));
      await press(tester, 'More records');
      expect(shown(tester), events('e-pastry', 25));
    });

    testWidgets('another environment or type shows its own messages, not a late answer for the last one',
        (tester) async {
      api.total = 3;
      final late = api.hold = Completer();
      await showEvents(tester);
      await tester.pump();

      api.hold = null;
      await showEvents(tester, env: 'e-chago');
      await tester.pumpAndSettle();
      expect(shown(tester), events('e-chago', 3));

      late.complete();
      await tester.pumpAndSettle();
      expect(shown(tester), events('e-chago', 3));

      await showEvents(tester, env: 'e-chago', type: 'integration/juad-v1');
      await tester.pumpAndSettle();
      expect(api.asked.last, 'e-chago/integration/juad-v1/0');
      expect(shown(tester), events('e-chago', 3));
    });

    testWidgets('an answer after the page is left does nothing', (tester) async {
      final late = api.hold = Completer();
      await showEvents(tester);
      await tester.pump();
      await show(tester, const SizedBox.shrink());

      late.complete();
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
    });
  });
}
