import 'dart:async';
import 'dart:convert';
import 'dart:ui' show SemanticsRole;

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/scheduled_rollouts_route.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

// Who a scheduled rollout belongs to: giving it away, taking it from someone who has gone, taking over from whoever
// enabled it, and who may edit it. The real page is used, with the server faked.

final _ten = DateTime.utc(2027, 1, 4, 10);

class _Valley implements StreamValley {
  @override
  Stream<List<Environment>> get currentApplicationEnvironmentsStream =>
      Stream.value([
        Environment(
          id: 'env',
          name: 'isaan',
          description: '',
          version: 1,
          applicationId: 'app',
          production: false,
        ),
      ]);

  @override
  Stream<String?> get currentAppIdStream => Stream.value('app');

  /// no other page chooses an environment while these run
  @override
  Stream<String?> get currentEnvIdStream => const Stream.empty();

  @override
  Stream<List<Application>> get currentPortfolioApplicationsStream =>
      Stream.value([]);

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

Person _person(String name) => Person(
  id: PersonId(id: 'id-$name'),
  name: name,
  email: '${name.toLowerCase()}@always.wonder',
);

AnemicPerson _anemic(String name) => AnemicPerson(
  id: 'id-$name',
  name: name,
  email: '${name.toLowerCase()}@always.wonder',
  type: PersonType.person,
);

class _Client implements ManagementRepositoryClientBloc {
  final _valley = _Valley();
  final snackbars = <Widget?>[];
  final overlay = ValueNotifier<WidgetBuilder?>(null);

  /// who is signed in
  @override
  Person person = _person('Ling');
  @override
  bool userIsCurrentPortfolioAdmin = false;
  @override
  bool userMaySearchPeople = true;

  @override
  StreamValley get streamValley => _valley;

  @override
  void addSnackbar(Widget? content) => snackbars.add(content);

  @override
  void addOverlay(WidgetBuilder builder) => overlay.value = builder;

