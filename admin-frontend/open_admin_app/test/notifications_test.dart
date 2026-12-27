import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:intl/intl.dart';
import 'package:mrapi/api.dart' as mr;
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_en.dart';
import 'package:open_admin_app/widgets/notifications/notification_banner.dart';
import 'package:open_admin_app/widgets/notifications/notification_bell.dart';
import 'package:open_admin_app/widgets/notifications/notification_message.dart';
import 'package:open_admin_app/widgets/notifications/notifications_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

class _Valley implements StreamValley {
  @override
  Stream<String> get applicationLoadFailures => const Stream.empty();

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  StreamValley streamValley = _Valley();

  @override
  final ApiClient apiClient = ApiClient(basePath: 'https://omuandco.example');

  String? pid;
  final chosen = <String?>[];

  @override
  String? get currentPid => pid;

  @override
  void setCurrentPid(String? pid) {
    chosen.add(pid);
    order.add('portfolio $pid');
    this.pid = pid;
  }

  final apps = <String?>[];
  final envs = <String?>[];

  /// everything chosen, in order
  final order = <String>[];

  @override
  void setCurrentAid(String? aid) {
    apps.add(aid);
    order.add('application $aid');
  }

  @override
  void setCurrentEnvId(String? eid) {
    envs.add(eid);
    order.add('environment $eid');
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

mr.Notification _notification(String id,
        {String code = 'token.expiring',
        String ownerType = 'PERSON',
        String ownerId = 'ling',
        String? portfolioId,
        bool read = false,
        mr.NotificationAudience audience = mr.NotificationAudience.PERSON,
        mr.NotificationSeverity severity = mr.NotificationSeverity.WARNING}) =>
    mr.Notification(
        id: id,
        code: code,
        severity: severity,
        audience: audience,
        portfolioId: portfolioId,
        subjectType: 'PAT',
        subjectId: 'token-$id',
        params: {
          'tokenName': 'kwong pastry $id',
          'tokenHint': 'fhp_…x7Qa',
          'expiresAt': '2027-01-14T09:30:00Z',
          'ownerId': ownerId,
          'ownerName': ownerType == 'PERSON' ? 'Ling' : 'Always Wonder',
          'ownerType': ownerType,
        },
        whenCreated: DateTime.utc(2026, 12, 22),
        read: read);

mr.Notification _rollout(String id, String code,
        {Map<String, String> extra = const {}, String? portfolioId,
        mr.NotificationSeverity severity = mr.NotificationSeverity.WARNING}) =>
    mr.Notification(
        id: id,
        code: code,
        severity: severity,
        audience: mr.NotificationAudience.PERSON,
        portfolioId: portfolioId,
        subjectType: 'SCHEDULED_ROLLOUT',
        subjectId: 'rollout-$id',
        params: {
          'scheduledRolloutName': 'Khon Kaen',
          'environmentId': 'env-production',
          'environmentName': 'production',
          'applicationId': 'app-omu',
          ...extra,
        },
        whenCreated: DateTime.utc(2026, 12, 26),
        read: false);

/// a portfolio switch that fails, as nothing in it does today
class _FailingSwitchBloc extends NotificationsBloc {
  _FailingSwitchBloc(super.mrClient, mr.NotificationServiceApi api)
      : super(api: api, portfolioIds: () => const Stream<String?>.empty());

  @override
  Future<NotificationSwitch> choosePortfolioOf(NotificationLink link, {bool Function()? wanted}) async => throw StateError('chago');
}

class _Api implements mr.NotificationServiceApi {
  List<mr.Notification> all = [];
  int countCalls = 0;
  bool missing = false;
  final readIds = <String>[];
  final dismissedIds = <String>[];
  /// the status a dismiss fails with, if it does
  int? dismissFails;

  /// the status loading the list fails with, if it does
  int? listFails;

  /// when set, a dismiss waits for it
  Completer<void>? holdDismiss;

  /// when set, marking read waits for it; [readsStarted] counts the ones begun
  Completer<void>? holdRead;
  int readsStarted = 0;

  /// when set, the next count is worked out at once but only answered when it completes
  Completer<void>? holdCount;

  @override
  Future<mr.NotificationCount> countNotifications({options}) async {
    countCalls++;
    final unread = all.where((n) => !n.read).length;
    final hold = holdCount;
    holdCount = null;
    if (hold != null) await hold.future;
    if (missing) throw ApiException(404, 'not found');
    return mr.NotificationCount(unread: unread);
  }

  /// when set, the next list is worked out at once but only answered when it completes
  Completer<void>? holdList;

  int listCalls = 0;

  @override
  Future<List<mr.Notification>> listNotifications({options}) async {
    listCalls++;
    final found = List.of(all);
    final hold = holdList;
    holdList = null;
    if (hold != null) await hold.future;
    if (listFails != null) throw ApiException(listFails!, 'no');
    return found;
  }

  @override
  Future<void> markNotificationRead(String id, {options}) async {
    readsStarted++;
    if (holdRead != null) await holdRead!.future;
    readIds.add(id);
    all = [
      for (final n in all)
        n.id == id
            ? (mr.Notification.fromJson(n.toJson())..read = true)
            : n
    ];
  }

  @override
  Future<void> dismissNotification(String id, {options}) async {
    if (dismissFails != null) throw ApiException(dismissFails!, 'no');
    if (holdDismiss != null) await holdDismiss!.future;
    dismissedIds.add(id);
    all = all.where((n) => n.id != id).toList();
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

Future<void> _pump(WidgetTester tester, Widget child) async {
  tester.view.physicalSize = const Size(2000, 1600);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(MaterialApp(
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(body: Center(child: child)),
  ));
  await tester.pumpAndSettle();
}

/// pumps one frame, for what shows before anything has loaded
Future<void> _pumpOnce(WidgetTester tester, Widget child) async {
  await tester.pumpWidget(MaterialApp(
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(body: Center(child: child)),
  ));
}

void main() {
  final l10n = AppLocalizationsEn();
  final day = DateFormat('yyyy-MM-dd').format(DateTime.parse('2027-01-14T09:30:00Z').toLocal());

  group('messages', () {
    test("a person's own token", () {
      expect(notificationMessage(l10n, _notification('1')),
          'Your access token "kwong pastry 1" (fhp_…x7Qa) expires on $day. Create a new one and replace it before then.');
      expect(notificationMessage(l10n, _notification('2', code: 'token.expired')),
          startsWith('Your access token "kwong pastry 2" (fhp_…x7Qa) expired on $day.'));
    });

    test("an admin service account's token names the account", () {
      final n = _notification('3', ownerType: 'SERVICEACCOUNT');
      expect(notificationMessage(l10n, n),
          'The token "kwong pastry 3" (fhp_…x7Qa) of Admin Service Account Always Wonder expires on $day. Before then, '
          'create a new token, switch whatever uses the old one over to it, then revoke the old one.');
      expect(
          notificationMessage(
              l10n,
              _notification('4',
                  ownerType: 'SERVICEACCOUNT', code: 'token.expired')),
          allOf(contains('expired on'), contains('then revoke the old one'), isNot(contains('eset'))));
    });

    test("an expiry date that can't be read leaves the date out, rather than failing the whole list", () {
      final n = _notification('1')..params['expiresAt'] = 'next isaan festival';
      expect(notificationMessage(l10n, n), contains('kwong pastry 1'));
    });

    test('a code this version does not know still says something', () {
      expect(notificationMessage(l10n, _notification('5', code: 'usage.limit')),
          l10n.notificationUnknown);
    });

    test("a scheduled rollout's notices say what happened to which rollout, in which environment", () {
      expect(notificationMessage(l10n, _rollout('1', 'scheduled-rollout.started', severity: mr.NotificationSeverity.INFO)),
          'Scheduled rollout "Khon Kaen" in production has started.');
      expect(notificationMessage(l10n, _rollout('2', 'scheduled-rollout.completed', severity: mr.NotificationSeverity.INFO)),
          'Scheduled rollout "Khon Kaen" in production has finished.');
      expect(notificationMessage(l10n, _rollout('3', 'scheduled-rollout.owner-permissions', extra: {'willPause': 'false'})),
          allOf(startsWith('You were given scheduled rollout "Khon Kaen" in production'), isNot(contains('pause'))));
      expect(notificationMessage(l10n, _rollout('4', 'scheduled-rollout.owner-permissions', extra: {'willPause': 'true'})),
          contains('so it will pause'));
    });

    test("each of a scheduled rollout's problems is said as its page says it, naming the feature where there is one", () {
      const feature = {'featureKey': 'kwong_pastry'};
      final expected = {
        'target-locked': l10n.rolloutProblemLocked('kwong_pastry'),
        'target-orphaned': l10n.notificationRolloutTargetGone('kwong_pastry'),
        'feature-archived': l10n.rolloutProblemFeatureArchived('kwong_pastry'),
        'no-permission': l10n.rolloutProblemNoPermission,
        'owner-archived': l10n.rolloutProblemOwnerArchived,
        'enabler-archived': l10n.rolloutProblemEnablerArchived,
        'missed-ticks': l10n.rolloutProblemMissedTicks,
        'ended-while-paused': l10n.rolloutProblemEndedWhilePaused,
        'step-back-incomplete': l10n.rolloutProblemStepBackIncomplete,
        'change-failed': l10n.rolloutProblemChangeFailed('kwong_pastry'),
        'relock-failed': l10n.rolloutProblemRelockFailed('kwong_pastry'),
      };
      // every problem the server can send
      expect(expected.keys.toSet(), mr.ScheduledRolloutProblemCode.values
          .map((c) => c.name!.toLowerCase().replaceAll('_', '-')).toSet());
      expected.forEach((code, problem) {
        expect(notificationMessage(l10n, _rollout(code, 'scheduled-rollout.$code', extra: feature)),
            'Scheduled rollout "Khon Kaen" in production: $problem', reason: code);
      });
      expect(l10n.notificationRolloutTargetGone('kwong_pastry'), contains('kwong_pastry'));
    });

    test("a scheduled rollout's code this version doesn't know still says something", () {
      expect(notificationMessage(l10n, _rollout('5', 'scheduled-rollout.juad')), l10n.notificationUnknown);
    });

    test("a scheduled rollout's notice opens Scheduled Rollouts on its application and environment", () {
      final link = notificationLink(_rollout('6', 'scheduled-rollout.started'))!;
      expect(link.route, '/scheduled-rollouts');
      expect(link.applicationId, 'app-omu');
      expect(link.environmentId, 'env-production');
      expect(link.portfolioId, isNull, reason: "a person's notice doesn't say, so it is looked up");
      expect(notificationLink(_rollout('7', 'scheduled-rollout.started', portfolioId: 'isaan'))!.portfolioId, 'isaan');
      final noApp = _rollout('8', 'scheduled-rollout.started')..params.remove('applicationId');
      expect(notificationLink(noApp), isNull);
    });

    test("links go to the person's tokens, or the page of the admin service account whose token it is, in its portfolio", () {
      expect(notificationLink(_notification('6'))!.route, '/access-tokens');
      final sa = notificationLink(_notification('7',
          ownerType: 'SERVICEACCOUNT', ownerId: 'chago', portfolioId: 'khon-kaen'))!;
      expect(sa.route, '/edit-admin-service-account');
      expect(sa.params, {'id': ['chago']});
      expect(sa.portfolioId, 'khon-kaen');
    });

    test("a superadmin's notice, which is for no portfolio, opens the portfolio the account is in", () {
      final notice = _notification('9', ownerType: 'SERVICEACCOUNT', ownerId: 'chago',
          audience: mr.NotificationAudience.SUPERADMIN);
      notice.params['accountPortfolioId'] = 'isaan';
      expect(notificationLink(notice)!.portfolioId, 'isaan');
    });
  });

  group('bloc', () {
    test('the count comes from the server, and an older server hides the bell', () async {
      final api = _Api()..all = [_notification('1'), _notification('2', read: true)];
      final bloc = NotificationsBloc(_Client(), api: api);
      await bloc.refreshCount();
      expect(await bloc.unread.first, 1);
      expect(bloc.available, isTrue);

      api.missing = true;
      await bloc.refreshCount();
      expect(bloc.available, isFalse);
      final calls = api.countCalls;
      await bloc.refreshCount();
      expect(api.countCalls, calls, reason: 'it stops asking once the server says it has none');
      bloc.dispose();
    });

    test("an older server's answer that arrives after the bell has gone (signed out) does nothing", () async {
      final api = _Api()
        ..missing = true
        ..holdCount = Completer<void>();
      final hold = api.holdCount!;
      final bloc = NotificationsBloc(_Client(), api: api);
      bloc.dispose();
      hold.complete();
      await Future<void>.delayed(const Duration(milliseconds: 10));
    });

    test("a list that answers after a later one is dropped, so a notice dismissed since doesn't come back", () async {
      final api = _Api()..all = [_notification('1'), _notification('2')];
      final bloc = NotificationsBloc(_Client(), api: api, pollEvery: const Duration(hours: 1));
      addTearDown(bloc.dispose);
      // the first opening's list is slow
      api.holdList = Completer<void>();
      final slow = api.holdList!;
      final first = bloc.load();
      // the list is opened again, and one is dismissed from it
      api.all = [_notification('2')];
      expect((await bloc.load()).map((n) => n.id), ['2']);
      slow.complete();
      expect((await first).map((n) => n.id), ['1', '2'], reason: 'its caller still gets its answer');
      expect((await bloc.notifications.first).map((n) => n.id), ['2']);
    });

    test("a count that answers after a later one is dropped, so the badge doesn't go back to an old number", () async {
      final api = _Api()..all = [_notification('1'), _notification('2')];
      final bloc = NotificationsBloc(_Client(), api: api, pollEvery: const Duration(hours: 1));
      addTearDown(bloc.dispose);
      await bloc.refreshCount();
      // a poll starts while both are unread, and is slow to answer
      api.holdCount = Completer<void>();
      final slow = api.holdCount!;
      final poll = bloc.refreshCount();
      // both are read, and the count after that answers first
      api.all = [_notification('1', read: true), _notification('2', read: true)];
      await bloc.refreshCount();
      expect(await bloc.unread.first, 0);
      slow.complete();
      await poll;
      expect(await bloc.unread.first, 0);
    });

    test("it doesn't poll while the page is hidden, so a tab left open doesn't count as being active", () async {
      final api = _Api();
      var hidden = true;
      final bloc = NotificationsBloc(_Client(),
          api: api, pollEvery: const Duration(milliseconds: 10), pageHidden: () => hidden);
      addTearDown(bloc.dispose);
      await Future<void>.delayed(const Duration(milliseconds: 60));
      expect(api.countCalls, 1, reason: 'only the count when the bell first shows');
      hidden = false;
      await Future<void>.delayed(const Duration(milliseconds: 60));
      expect(api.countCalls, greaterThan(1));
    });

    test("viewing a scheduled rollout's notice chooses its application's portfolio, then the application and environment", () async {
      final client = _Client()..pid = 'isaan';
      final asked = <String>[];
      final applications = StreamController<String?>.broadcast();
      addTearDown(applications.close);
      final bloc = NotificationsBloc(client, api: _Api(), pollEvery: const Duration(hours: 1),
          portfolioIds: () => Stream.value('khon-kaen'),
          applicationIds: () => applications.stream,
          portfolioOfApplication: (id) async {
            asked.add(id);
            return 'khon-kaen';
          });
      addTearDown(bloc.dispose);
      final viewing = bloc.choosePortfolioOf(notificationLink(_rollout('1', 'scheduled-rollout.completed'))!);
      await pumpEventQueue();
      expect(asked, ['app-omu']);
      // loading the application clears the environment, so it isn't chosen until the application has loaded
      expect(client.order, ['portfolio khon-kaen', 'application null', 'application app-omu']);
      applications.add('app-chago');
      await pumpEventQueue();
      expect(client.envs, isEmpty);
      applications.add('app-omu');
      expect(await viewing, NotificationSwitch.chosen);
      expect(client.envs, ['env-production']);
      expect(applications.hasListener, isFalse);
    });

    test("a scheduled rollout's application that doesn't load is not gone to, and its environment isn't chosen", () async {
      final client = _Client()..pid = 'khon-kaen';
      final bloc = NotificationsBloc(client, api: _Api(), pollEvery: const Duration(hours: 1),
          applicationIds: () => Stream.value('app-chago'),
          applicationSwitchWait: const Duration(milliseconds: 10),
          portfolioOfApplication: (id) async => 'khon-kaen');
      addTearDown(bloc.dispose);
      expect(await bloc.choosePortfolioOf(notificationLink(_rollout('1', 'scheduled-rollout.completed'))!),
          NotificationSwitch.failed);
      expect(client.envs, isEmpty);
    });

    test("a scheduled rollout's application that fails to load ends the View at once", () async {
      final client = _Client()..pid = 'khon-kaen';
      final failures = StreamController<String>.broadcast();
      addTearDown(failures.close);
      final bloc = NotificationsBloc(client, api: _Api(), pollEvery: const Duration(hours: 1),
          applicationIds: () => Stream.value('app-chago'),
          applicationFailures: () => failures.stream,
          portfolioOfApplication: (id) async => 'khon-kaen');
      addTearDown(bloc.dispose);
      NotificationSwitch? came;
      unawaited(bloc.choosePortfolioOf(notificationLink(_rollout('1', 'scheduled-rollout.completed'))!)
          .then((s) => came = s));
      await pumpEventQueue();
      failures.add('app-chago');
      await pumpEventQueue();
      expect(came, isNull, reason: 'another application failing says nothing of this one');
      failures.add('app-omu');
      await pumpEventQueue();
      expect(came, NotificationSwitch.failed);
      expect(client.envs, isEmpty);
      expect(failures.hasListener, isFalse);
    });

    test("a scheduled rollout's portfolio and application that are slow to load are waited for", () async {
      final client = _Client()..pid = 'isaan';
      final portfolios = StreamController<String?>.broadcast();
      final applications = StreamController<String?>.broadcast();
      addTearDown(portfolios.close);
      addTearDown(applications.close);
      final bloc = NotificationsBloc(client, api: _Api(), pollEvery: const Duration(hours: 1),
          portfolioIds: () => portfolios.stream,
          applicationIds: () => applications.stream,
          // slower than this, which is only how long a link with no application waits
          portfolioSwitchWait: const Duration(milliseconds: 5),
          portfolioOfApplication: (id) async => 'khon-kaen');
      addTearDown(bloc.dispose);
      expect(bloc.applicationSwitchWait, const Duration(seconds: 30));
      NotificationSwitch? came;
      final viewing = bloc.choosePortfolioOf(notificationLink(_rollout('1', 'scheduled-rollout.completed'))!)
          .then((s) => came = s);
      await Future<void>.delayed(const Duration(milliseconds: 50));
      expect(came, isNull, reason: 'the portfolio is still loading');
      portfolios.add('khon-kaen');
      await Future<void>.delayed(const Duration(milliseconds: 50));
      expect(came, isNull, reason: 'the application is still loading');
      applications.add('app-omu');
      expect(await viewing, NotificationSwitch.chosen);
      expect(client.envs, ['env-production']);
    });

    test("nothing more is chosen once a View is no longer wanted", () async {
      final client = _Client()..pid = 'isaan';
      final lookup = Completer<String?>();
      final portfolios = StreamController<String?>.broadcast();
      final applications = StreamController<String?>.broadcast();
      addTearDown(portfolios.close);
      addTearDown(applications.close);
      final bloc = NotificationsBloc(client, api: _Api(), pollEvery: const Duration(hours: 1),
          portfolioIds: () => portfolios.stream,
          applicationIds: () => applications.stream,
          portfolioOfApplication: (id) => lookup.future);
      addTearDown(bloc.dispose);
      var wanted = true;
      final link = notificationLink(_rollout('1', 'scheduled-rollout.completed'))!;
      Future<NotificationSwitch> view() => bloc.choosePortfolioOf(link, wanted: () => wanted);

      // while the application is looked up
      var viewing = view();
      wanted = false;
      lookup.complete('khon-kaen');
      expect(await viewing, NotificationSwitch.dropped);
      expect(client.order, isEmpty);

      // while the portfolio is switched to
      wanted = true;
      viewing = view();
      await pumpEventQueue();
      wanted = false;
      portfolios.add('khon-kaen');
      expect(await viewing, NotificationSwitch.dropped);
      expect(client.order, ['portfolio khon-kaen', 'application null']);

      // while the application loads
      wanted = true;
      viewing = view();
      await pumpEventQueue();
      wanted = false;
      applications.add('app-omu');
      expect(await viewing, NotificationSwitch.dropped);
      expect(client.envs, isEmpty);
    });

    test("a scheduled rollout's application that can't be read leaves everything as it was chosen, and says if it has gone", () async {
      final client = _Client()..pid = 'isaan';
      late Object failure;
      final bloc = NotificationsBloc(client, api: _Api(), pollEvery: const Duration(hours: 1),
          portfolioOfApplication: (id) async => throw failure);
      addTearDown(bloc.dispose);
      for (final (e, came) in [
        (ApiException(404, 'gone'), NotificationSwitch.gone),
        (ApiException(403, 'no longer yours'), NotificationSwitch.gone),
        (ApiException(500, 'chago'), NotificationSwitch.failed),
        (ApiException(401, 'signed out'), NotificationSwitch.failed),
        (StateError('no network'), NotificationSwitch.failed),
      ]) {
        failure = e;
        expect(await bloc.choosePortfolioOf(notificationLink(_rollout('1', 'scheduled-rollout.completed'))!), came,
            reason: '$e');
        expect(client.order, isEmpty);
      }
    });

    test("viewing a portfolio admin's notice chooses its portfolio first, if it isn't the one chosen", () {
      final client = _Client()..pid = 'isaan';
      final bloc = NotificationsBloc(client, api: _Api(), portfolioIds: () => Stream.value('khon-kaen'));
      bloc.choosePortfolioOf(notificationLink(_notification('8',
          ownerType: 'SERVICEACCOUNT', portfolioId: 'khon-kaen'))!);
      expect(client.chosen, ['khon-kaen']);

      bloc.choosePortfolioOf(notificationLink(_notification('9',
          ownerType: 'SERVICEACCOUNT', portfolioId: 'khon-kaen'))!);
      bloc.choosePortfolioOf(notificationLink(_notification('10'))!);
      expect(client.chosen, ['khon-kaen'], reason: 'already chosen, or a page that is not per portfolio');
      bloc.dispose();
    });

    test("viewing a notice in another portfolio waits until that portfolio is chosen, which happens later", () async {
      final client = _Client()..pid = 'isaan';
      final portfolios = StreamController<String?>.broadcast();
      addTearDown(portfolios.close);
      final bloc = NotificationsBloc(client, api: _Api(), portfolioIds: () => portfolios.stream);
      var done = false;
      final choosing = bloc.choosePortfolioOf(notificationLink(_notification('11',
          ownerType: 'SERVICEACCOUNT', portfolioId: 'khon-kaen'))!).then((_) => done = true);
      await Future<void>.delayed(Duration.zero);
      expect(client.chosen, ['khon-kaen']);
      expect(done, isFalse, reason: 'the switch is stored before it takes effect');

      portfolios.add('isaan');
      await Future<void>.delayed(Duration.zero);
      expect(done, isFalse);
      portfolios.add('khon-kaen');
      await choosing;
      expect(done, isTrue);
      bloc.dispose();
    });

    test("a portfolio switch that never shows doesn't keep the reader waiting", () async {
      final client = _Client()..pid = 'isaan';
      final bloc = NotificationsBloc(client, api: _Api(), portfolioIds: () => const Stream<String?>.empty(),
          portfolioSwitchWait: const Duration(milliseconds: 10));
      await bloc.choosePortfolioOf(notificationLink(_notification('12',
          ownerType: 'SERVICEACCOUNT', portfolioId: 'khon-kaen'))!);
      expect(client.chosen, ['khon-kaen']);
      bloc.dispose();
    });

    test('a failed load reaches the list as an error, rather than the last list', () async {
      final api = _Api()..all = [_notification('1')];
      final bloc = NotificationsBloc(_Client(), api: api);
      final seen = <Object>[];
      final sub = bloc.notifications.listen(seen.add, onError: seen.add);
      await bloc.load();
      api.listFails = 500;
      await expectLater(bloc.load(), throwsA(isA<ApiException>()));
      await Future<void>.delayed(Duration.zero);
      expect(seen.last, isA<ApiException>());
      await sub.cancel();
      bloc.dispose();
    });

    test('a dismiss that finishes after the bell has gone does nothing more', () async {
      final api = _Api()..all = [_notification('1')];
      final bloc = NotificationsBloc(_Client(), api: api);
      await bloc.load();
      api.holdDismiss = Completer<void>();
      final dismissing = bloc.dismiss(api.all.first);
      bloc.dispose();
      api.holdDismiss!.complete();
      expect(await dismissing, isTrue);
    });

    test("a portfolio switch that never shows stops being watched for once it has waited", () async {
      var cancelled = false;
      final portfolios = StreamController<String?>(onCancel: () => cancelled = true);
      final client = _Client()..pid = 'isaan';
      final bloc = NotificationsBloc(client, api: _Api(), portfolioIds: () => portfolios.stream,
          portfolioSwitchWait: const Duration(milliseconds: 10));
      await bloc.choosePortfolioOf(notificationLink(_notification('13',
          ownerType: 'SERVICEACCOUNT', portfolioId: 'khon-kaen'))!);
      expect(cancelled, isTrue);
      bloc.dispose();
      await portfolios.close();
    });

    test('opening the list marks the unread ones read all at once, not one after another', () async {
      final api = _Api()
        ..all = [_notification('1'), _notification('2'), _notification('3')]
        ..holdRead = Completer<void>();
      final bloc = NotificationsBloc(_Client(), api: api);
      final marking = bloc.markAllRead(await bloc.load());
      await Future.delayed(Duration.zero);
      expect(api.readsStarted, 3);
      api.holdRead!.complete();
      await marking;
      expect(api.readIds.toSet(), {'1', '2', '3'});
      bloc.dispose();
    });

    test('opening the list marks only the unread ones read', () async {
      final api = _Api()..all = [_notification('1'), _notification('2', read: true)];
      final bloc = NotificationsBloc(_Client(), api: api);
      await bloc.markAllRead(await bloc.load());
      expect(api.readIds, ['1']);
      expect(await bloc.unread.first, 0);
      bloc.dispose();
    });
  });

  group('widgets', () {
    testWidgets('the bell shows the unread count, and the list dismisses one for the reader', (tester) async {
      final api = _Api()
        ..all = [_notification('1'), _notification('2', severity: mr.NotificationSeverity.INFO)];
      final bloc = NotificationsBloc(_Client(), api: api);
      addTearDown(bloc.dispose);
      await _pump(tester, NotificationBell(mrBloc: _Client(), bloc: bloc));
      await tester.runAsync(bloc.refreshCount);
      await tester.pumpAndSettle();
      expect(find.text('2'), findsOneWidget);

      await tester.tap(find.byType(IconButton));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry 1'), findsOneWidget);
      expect(find.textContaining('kwong pastry 2'), findsOneWidget);
      expect(api.readIds.toSet(), {'1', '2'});

      await tester.tap(find.byTooltip('Dismiss').first);
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(api.dismissedIds, ['1']);
      expect(find.textContaining('kwong pastry 1'), findsNothing);
      expect(find.textContaining('kwong pastry 2'), findsOneWidget);
    });

    testWidgets('a notification already gone is dropped when dismissed, and a failed dismiss says so', (tester) async {
      final api = _Api()..all = [_notification('1'), _notification('2')];
      final bloc = NotificationsBloc(_Client(), api: api);
      addTearDown(bloc.dispose);
      await _pump(tester, NotificationsDialog(bloc: bloc));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();

      api.dismissFails = 500;
      await tester.tap(find.byTooltip('Dismiss').first);
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry 1'), findsOneWidget);
      expect(find.text("That notification couldn't be dismissed. Try again later."), findsOneWidget);

      api.dismissFails = 404;
      await tester.tap(find.byTooltip('Dismiss').first);
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry 1'), findsNothing);
      expect(find.textContaining('kwong pastry 2'), findsOneWidget);
      expect(find.text("That notification couldn't be dismissed. Try again later."), findsNothing);
    });

    testWidgets("each notification's View and Dismiss are controls of their own, for screen readers", (tester) async {
      final semantics = tester.ensureSemantics();
      final api = _Api()..all = [_notification('1')];
      final bloc = NotificationsBloc(_Client(), api: api);
      addTearDown(bloc.dispose);
      await _pump(tester, NotificationsDialog(bloc: bloc));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      // merged into the row, they would be part of the message's node, not controls of their own
      for (final button in [find.text('View'), find.byTooltip('Dismiss')]) {
        final data = tester.getSemantics(button).getSemanticsData();
        expect(data.hasAction(SemanticsAction.tap), isTrue);
        expect(data.label, isNot(contains('kwong pastry')));
      }
      semantics.dispose();
    });

    testWidgets("while one notice's View waits for its portfolio, it shows that, and no View can be pressed again",
        (tester) async {
      final api = _Api()
        ..all = [
          _notification('1', ownerType: 'SERVICEACCOUNT', portfolioId: 'khon-kaen'),
          _notification('2', ownerType: 'SERVICEACCOUNT', portfolioId: 'khon-kaen'),
        ];
      final client = _Client()..pid = 'isaan';
      final bloc = NotificationsBloc(client, api: api, portfolioIds: () => const Stream<String?>.empty(),
          portfolioSwitchWait: const Duration(seconds: 5));
      addTearDown(bloc.dispose);
      await _pump(tester, NotificationsDialog(bloc: bloc));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();

      await tester.tap(find.text('View').first);
      await tester.pump(const Duration(milliseconds: 100));
      expect(find.byType(CircularProgressIndicator), findsOneWidget);
      expect(tester.widget<TextButton>(find.widgetWithText(TextButton, 'View')).onPressed, isNull);

      // gone before the wait ends, so it doesn't go on to the page
      await tester.pumpWidget(const SizedBox());
      await tester.pump(const Duration(seconds: 6));
    });

    testWidgets("a View whose portfolio switch fails leaves every View usable again", (tester) async {
      final api = _Api()
        ..all = [
          _notification('1', ownerType: 'SERVICEACCOUNT', portfolioId: 'khon-kaen'),
          _notification('2', ownerType: 'SERVICEACCOUNT', portfolioId: 'khon-kaen'),
        ];
      final bloc = _FailingSwitchBloc(_Client()..pid = 'isaan', api);
      addTearDown(bloc.dispose);
      await _pump(tester, NotificationsDialog(bloc: bloc));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();

      await tester.tap(find.text('View').first);
      await tester.pumpAndSettle();

      expect(tester.takeException(), isA<StateError>());
      expect(find.byType(CircularProgressIndicator), findsNothing);
      expect(find.text('View'), findsNWidgets(2));
      for (final view in tester.widgetList<TextButton>(find.widgetWithText(TextButton, 'View'))) {
        expect(view.onPressed, isNotNull);
      }
    });

    testWidgets("a View with nothing to go to says so, and stays on the list", (tester) async {
      Object failure = ApiException(404, 'gone');
      final api = _Api()..all = [_rollout('1', 'scheduled-rollout.completed')];
      final client = _Client()..pid = 'isaan';
      final bloc = NotificationsBloc(client, api: api, pollEvery: const Duration(hours: 1),
          portfolioOfApplication: (id) async => throw failure);
      addTearDown(bloc.dispose);
      await _pump(tester, NotificationsDialog(bloc: bloc));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining("This can't be opened"), findsNothing);

      await tester.tap(find.text('View'));
      await tester.pumpAndSettle();
      expect(find.textContaining("This can't be opened"), findsOneWidget);

      // one the server failed to look up may still be there
      failure = ApiException(500, 'chago');
      await tester.tap(find.text('View'));
      await tester.pumpAndSettle();
      expect(find.textContaining("This can't be opened"), findsNothing);
      expect(find.text("This couldn't be opened just now. Try again."), findsOneWidget);
      expect(client.order, isEmpty);
      expect(tester.widget<TextButton>(find.widgetWithText(TextButton, 'View')).onPressed, isNotNull);
    });

    testWidgets("a list that can't be loaded says so", (tester) async {
      final api = _Api()..listFails = 500;
      final bloc = NotificationsBloc(_Client(), api: api);
      addTearDown(bloc.dispose);
      await _pump(tester, NotificationsDialog(bloc: bloc));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.text(l10n.notificationsLoadFailed), findsOneWidget);
    });

    testWidgets("reopening the list shows it loading, not the last list, which may have notices resolved since", (tester) async {
      final api = _Api()..all = [_notification('revoked')];
      final bloc = NotificationsBloc(_Client(), api: api);
      addTearDown(bloc.dispose);
      await _pump(tester, NotificationsDialog(bloc: bloc));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry revoked'), findsOneWidget);

      await tester.pumpWidget(const SizedBox());
      // its token was revoked, and the list is slow to come
      api.all = [];
      api.holdList = Completer<void>();
      final slow = api.holdList!;
      await _pumpOnce(tester, NotificationsDialog(bloc: bloc));
      // a frame more, for the last list to reach the dialog if it is going to
      await tester.pump();
      expect(find.textContaining('kwong pastry revoked'), findsNothing);
      expect(find.byType(CircularProgressIndicator), findsOneWidget);

      slow.complete();
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.text('You have no notifications.'), findsOneWidget);
    });

    testWidgets("closing the list before it has loaded doesn't mark as read what the reader never saw", (tester) async {
      final api = _Api()..all = [_notification('unseen')];
      final bloc = NotificationsBloc(_Client(), api: api);
      addTearDown(bloc.dispose);
      api.holdList = Completer<void>();
      final slow = api.holdList!;
      await _pumpOnce(tester, NotificationsDialog(bloc: bloc));
      await tester.pumpWidget(const SizedBox());
      slow.complete();
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(api.readsStarted, 0);
    });

    testWidgets('an empty list says so', (tester) async {
      final api = _Api();
      final bloc = NotificationsBloc(_Client(), api: api);
      addTearDown(bloc.dispose);
      await _pump(tester, NotificationsDialog(bloc: bloc));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.text('You have no notifications.'), findsOneWidget);
    });

    testWidgets("a token page's banner shows only the notifications about its tokens", (tester) async {
      final api = _Api()
        ..all = [
          _notification('mine'),
          _notification('sa', ownerType: 'SERVICEACCOUNT', ownerId: 'tofu',
              audience: mr.NotificationAudience.SUPERADMIN),
          _notification('other-sa', ownerType: 'SERVICEACCOUNT', ownerId: 'uni',
              audience: mr.NotificationAudience.SUPERADMIN),
        ];
      await _pump(
          tester,
          Column(children: [
            NotificationBanner(
                key: const ValueKey('own'),
                mrClient: _Client(),
                api: api,
                matches: NotificationBanner.ownTokens),
            NotificationBanner(
                key: const ValueKey('sa'),
                mrClient: _Client(),
                api: api,
                matches: NotificationBanner.serviceAccountTokens('tofu')),
          ]));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry mine'), findsOneWidget);
      expect(find.textContaining('kwong pastry sa'), findsOneWidget);
      expect(find.textContaining('kwong pastry other-sa'), findsNothing);
    });

    testWidgets("a token page's banner is fetched again when the page's tokens change", (tester) async {
      final api = _Api()..all = [_notification('mine')];
      final tokensChanged = StreamController<Object?>();
      addTearDown(tokensChanged.close);
      await _pump(
          tester,
          NotificationBanner(
              mrClient: _Client(),
              api: api,
              matches: NotificationBanner.ownTokens,
              refreshOn: tokensChanged.stream));
      // the page's tokens arrive after the banner is shown: they may come from a load after a change made on the page,
      // so the banner is fetched again
      tokensChanged.add(null);
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry mine'), findsOneWidget);
      expect(api.listCalls, 2);

      // the token was revoked, which resolved its notification
      api.all = [];
      tokensChanged.add(null);
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry mine'), findsNothing);
    });

    testWidgets("the page's first tokens, loaded after a token was revoked on it, fetch the banner again", (tester) async {
      final api = _Api()..all = [_notification('revoked')];
      final tokensChanged = StreamController<Object?>();
      addTearDown(tokensChanged.close);
      await _pump(
          tester,
          NotificationBanner(
              mrClient: _Client(),
              api: api,
              matches: NotificationBanner.ownTokens,
              refreshOn: tokensChanged.stream));
      expect(find.textContaining('kwong pastry revoked'), findsOneWidget);

      // revoking it resolved its notification, and the load after the revoke is the page's first
      api.all = [];
      tokensChanged.add(null);
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry revoked'), findsNothing);
    });

    testWidgets("a token page's banner is fetched again when a notification is dismissed from the bell", (tester) async {
      final api = _Api()..all = [_notification('mine'), _notification('also-mine')];
      await _pump(
          tester,
          NotificationBanner(
              mrClient: _Client(), api: api, matches: NotificationBanner.ownTokens));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry mine'), findsOneWidget);

      final bell = NotificationsBloc(_Client(), api: api);
      addTearDown(bell.dispose);
      await tester.runAsync(() => bell.dismiss(_notification('mine')));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry mine'), findsNothing);
      expect(find.textContaining('kwong pastry also-mine'), findsOneWidget);
    });

    testWidgets("a banner stays as it was when fetching it again fails", (tester) async {
      final api = _Api()..all = [_notification('mine')];
      final tokensChanged = StreamController<Object?>();
      addTearDown(tokensChanged.close);
      await _pump(
          tester,
          NotificationBanner(
              mrClient: _Client(),
              api: api,
              matches: NotificationBanner.ownTokens,
              refreshOn: tokensChanged.stream));
      tokensChanged.add(null);
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry mine'), findsOneWidget);

      api.listFails = 503;
      tokensChanged.add(null);
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry mine'), findsOneWidget);
    });

    testWidgets("a month-ahead reminder in the banner isn't shown as a warning", (tester) async {
      final api = _Api()
        ..all = [
          _notification('soon', severity: mr.NotificationSeverity.INFO),
        ];
      await _pump(
          tester,
          NotificationBanner(
              mrClient: _Client(), api: api, matches: NotificationBanner.ownTokens));
      await tester.runAsync(() => Future.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
      expect(find.textContaining('kwong pastry soon'), findsOneWidget);
      expect(find.byIcon(Icons.warning_amber_rounded), findsNothing);
      expect(find.byIcon(Icons.info_outline), findsOneWidget);
    });

    testWidgets('a banner with nothing to show takes no space', (tester) async {
      await _pump(
          tester,
          NotificationBanner(
              mrClient: _Client(), api: _Api(), matches: NotificationBanner.ownTokens));
      expect(find.byKey(const ValueKey('notification-banner')), findsNothing);
      expect(find.byIcon(Icons.warning_amber_rounded), findsNothing);
    });
  });
}