  @override
  void removeOverlay() => overlay.value = null;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Features implements EnvironmentFeatureServiceApi {
  @override
  Future<EnvironmentFeaturesResult> getFeaturesForEnvironment(
    String id, {
    String? filter,
    bool? includeFeatures,
    dynamic options,
  }) async => EnvironmentFeaturesResult(
    features: [
      Feature(
        id: 'f',
        key: 'kwong_pastry',
        name: 'Kwong Pastry',
        valueType: FeatureValueType.STRING,
        version: 1,
      ),
    ],
    featureValues: [
      FeatureValue(id: 'fv', key: 'kwong_pastry', locked: false, value: 'juad'),
    ],
    environments: [],
    applications: [],
  );

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Groups implements FeatureGroupServiceApi {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

ScheduledRolloutRefusalReason _reason(
  String message, {
  RoleType? permission,
  ScheduledRolloutRefusalCode code = ScheduledRolloutRefusalCode.NO_PERMISSION,
}) => ScheduledRolloutRefusalReason(
  code: code,
  message: message,
  permission: permission,
);

ApiException _refused(int code, String message) => ApiException(
  code,
  jsonEncode(ScheduledRolloutRefusal(reasons: [_reason(message)]).toJson()),
);

class _Api implements ScheduledRolloutServiceApi {
  ScheduledRollout rollout;
  List<AnemicPerson> editors = [_anemic('Orm')];
  ScheduledRolloutOwnerCheck check = ScheduledRolloutOwnerCheck(
    willPause: false,
    enablerProblems: [],
    ownerProblems: [],
  );
  Object? refuseCheck;
  Object? refuse;
  Object? refuseEditors;
  final slowChecks = <String, Completer<void>>{};
  final did = <String>[];

  _Api(this.rollout);

  ScheduledRollout _do(String what, void Function(ScheduledRollout) change) {
    if (refuse case final e?) throw e;
    did.add(what);
    final changed = ScheduledRollout.fromJson(
      jsonDecode(jsonEncode(rollout.toJson())),
    )..version = rollout.version + 1;
    change(changed);
    return rollout = changed;
  }

  @override
  Future<ScheduledRolloutList> listScheduledRollouts(
    String id, {
    bool? includeArchived,
    dynamic options,
  }) async => ScheduledRolloutList(scheduledRollouts: [rollout]);

  @override
  Future<ScheduledRollout> getScheduledRollout(
    String id, {
    dynamic options,
  }) async => rollout;

  @override
  Future<ScheduledRolloutEditors> getScheduledRolloutEditors(
    String id, {
    dynamic options,
  }) async {
    if (refuseEditors case final e?) throw e;
    return ScheduledRolloutEditors(editors: editors);
  }

  Object? refusePeople;
  final slow = <String, Completer<void>>{};
  final searched = <String>[];

  /// the ids of those that each search was asked to leave out
  final leftOut = <Set<String>>[];

  @override
  Future<ScheduledRolloutPeople> findScheduledRolloutPeople(
    String id, {
    String? filter,
    List<String>? without,
    dynamic options,
  }) async {
    searched.add('$id $filter');
    final gone = {...?without};
    leftOut.add(gone);
    await slow[filter]?.future;
    if (refusePeople case final e?) throw e;
    return ScheduledRolloutPeople(
      people: [
        for (final n in ['Ling', 'Orm', 'Fiona', 'Tofu'])
          if (n.toLowerCase().contains(filter!.toLowerCase()) &&
              !gone.contains('id-$n'))
            _anemic(n),
      ],
    );
  }

  @override
  Future<ScheduledRolloutEditors> setScheduledRolloutEditors(
    String id,
    UpdateScheduledRolloutEditors update, {
    dynamic options,
  }) async {
    if (refuse case final e?) throw e;
    did.add('editors ${update.editors.join(' ')}');
    return ScheduledRolloutEditors(editors: editors);
  }

  @override
  Future<ScheduledRolloutOwnerCheck> checkScheduledRolloutOwner(
    String id,
    ScheduledRolloutOwner to, {
    dynamic options,
  }) async {
    final answer = check;
    await slowChecks.remove(to.personId)?.future;
    if (refuseCheck case final e?) throw e;
    return answer;
  }

  @override
  Future<ScheduledRollout> transferScheduledRollout(
    String id,
    ScheduledRolloutOwner to, {
    dynamic options,
  }) async => _do(
    'transfer ${to.personId}',
    (r) => r.owner = _owner(to.personId.replaceFirst('id-', '')),
  );

  @override
  Future<ScheduledRollout> takeScheduledRolloutOwnership(
    String id, {
    dynamic options,
  }) async => _do(
    'take ownership',
    (r) => r
      ..owner = _owner('Ling')
      ..problems = []
      ..canEdit = true,
  );

  @override
  Future<ScheduledRollout> takeOverScheduledRolloutEnabler(
    String id, {
    dynamic options,
  }) async => _do(
    'take over',
    (r) => r
      ..pauseReason = ScheduledRolloutPauseReason.USER
      ..problems = [],
  );

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

OptionalAnemicPerson _owner(String name) => OptionalAnemicPerson(
  id: 'id-$name',
  name: name,
  email: '${name.toLowerCase()}@always.wonder',
  type: PersonType.person,
);

ScheduledRollout _rollout({
  String owner = 'Ling',
  bool canEdit = true,
  ScheduledRolloutPauseReason reason = ScheduledRolloutPauseReason.USER,
  ScheduledRolloutProblemCode? problem,
  DateTime? archivedAt,
  ScheduledRolloutStatus status = ScheduledRolloutStatus.PAUSED,
  String? enabler,
  bool admin = false,
}) => ScheduledRollout(
  id: 'r',
  version: 7,
  environmentId: 'env',
  applicationId: 'app',
  name: 'Always Wonder',
  timeZone: 'Asia/Bangkok',
  status: status,
  enabler: enabler == null ? null : _owner(enabler),
  pauseReason: reason,
  archivedAt: archivedAt,
  points: [_ten],
  nextPointAt: _ten,
  owner: _owner(owner),
  problems: [
    if (problem != null) ScheduledRolloutProblem(code: problem, since: _ten),
  ],
  canEdit: canEdit,
  callerIsAdmin: admin,
  whenCreated: _ten,
  whenUpdated: _ten,
  featureValues: [
    ScheduledRolloutFeatureValue(
      featureValueId: 'fv',
      featureId: 'f',
      featureKey: 'kwong_pastry',
      outstanding: false,
      unlock: false,
      relockAtEnd: false,
      targets: [],
    ),
  ],
);

void main() {
  late _Client client;
  late _Api api;

  setUp(() => client = _Client());

  Future<void> tap(WidgetTester tester, Finder what) async {
    await tester.tap(what);
    await tester.pumpAndSettle();
  }

  /// the scheduled rollout, opened from the list
  Future<void> open(WidgetTester tester, ScheduledRollout rollout) async {
    tester.view.physicalSize = const Size(1600, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    api = _Api(rollout);
    final bloc = ScheduledRolloutsBloc(
      client,
      api: api,
      features: _Features(),
      groups: _Groups(),
      now: () => _ten.subtract(const Duration(days: 1)),
    );
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: Stack(
            children: [
              SingleChildScrollView(
                child: BlocProvider.builder(
                  creator: (_, _) => bloc,
                  builder: (_, _) => const ScheduledRolloutsRoute(),
                ),
              ),
              ValueListenableBuilder(
                valueListenable: client.overlay,
                builder: (context, dialog, _) =>
                    dialog?.call(context) ?? const SizedBox(),
              ),
            ],
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tap(tester, find.byTooltip('View Always Wonder'));
  }

  Future<void> choose(WidgetTester tester, String entry) async {
    await tap(tester, find.byTooltip('Actions for Always Wonder'));
    await tap(tester, find.text(entry));
  }

  Future<void> search(WidgetTester tester, String text) async {
    await tester.enterText(find.byType(TextField), text);
    await tester.pump(const Duration(milliseconds: 300));
    await tester.pumpAndSettle();
  }

  Finder button(String words) => find.widgetWithText(FilledButton, words);
  bool canPress(WidgetTester tester, String words) =>
      tester.widget<FilledButton>(button(words)).onPressed != null;
  String said() => (client.snackbars.last as Text).data!;

  /// what has the keyboard
  String? focused(WidgetTester tester) {
    final at = tester.binding.focusManager.primaryFocus?.context;
    if (at?.findAncestorWidgetOfExactType<TextField>() != null) return 'search';
    final button = at?.findAncestorWidgetOfExactType<IconButton>();
    if (button != null) return button.tooltip;
    final text = at?.findAncestorWidgetOfExactType<TextButton>()?.child;
    return text is Text ? text.data : null;
  }

  testWidgets('the list puts its buttons below the words on a phone', (
    tester,
  ) async {
    await open(tester, _rollout());
    await tap(tester, find.byIcon(Icons.arrow_back));
    final words = find.text('kwong_pastry');
    final view = find.byTooltip('View Always Wonder');
    expect(tester.getTopLeft(view).dx, greaterThan(800));

    tester.view.physicalSize = const Size(390, 2400);
    await tester.pumpAndSettle();
    expect(
      tester.getTopLeft(view).dy,
      greaterThan(tester.getBottomLeft(words).dy),
    );
    expect(tester.getTopLeft(view).dx, lessThan(100));
    await tap(tester, view);
    expect(find.byTooltip('Actions for Always Wonder'), findsOneWidget);
    expect(find.byIcon(Icons.arrow_back), findsOneWidget);
  });

  group('transferring it', () {
    const transfer = 'Transfer ownership';

    testWidgets('is for its owner and portfolio admins', (tester) async {
      await open(tester, _rollout(owner: 'Orm'));
      await tap(tester, find.byTooltip('Actions for Always Wonder'));
      expect(find.text('Editors'), findsOneWidget);
      expect(find.text(transfer), findsNothing);
      await tester.tapAt(Offset.zero);
      await tester.pumpAndSettle();

      // an administrator of the portfolio on show isn't always one of its own
      client.userIsCurrentPortfolioAdmin = true;
      await tap(tester, find.byTooltip('Actions for Always Wonder'));
      expect(find.text(transfer), findsNothing);
    });

    testWidgets('is for an admin of its own portfolio, or a superuser', (
      tester,
    ) async {
      await open(tester, _rollout(owner: 'Orm', admin: true));
      await tap(tester, find.byTooltip('Actions for Always Wonder'));
      expect(find.text(transfer), findsOneWidget);
    });

    testWidgets('is not for an archived one', (tester) async {
      await open(tester, _rollout());
      api.rollout = _rollout(archivedAt: _ten)..version = 8;
      await tap(tester, find.byIcon(Icons.arrow_back));
      await tap(tester, find.byTooltip('View Always Wonder'));
      await tap(tester, find.byTooltip('Actions for Always Wonder'));
      expect(find.text(transfer), findsNothing);
      // but who could edit it can still be looked at
      await tap(tester, find.text('Editors'));
      expect(find.text('Orm'), findsOneWidget);
      expect(find.byType(TextField), findsNothing);
    });

    testWidgets('gives it to someone who is searched for', (tester) async {
      await open(tester, _rollout());
      await choose(tester, transfer);
      expect(canPress(tester, transfer), isFalse);
      // they own it already
      await search(tester, 'ling');
      expect(find.text('Nobody you can choose matches “ling”'), findsOneWidget);
      await search(tester, 'fio');
      await tap(tester, find.text('Fiona'));
      expect(
        find.text('Fiona has every permission this rollout needs in isaan'),
        findsOneWidget,
      );
      expect(api.did, isEmpty);
      await tap(tester, button(transfer));
      expect(api.did, ['transfer id-Fiona']);
      expect(said(), 'Fiona now owns Always Wonder');
      expect(find.text(transfer), findsNothing);
      expect(find.textContaining('Owner: Fiona'), findsOneWidget);
    });

    testWidgets('says what they lack, as the permissions page has it', (
      tester,
    ) async {
      await open(tester, _rollout());
      api.check = ScheduledRolloutOwnerCheck(
        willPause: false,
        enablerProblems: [],
        ownerProblems: [
          _reason('Orm needs SET_VALUE', permission: RoleType.SET_VALUE),
          _reason('Orm needs UNLOCK', permission: RoleType.UNLOCK),
          // a server that doesn't say which has only its own words
          _reason('Orm needs more char-siu'),
        ],
      );
      await choose(tester, transfer);
      await tap(tester, find.text('Orm'));
      expect(
        find.text('Orm is missing 3 permissions in isaan'),
        findsOneWidget,
      );
      for (final p in [
        'Set value',
        'Unlock',
        'Orm needs more char-siu',
      ]) {
        expect(find.text('• $p'), findsOneWidget);
      }
      expect(find.textContaining('SET_VALUE'), findsNothing);
      expect(find.textContaining('Until Orm has them'), findsOneWidget);
      expect(find.textContaining('will pause'), findsNothing);
      await tap(tester, button(transfer));
      expect(api.did, ['transfer id-Orm']);
    });

    for (final (problem, says) in [
      (
        _reason('Uni needs UNLOCK', permission: RoleType.UNLOCK),
        ['Uni enabled it, and is missing a permission in isaan:', '• Unlock'],
      ),
      (
        _reason('Uni', code: ScheduledRolloutRefusalCode.ENABLER_ARCHIVED),
        ['Uni, who enabled it, is no longer active.'],
      ),
    ]) {
      testWidgets('says it will pause, as ${says.first}', (tester) async {
        await open(
          tester,
          _rollout(status: ScheduledRolloutStatus.RUNNING, enabler: 'Uni'),
        );
        api.check = ScheduledRolloutOwnerCheck(
          willPause: true,
          enablerProblems: [problem],
          ownerProblems: [],
        );
        await choose(tester, transfer);
        await tap(tester, find.text('Orm'));
        expect(
          find.textContaining('will pause at its next change'),
          findsOneWidget,
        );
        for (final s in says) {
          expect(find.text(s), findsOneWidget);
        }
      });
    }

    testWidgets('says in whose name its changes are made, if it is enabled', (
      tester,
    ) async {
      final inTheirName = find.textContaining('in the name of Uni');
      await open(
        tester,
        _rollout(status: ScheduledRolloutStatus.RUNNING, enabler: 'Uni'),
      );
      await choose(tester, transfer);
      expect(inTheirName, findsOneWidget);
    });

    testWidgets('does not say it stays enabled when it is paused', (
      tester,
    ) async {
      await open(tester, _rollout(enabler: 'Uni'));
      await choose(tester, transfer);
      expect(find.textContaining('stays enabled'), findsNothing);
    });

    group('warns its owner that they lose it', () {
      final loses = find.textContaining("You won't be able to edit it");

      testWidgets('if nothing else lets them edit it', (tester) async {
        await open(tester, _rollout());
        await choose(tester, transfer);
        expect(loses, findsOneWidget);
      });

      testWidgets('but not a portfolio admin', (tester) async {
        await open(tester, _rollout(admin: true));
        await choose(tester, transfer);
        expect(loses, findsNothing);
      });

      testWidgets('nor one of its editors', (tester) async {
        await open(tester, _rollout());
        api.editors = [_anemic('Ling'), _anemic('Orm')];
        await choose(tester, transfer);
        expect(loses, findsNothing);
      });
    });

    testWidgets('someone who is not an administrator searches too', (
      tester,
    ) async {
      client.userMaySearchPeople = false;
      await open(tester, _rollout());
      await choose(tester, transfer);
      await search(tester, 'fio');
      await tap(tester, find.text('Fiona'));
      await tap(tester, button(transfer));
      expect(api.did, ['transfer id-Fiona']);
    });

    testWidgets('says who can be chosen when nobody is found', (tester) async {
      await open(tester, _rollout());
      await choose(tester, transfer);
      await search(tester, 'juad');
      expect(find.text('Nobody you can choose matches “juad”'), findsOneWidget);
      expect(find.text('They need access to isaan.'), findsOneWidget);

      client.userMaySearchPeople = false;
      await search(tester, 'chago');
      expect(
        find.text(
          'You can choose people who share a group with you and have access to isaan, and portfolio admins.',
        ),
        findsOneWidget,
      );
    });

    testWidgets('can be searched for if its editors could not be read', (
      tester,
    ) async {
      await open(tester, _rollout());
      api.refuseEditors = ApiException(500, 'keep silent');
      await choose(tester, transfer);
      expect(find.text('Current editors'), findsNothing);
      await search(tester, 'fio');
      expect(find.text('Fiona'), findsOneWidget);
    });

    testWidgets('a search that fails says so, and can be tried again', (
      tester,
    ) async {
      await open(tester, _rollout());
      api.refusePeople = ApiException(500, 'keep silent');
      await choose(tester, transfer);
      await search(tester, 'fio');
      expect(find.textContaining("Couldn't search for people"), findsOneWidget);
      api.refusePeople = null;
      await search(tester, 'fiona');
      expect(find.textContaining("Couldn't search for people"), findsNothing);
      expect(find.text('Fiona'), findsOneWidget);
    });

    testWidgets('someone who can not see the environment is not given it', (
      tester,
    ) async {
      await open(tester, _rollout());
      await choose(tester, transfer);
      api.refuseCheck = _refused(400, 'id-Orm is not someone who can see it');
      await tap(tester, find.text('Orm'));
      expect(find.text("Orm can't be the new owner"), findsOneWidget);
      expect(find.text('Orm is not someone who can see it'), findsOneWidget);
      expect(canPress(tester, transfer), isFalse);

      // and someone else can be chosen
      api.refuseCheck = null;
      await tap(tester, find.text('Change'));
      expect(find.textContaining('not someone who can'), findsNothing);
      await search(tester, 'tofu');
      await tap(tester, find.text('Tofu'));
      expect(canPress(tester, transfer), isTrue);
    });

    testWidgets('a check that fails says so, and it can still be done', (
      tester,
    ) async {
      await open(tester, _rollout());
      await choose(tester, transfer);
      api.refuseCheck = ApiException(500, 'keep silent');
      await tap(tester, find.text('Orm'));
      expect(find.text("Couldn't check Orm's permissions"), findsOneWidget);
      expect(canPress(tester, transfer), isTrue);

      // or tried again
      api.refuseCheck = null;
      await tap(tester, find.text('Try again'));
      expect(find.textContaining("Couldn't check"), findsNothing);
      expect(find.textContaining('Orm has every permission'), findsOneWidget);
      expect(canPress(tester, transfer), isTrue);
    });

    testWidgets('waits for the check of the one chosen, not one before', (
      tester,
    ) async {
      await open(tester, _rollout());
      await choose(tester, transfer);
      final slow = api.slowChecks['id-Orm'] = Completer();
      api.check = ScheduledRolloutOwnerCheck(
        willPause: false,
        enablerProblems: [],
        ownerProblems: [_reason('Orm can not change kwong_pastry')],
      );
      // a check that is waited for turns, so nothing settles until it is answered
      await tester.tap(find.text('Orm'));
      await tester.pump();
      expect(find.text("Checking Orm's permissions…"), findsOneWidget);
      expect(canPress(tester, transfer), isFalse);
      await tap(tester, find.text('Change'));
      final slower = api.slowChecks['id-Tofu'] = Completer();
      await search(tester, 'tofu');
      await tester.tap(find.text('Tofu'));
      await tester.pump();
      slow.complete();
      await tester.pump();
      await tester.pump();
      expect(find.textContaining('missing'), findsNothing);
      expect(canPress(tester, transfer), isFalse);
      slower.complete();
      await tester.pumpAndSettle();
      expect(canPress(tester, transfer), isTrue);
    });

    testWidgets('waits for the latest check of someone chosen twice', (
      tester,
    ) async {
      await open(tester, _rollout());
      await choose(tester, 'Transfer ownership');
      final first = api.slowChecks['id-Orm'] = Completer();
      await tester.tap(find.text('Orm'));
      await tester.pump();
      await tester.tap(find.text('Change'));
      await tester.pump();
      final second = api.slowChecks['id-Orm'] = Completer();
      api.check = ScheduledRolloutOwnerCheck(
        willPause: false,
        enablerProblems: [],
        ownerProblems: [_reason('no', permission: RoleType.UNLOCK)],
      );
      await tester.tap(find.text('Orm'));
      await tester.pump();
      first.complete();
      await tester.pump();
      expect(find.textContaining('Checking'), findsOneWidget);
      second.complete();
      await tester.pumpAndSettle();
      expect(find.text('• Unlock'), findsOneWidget);
    });

    testWidgets('being refused says why, and leaves it open', (tester) async {
      await open(tester, _rollout());
      await choose(tester, transfer);
      await tap(tester, find.text('Orm'));
      api.refuse = _refused(409, 'It has been changed by Fwend');
      await tap(tester, button(transfer));
      expect(find.text("Ownership wasn't transferred"), findsOneWidget);
      expect(find.text('It has been changed by Fwend'), findsOneWidget);
      expect(client.snackbars, isEmpty);
      expect(canPress(tester, transfer), isTrue);
    });

    testWidgets('keeps the keyboard where it is needed', (tester) async {
      await open(tester, _rollout());
      await choose(tester, transfer);
      expect(focused(tester), 'search');
      await tap(tester, find.text('Orm'));
      expect(focused(tester), 'Change');
      await tap(tester, find.text('Change'));
      expect(focused(tester), 'search');
    });

    testWidgets('fits in a narrow window', (tester) async {
      await open(tester, _rollout());
      api.check = ScheduledRolloutOwnerCheck(
        willPause: true,
        enablerProblems: [_reason('หลิงหลิง ศิริลักษณ์ คอง')],
        ownerProblems: [_reason('鄺玲玲', permission: RoleType.LOCK)],
      );
      await choose(tester, transfer);
      await tap(tester, find.text('Orm'));
      tester.view.physicalSize = const Size(360, 700);
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
      expect(find.text('• Lock'), findsOneWidget);
    });
  });

  testWidgets('an answer to what was typed before is dropped', (tester) async {
    await open(tester, _rollout());
    await choose(tester, 'Transfer ownership');
    final slow = api.slow['fio'] = Completer();
    await tester.enterText(find.byType(TextField), 'fio');
    await tester.pump(const Duration(milliseconds: 300));
    await search(tester, 'tof');
    slow.complete();
    await tester.pumpAndSettle();
    expect(find.text('Tofu'), findsOneWidget);
    expect(find.text('Fiona'), findsNothing);
    expect(api.searched, ['r fio', 'r tof']);
  });

  testWidgets('an answer to what was typed before is dropped while they type', (
    tester,
  ) async {
    await open(tester, _rollout());
    await choose(tester, 'Transfer ownership');
    final slow = api.slow['fio'] = Completer();
    await tester.enterText(find.byType(TextField), 'fio');
    await tester.pump(const Duration(milliseconds: 300));
    await tester.enterText(find.byType(TextField), 'tof');
    slow.complete();
    await tester.pump(const Duration(milliseconds: 100));
    expect(find.text('Fiona'), findsNothing);
    await tester.pumpAndSettle();
    expect(find.text('Tofu'), findsOneWidget);
  });

  testWidgets('of those already found, only who still matches is shown while '
      'they type', (tester) async {
    await open(tester, _rollout());
    await choose(tester, 'Transfer ownership');
    await search(tester, 'o');
    for (final n in ['Orm', 'Fiona', 'Tofu']) {
      expect(find.text(n), findsOneWidget);
    }
    // by email, whatever its case, before the search starts and until it answers
    final slow = api.slow['FIONA@'] = Completer();
    await tester.enterText(find.byType(TextField), 'FIONA@ ');
    await tester.pump();
    for (var i = 0; i < 2; i++) {
      expect(find.text('Fiona'), findsOneWidget);
      expect(find.text('Orm'), findsNothing);
      expect(find.text('Tofu'), findsNothing);
      await tester.pump(const Duration(milliseconds: 300));
    }
    expect(api.searched, ['r o', 'r FIONA@']);
    // and by name
    await tester.enterText(find.byType(TextField), 'to');
    await tester.pump();
    expect(find.text('Tofu'), findsOneWidget);
    expect(find.text('Fiona'), findsNothing);
    slow.complete();
    await tester.pumpAndSettle();
  });

  testWidgets('nobody is said to match only once the search has answered', (
    tester,
  ) async {
    await open(tester, _rollout());
    await choose(tester, 'Transfer ownership');
    await search(tester, 'fio');
    await tester.enterText(find.byType(TextField), 'fiolling');
    await tester.pump();
    expect(find.text('Fiona'), findsNothing);
    expect(find.textContaining('Nobody you can choose'), findsNothing);
    await tester.pump(const Duration(milliseconds: 300));
    await tester.pumpAndSettle();
    expect(find.textContaining('matches “fiolling”'), findsOneWidget);
    // what is still said is of the earlier search
    await tester.enterText(find.byType(TextField), 'fio');
    await tester.pump();
    expect(find.textContaining('matches “fiolling”'), findsOneWidget);
    await tester.pump(const Duration(milliseconds: 300));
    await tester.pumpAndSettle();
    expect(find.text('Fiona'), findsOneWidget);
  });

  testWidgets('its editors are shown while they type only if they match', (
    tester,
  ) async {
    await open(tester, _rollout());
    await choose(tester, 'Transfer ownership');
    expect(find.text('Current editors'), findsOneWidget);
    expect(find.text('Orm'), findsOneWidget);
    await tester.enterText(find.byType(TextField), 'or');
    await tester.pump();
    expect(find.text('Orm'), findsOneWidget);
    await tester.enterText(find.byType(TextField), 'tof');
    await tester.pump();
    expect(find.text('Orm'), findsNothing);
    expect(find.text('Current editors'), findsNothing);
    // they can still be chosen if searching fails, or nothing is typed
    api.refusePeople = ApiException(500, 'keep silent');
    await tester.pump(const Duration(milliseconds: 300));
    await tester.pumpAndSettle();
    expect(find.textContaining("Couldn't search for people"), findsOneWidget);
    expect(find.text('Orm'), findsOneWidget);
    await tester.enterText(find.byType(TextField), '');
    await tester.pump();
    expect(find.text('Orm'), findsOneWidget);
    await tester.pumpAndSettle();
  });

  testWidgets('the server leaves out those who can not be chosen', (
    tester,
  ) async {
    await open(tester, _rollout());
    await choose(tester, 'Transfer ownership');
    await search(tester, 'fio');
    expect(api.leftOut.last, {'id-Ling'});
    await tap(tester, find.text('Cancel'));
    await choose(tester, 'Editors');
    await search(tester, 'fio');
    expect(api.leftOut.last, {'id-Ling', 'id-Orm'});
    await tap(tester, find.text('Fiona'));
    await search(tester, 'tof');
    expect(api.leftOut.last, {'id-Ling', 'id-Orm', 'id-Fiona'});
  });

  testWidgets('an editor who is removed can be found again at once', (
    tester,
  ) async {
    await open(tester, _rollout());
    await choose(tester, 'Editors');
    await search(tester, 'orm');
    expect(find.textContaining('Nobody you can choose'), findsOneWidget);
    await tap(tester, find.byTooltip('Remove Orm'));
    expect(find.textContaining('Nobody you can choose'), findsNothing);
    expect(api.searched, ['r orm', 'r orm']);
    await tap(tester, find.text('Orm'));
    expect(find.byTooltip('Remove Orm'), findsOneWidget);
    // nothing is typed any more, so there is nothing to search for
    expect(api.searched, hasLength(2));
    expect(find.textContaining('Nobody you can choose'), findsNothing);
  });

  testWidgets('an answer from before an editor was removed is dropped', (
    tester,
  ) async {
    await open(tester, _rollout());
    await choose(tester, 'Editors');
    final slow = api.slow['orm'] = Completer();
    await tester.enterText(find.byType(TextField), 'orm');
    await tester.pump(const Duration(milliseconds: 300));
    api.slow.remove('orm');
    await tester.tap(find.byTooltip('Remove Orm'));
    await tester.pumpAndSettle();
    expect(find.text('Orm'), findsOneWidget);
    slow.complete();
    await tester.pumpAndSettle();
    expect(find.text('Orm'), findsOneWidget);
    expect(find.textContaining('Nobody you can choose'), findsNothing);
  });

  testWidgets('removing an editor while typing searches once', (tester) async {
    await open(tester, _rollout());
    await choose(tester, 'Editors');
    await tester.enterText(find.byType(TextField), 'orm');
    await tester.tap(find.byTooltip('Remove Orm'));
    await tester.pumpAndSettle();
    await tester.pump(const Duration(milliseconds: 300));
    await tester.pumpAndSettle();
    expect(api.searched, ['r orm']);
    expect(find.text('Orm'), findsOneWidget);
  });

  testWidgets('a search is only repeated when who is left out changes', (
    tester,
  ) async {
    await open(tester, _rollout());
    await choose(tester, 'Editors');
    await search(tester, 'fio');
    await tap(tester, find.text('Fiona'));
    await search(tester, 'tof');
    api.refuse = ApiException(500, 'keep silent');
    await tap(tester, button('Save'));
    expect(api.searched, ['r fio', 'r tof']);
    expect(find.text('Tofu'), findsOneWidget);
  });

  testWidgets('someone who becomes an editor goes from what was found', (
    tester,
  ) async {
    await open(tester, _rollout());
    await choose(tester, 'Editors');
    await search(tester, 'o');
    expect(find.text('Fiona'), findsOneWidget);
    expect(find.text('Tofu'), findsOneWidget);
    await tap(tester, find.text('Fiona'));
    // only as an editor
    expect(find.text('Fiona'), findsOneWidget);
    expect(find.byTooltip('Remove Fiona'), findsOneWidget);
    expect(find.text('Tofu'), findsNothing);
    await search(tester, 'o');
    expect(find.text('Fiona'), findsOneWidget);
    expect(find.text('Tofu'), findsOneWidget);
  });

  testWidgets('a search that is waited for leaves the field a text field', (
    tester,
  ) async {
    final semantics = tester.ensureSemantics();
    await open(tester, _rollout());
    await choose(tester, 'Transfer ownership');
    SemanticsRole role() =>
        tester.getSemantics(find.byType(TextField)).getSemanticsData().role;
    final before = role();
    final slow = api.slow['fio'] = Completer();
    await tester.enterText(find.byType(TextField), 'fio');
    await tester.pump(const Duration(milliseconds: 300));
    await tester.pump();
    expect(find.byType(CircularProgressIndicator), findsOneWidget);
    expect(role(), before);
    slow.complete();
    await tester.pumpAndSettle();
    expect(find.text('Fiona'), findsOneWidget);
    semantics.dispose();
  });

  group('its editors', () {
    testWidgets('are changed by its owner', (tester) async {
      await open(tester, _rollout());
      await choose(tester, 'Editors');
      expect(find.text('1 editor'), findsOneWidget);
      expect(canPress(tester, 'Save'), isFalse);
      // neither its owner nor someone who is one already
      await search(tester, 'm');
      expect(find.text('Nobody you can choose matches “m”'), findsOneWidget);
      await search(tester, 'o');
      expect(find.text('Orm'), findsOneWidget);
      await tap(tester, find.text('Fiona'));
      await tap(tester, find.byTooltip('Remove Orm'));
      expect(api.did, isEmpty);
      await tap(tester, button('Save'));
      expect(api.did, ['editors id-Fiona']);
      expect(said(), 'The editors of Always Wonder have been saved');
      expect(button('Save'), findsNothing);
    });

    testWidgets('can only be looked at by others, admins included', (
      tester,
    ) async {
      await open(tester, _rollout(owner: 'Fiona', admin: true));
      await choose(tester, 'Editors');
      expect(find.text('Orm'), findsOneWidget);
      expect(
        find.text('Only Fiona, who owns this rollout, can change its editors.'),
        findsOneWidget,
      );
      expect(find.byTooltip('Remove Orm'), findsNothing);
      expect(find.byType(TextField), findsNothing);
      expect(button('Save'), findsNothing);
    });

    testWidgets('being refused names who it was about, and keeps the choice', (
      tester,
    ) async {
      await open(tester, _rollout());
      api.refuse = _refused(400, 'id-Tofu is not someone who can see it');
      await choose(tester, 'Editors');
      await search(tester, 'tofu');
      await tap(tester, find.text('Tofu'));
      await tap(tester, button('Save'));
      expect(find.text('Tofu is not someone who can see it'), findsOneWidget);
      expect(find.byTooltip('Remove Tofu'), findsOneWidget);
      expect(canPress(tester, 'Save'), isTrue);
      await tap(tester, find.byTooltip('Remove Tofu'));
      expect(find.textContaining('not someone'), findsNothing);
      // back to who it had
      expect(canPress(tester, 'Save'), isFalse);
    });

    testWidgets('are changed by an owner who is not an administrator', (
      tester,
    ) async {
      client.userMaySearchPeople = false;
      await open(tester, _rollout());
      await choose(tester, 'Editors');
      await tap(tester, find.byTooltip('Remove Orm'));
      expect(find.text('No editors yet'), findsOneWidget);
      await search(tester, 'fio');
      await tap(tester, find.text('Fiona'));
      await tap(tester, button('Save'));
      expect(api.did, ['editors id-Fiona']);
    });

    testWidgets('are shown a few at a time, the newest first', (tester) async {
      await open(tester, _rollout());
      api.editors = [
        for (final n in ['Orm', 'Uni', 'Chago', 'Juad', 'Kwong', 'Isaan'])
          _anemic(n),
      ];
      await choose(tester, 'Editors');
      expect(find.text('Kwong'), findsOneWidget);
      expect(find.text('Isaan'), findsNothing);
      await search(tester, 'fio');
      await tap(tester, find.text('Fiona'));
      expect(find.text('7 editors'), findsOneWidget);
      expect(find.byTooltip('Remove Fiona'), findsOneWidget);
      await tap(tester, find.text('Show all 7'));
      expect(find.byTooltip('Remove Isaan'), findsOneWidget);
      expect(find.textContaining('Show all'), findsNothing);
    });

    testWidgets('keep the keyboard on the next one as each is removed', (
      tester,
    ) async {
      await open(tester, _rollout());
      api.editors = [_anemic('Orm'), _anemic('Uni'), _anemic('Chago')];
      await choose(tester, 'Editors');
      await tap(tester, find.byTooltip('Remove Uni'));
      expect(focused(tester), 'Remove Chago');
      await tap(tester, find.byTooltip('Remove Chago'));
      expect(focused(tester), 'Remove Orm');
      await tap(tester, find.byTooltip('Remove Orm'));
      expect(focused(tester), 'search');
    });

    testWidgets('that could not be read can not be replaced', (tester) async {
      await open(tester, _rollout());
      api.refuseEditors = ApiException(500, 'keep silent');
      await choose(tester, 'Editors');
      expect(find.textContaining("Couldn't load its editors"), findsOneWidget);
      expect(find.text('No editors yet'), findsNothing);
      expect(canPress(tester, 'Save'), isFalse);
    });
  });

  group('taking ownership', () {
    ScheduledRollout ownerless() => _rollout(
      owner: 'Orm',
      canEdit: false,
      problem: ScheduledRolloutProblemCode.OWNER_ARCHIVED,
    );

    testWidgets('is for anyone who can see it, once its owner has gone', (
      tester,
    ) async {
      await open(tester, ownerless());
      await tap(tester, find.widgetWithText(OutlinedButton, 'Take ownership'));
      expect(find.textContaining('This rollout becomes yours, as Orm is'), findsOneWidget);
      expect(api.did, isEmpty);
      await tap(tester, button('Take ownership'));
      expect(api.did, ['take ownership']);
      expect(find.textContaining('Owner: Ling'), findsOneWidget);
      expect(find.text('Take ownership'), findsNothing);
      expect(find.text('Resume'), findsOneWidget);
    });

    testWidgets('is offered when the owner of a draft goes meanwhile', (
      tester,
    ) async {
      ScheduledRollout draft({ScheduledRolloutProblemCode? problem}) =>
          _rollout(
            owner: 'Orm',
            canEdit: false,
            status: ScheduledRolloutStatus.DRAFT,
            problem: problem,
          );
      await open(tester, draft());
      expect(find.text('Take ownership'), findsNothing);
      // someone going doesn't change what they own
      api.rollout = draft(problem: ScheduledRolloutProblemCode.OWNER_ARCHIVED);
      await tester.pump(const Duration(minutes: 5));
      await tester.pumpAndSettle();
      expect(find.text('Take ownership'), findsOneWidget);
    });

    testWidgets('says why it was refused', (tester) async {
      await open(tester, ownerless());
      api.refuse = _refused(409, 'You can not unlock kwong_pastry');
      await tap(tester, find.text('Take ownership'));
      await tap(tester, button('Take ownership'));
      expect(find.text('You can not unlock kwong_pastry'), findsOneWidget);
    });

    testWidgets('is not offered while its owner is there', (tester) async {
      await open(tester, _rollout(owner: 'Orm'));
      expect(find.text('Take ownership'), findsNothing);
    });
  });

  group('taking over from whoever enabled it', () {
    for (final reason in [
      ScheduledRolloutPauseReason.ENABLER_ARCHIVED,
      ScheduledRolloutPauseReason.NO_PERMISSION,
    ]) {
      testWidgets('is offered when it paused for $reason', (tester) async {
        await open(tester, _rollout(reason: reason));
        await tap(tester, find.widgetWithText(OutlinedButton, 'Take over'));
        expect(find.textContaining('in your name'), findsOneWidget);
        await tap(tester, button('Take over'));
        expect(api.did, ['take over']);
        expect(find.text('Take over'), findsNothing);
        expect(find.text('Resume'), findsOneWidget);
      });
    }

    testWidgets('is only for those who can edit it, and when it is needed', (
      tester,
    ) async {
      await open(
        tester,
        _rollout(
          canEdit: false,
          reason: ScheduledRolloutPauseReason.ENABLER_ARCHIVED,
        ),
      );
      expect(find.text('Take over'), findsNothing);
    });

    test('is not for one that someone paused, or that is archived', () {
      expect(actionsFor(_rollout()), isNot(contains(RolloutAction.takeOver)));
      expect(
        actionsFor(
          _rollout(
            reason: ScheduledRolloutPauseReason.ENABLER_ARCHIVED,
            problem: ScheduledRolloutProblemCode.OWNER_ARCHIVED,
            archivedAt: _ten,
          ),
        ),
        {RolloutAction.unarchive},
      );
    });
  });
}
