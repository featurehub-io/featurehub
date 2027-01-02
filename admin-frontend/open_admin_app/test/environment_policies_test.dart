import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/environment_policies_route.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policies_bloc.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/environments/env_list_widget.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

const _pid = 'pid-kwong-pastry';

EnvironmentPolicy _policy(
  String name, {
  EnvironmentPolicyColour colour = EnvironmentPolicyColour.TEAL,
  bool locked = false,
  bool retired = false,
  bool ai = true,
  bool deleteWarning = true,
  bool legacyProduction = false,
  bool original = false,
  int version = 1,
  List<EnvironmentPolicyUse>? environments,
}) =>
    EnvironmentPolicy(
        id: 'policy-$name',
        name: name,
        colour: colour,
        lockDefault: locked,
        retireDefault: retired,
        aiChanges: ai,
        deleteWarning: deleteWarning,
        legacyProduction: legacyProduction,
        originalProduction: original,
        version: version,
        environments: environments);

EnvironmentPolicyUse _use(String name, String application) => EnvironmentPolicyUse(
    id: 'env-$name', name: name, applicationId: 'app-$application', applicationName: application);

EnvironmentPolicy _production() => _policy('production',
    colour: EnvironmentPolicyColour.RED,
    locked: true,
    ai: false,
    legacyProduction: true,
    original: true,
    version: 3,
    environments: [_use('ormkorn', 'Uni'), _use('kornaphat', 'Uni'), _use('juad', 'Fwend')]);

EnvironmentPolicy _isaan({int version = 1}) => _policy('isaan',
    retired: true, deleteWarning: false, version: version, environments: [_use('kohn kaen', 'Uni')]);

EnvironmentPolicy _tofu() => _policy('tofu', colour: EnvironmentPolicyColour.AMBER, version: 7);

Environment _env(String name, {EnvironmentPolicy? policy, String? after}) => Environment(
    id: 'env-$name',
    name: name,
    applicationId: 'app-uni',
    version: 2,
    policy: policy,
    priorEnvironmentId: after == null ? null : 'env-$after');

class _StreamValley implements StreamValley {
  final portfolioId = BehaviorSubject<String?>.seeded(_pid);

  @override
  Stream<String?> get currentPortfolioIdStream => portfolioId.stream;

  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream => const Stream.empty();

  @override
  Stream<String?> get currentAppIdStream => Stream.value('app-uni');

  @override
  Stream<List<Group>> get currentPortfolioGroupsStream => const Stream.empty();

  @override
  Future<void> refreshWebhookTypes() async {}

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _PolicyApi implements EnvironmentPolicyServiceApi {
  List<EnvironmentPolicy> policies = [_production(), _isaan()];
  final created = <CreateEnvironmentPolicy>[];
  final updated = <UpdateEnvironmentPolicy>[];
  final deleted = <String>[];
  final includeEnvironments = <bool?>[];

  /// told of each policy that is updated
  void Function(EnvironmentPolicy was, UpdateEnvironmentPolicy update)? onUpdated;

  /// when set, reads and updates wait for it
  Completer<void>? hold;

  /// when set, the next read, create, update or delete fails with it
  Object? readFails, createFails, updateFails, deleteFails;

  @override
  Future<EnvironmentPolicyList> listEnvironmentPolicies(String id, {options, bool? includeEnvironments}) async {
    this.includeEnvironments.add(includeEnvironments);
    final read = List.of(policies);
    if (hold != null) await hold!.future;
    final fails = readFails;
    readFails = null;
    if (fails != null) throw fails;
    return EnvironmentPolicyList(policies: read);
  }

  @override
  Future<EnvironmentPolicy> createEnvironmentPolicy(String id, CreateEnvironmentPolicy policy, {options}) async {
    created.add(policy);
    final fails = createFails;
    createFails = null;
    if (fails != null) throw fails;
    final made = _policy(policy.name, colour: policy.colour!, locked: policy.lockDefault!, retired: policy.retireDefault!);
    policies = [...policies, made];
    return made;
  }

  @override
  Future<EnvironmentPolicy> updateEnvironmentPolicy(String id, String policyId, UpdateEnvironmentPolicy update,
      {options}) async {
    updated.add(update);
    if (hold != null) await hold!.future;
    final fails = updateFails;
    updateFails = null;
    if (fails != null) throw fails;
    final old = policies.firstWhere((p) => p.id == policyId);
    final now = old.copyWith(
        name: update.name, legacyProduction: update.legacyProduction, version: old.version + 1);
    onUpdated?.call(old, update);
    policies = [for (final p in policies) p.id == policyId ? now : p];
    return now;
  }

  @override
  Future<void> deleteEnvironmentPolicy(String id, String policyId, int version, {options, String? replacementId}) async {
    deleted.add('$policyId@$version to $replacementId');
    final fails = deleteFails;
    deleteFails = null;
    if (fails != null) throw fails;
    policies = policies.where((p) => p.id != policyId).toList();
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _ApplicationApi implements ApplicationServiceApi {
  List<Application> applications = [];

  /// the server the application's environments are read from
  _EnvironmentServer? server;

  /// when set, the application is read once this is done
  Completer<void>? reading;

  Future<Application> _application() async {
    await reading?.future;
    return Application(id: 'app-uni', name: 'Uni', description: '', version: 1, environments: server!.read());
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => switch (invocation.memberName) {
        #findApplications => Future.value(applications),
        #getApplication => _application(),
        _ => super.noSuchMethod(invocation),
      };
}

/// The application's environments as the server has them. It refuses a change sent with an older version than the
/// environment has, and gives each one that is changed a new version.
class _EnvironmentServer {
  List<Environment> environments;

  _EnvironmentServer(this.environments);

  /// as a client gets them: a client changing its own doesn't change these
  List<Environment> read() => [for (final e in environments) e.copyWith()];

  Environment operator [](String name) => environments.firstWhere((e) => e.name == name);

  /// Someone changes the environment [name], or a change to its policy does.
  void change(String name, {String? to, EnvironmentPolicy? policy}) {
    final env = this[name];
    env.name = to ?? env.name;
    env.policy = policy ?? env.policy;
    env.version++;
  }

  Environment update(UpdateEnvironmentV2 sent, List<EnvironmentPolicy> policies) {
    final env = environments.firstWhere((e) => e.id == sent.id);
    if (sent.version != env.version) throw ApiException(422, 'changed since');
    if (sent.name != null && environments.any((e) => e.id != env.id && e.name == sent.name)) {
      throw ApiException(409, 'the name is taken');
    }
    env.name = sent.name ?? env.name;
    if (sent.policyId != null) {
      env.policy = policies.firstWhere((p) => p.id == sent.policyId);
    } else if (sent.removePolicy == true) {
      env.policy = null;
    }
    env.version++;
    return env;
  }

  List<Environment> order(List<Environment> sent) {
    if (sent.any((e) => e.version != environments.firstWhere((o) => o.id == e.id).version)) {
      throw ApiException(400, 'changed since');
    }
    for (final e in sent) {
      environments.firstWhere((o) => o.id == e.id)
        ..priorEnvironmentId = e.priorEnvironmentId
        ..version += 1;
    }
    return read();
  }
}

class _EnvironmentApi implements EnvironmentServiceApi {
  final sent = <UpdateEnvironmentV2>[];
  _EnvironmentServer? server;
  List<EnvironmentPolicy> Function()? policies;

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName == #updateEnvironmentOnApplication) {
      final update = invocation.positionalArguments[1] as UpdateEnvironmentV2;
      sent.add(update);
      return Future.sync(() => server?.update(update, policies!()) ?? _env('sent'));
    }
    if (invocation.memberName == #environmentOrdering) {
      return Future.sync(() => server!.order(invocation.positionalArguments[1] as List<Environment>));
    }
    return super.noSuchMethod(invocation);
  }
}

class _Client implements ManagementRepositoryClientBloc {
  final snackbars = <Widget?>[];
  final errors = <Object?>[];
  bool admin = true;

  /// the groups and service accounts of the application aren't read
  @override
  bool get userIsCurrentPortfolioAdmin => false;

  @override
  final _StreamValley streamValley = _StreamValley();

  @override
  final _PolicyApi environmentPolicyServiceApi = _PolicyApi();

  @override
  final _ApplicationApi applicationServiceApi = _ApplicationApi();

  @override
  final _EnvironmentApi environmentServiceApi = _EnvironmentApi();

  @override
  String? currentPid = _pid;

  @override
  void addSnackbar(Widget? content) => snackbars.add(content);

  @override
  bool isPortfolioOrSuperAdmin(String? pid) => admin;

  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle, bool showDetails = true, String messageBody = ''}) async =>
      errors.add(e);

  @override
  void customError({String messageTitle = 'failure', String messageBody = ''}) => errors.add(messageTitle);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// The Environments page's bloc: what the page uses of it.
class _ManageAppBloc implements ManageAppBloc {
  @override
  final _Client mrClient;

  /// when set, the next create or update is refused with it
  Object? saveFails;
  bool orderSaves = true;
  bool deletes = true;

  final environments = BehaviorSubject<List<Environment>>();

  /// what was sent, as "name: policy id"
  final created = <String>[];
  final updated = <String>[];
  final deleted = <String>[];
  final orders = <List<String>>[];

  _ManageAppBloc(this.mrClient);

  void _refuse() {
    final fails = saveFails;
    saveFails = null;
    if (fails != null) throw fails;
  }

  @override
  String? applicationId = 'app-uni';

  @override
  final newEnvironmentWanted = ValueNotifier<bool>(false);

  @override
  Portfolio? get portfolio => null;

  @override
  Stream<List<Environment>> get environmentsStream => environments.stream;

  @override
  Future<Environment> createEnv(String name, String? policyId) async {
    _refuse();
    created.add('$name: $policyId');
    return _env(name);
  }

  @override
  Future<void> updateEnv(Environment env, {String? name, bool changePolicy = false, String? policyId}) async {
    _refuse();
    updated.add('${name ?? 'same name'}: ${changePolicy ? policyId : 'same policy'}');
  }

  @override
  Future<void> refreshEnvironments() async {}

  @override
  Future<bool> updateEnvs(String appId, List<Environment> envs) async {
    orders.add([for (final e in envs) '${e.name} after ${e.priorEnvironmentId}']);
    return orderSaves;
  }

  @override
  Future<bool> deleteEnv(String eid) async {
    deleted.add(eid);
    return deletes;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

Future<void> _pump(WidgetTester tester, _Client client, Widget page, {Size size = const Size(1600, 2400)}) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(BlocProvider<ManagementRepositoryClientBloc>(
      creator: (_, _) => client,
      child: MaterialApp(
        theme: myTheme,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(body: page),
      )));
  await _settle(tester);
}

/// The streams are made outside the test's fake time, so are heard in real time.
Future<void> _settle(WidgetTester tester) async {
  await tester.runAsync(pumpEventQueue);
  await tester.pumpAndSettle();
}

Finder _id(String id) => find.byWidgetPredicate((w) => w is FHTestId && w.id == id, description: 'test id $id');

Future<void> _tap(WidgetTester tester, Finder finder) async {
  await tester.ensureVisible(finder);
  await tester.pumpAndSettle();
  await tester.tap(finder);
  await _settle(tester);
}

/// What is copied after the mouse is dragged over [text].
Future<String?> _copied(WidgetTester tester, Finder text) async {
  String? copied;
  tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
    if (call.method == 'Clipboard.setData') copied = (call.arguments as Map)['text'] as String;
    return null;
  });
  addTearDown(() => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, null));
  final box = tester.getRect(text);
  final mouse = await tester.startGesture(box.topLeft + const Offset(0.5, 1.0), kind: PointerDeviceKind.mouse);
  await tester.pump();
  await mouse.moveTo(box.center);
  await tester.pump();
  await mouse.moveTo(box.bottomRight - const Offset(0.5, 1.0));
  await tester.pump();
  await mouse.up();
  await tester.pumpAndSettle();
  await tester.sendKeyDownEvent(LogicalKeyboardKey.controlLeft);
  await tester.sendKeyEvent(LogicalKeyboardKey.keyC);
  await tester.sendKeyUpEvent(LogicalKeyboardKey.controlLeft);
  await tester.pumpAndSettle();
  return copied;
}

Future<void> _type(WidgetTester tester, String id, String text) async {
  await tester.enterText(find.descendant(of: _id(id), matching: find.byType(TextField)), text);
  await tester.pumpAndSettle();
}

/// The text in the field [id].
String _typed(WidgetTester tester, String id) => tester
    .widget<TextField>(find.descendant(of: _id(id), matching: find.byType(TextField)))
    .controller!
    .text;

bool _enabled(WidgetTester tester, String id) =>
    tester.widget<ButtonStyleButton>(find.descendant(of: _id(id), matching: find.bySubtype<ButtonStyleButton>())).enabled;

void main() {
  late _Client client;
  late _PolicyApi api;

  setUp(() {
    client = _Client();
    api = client.environmentPolicyServiceApi;
  });

  tearDown(() => expect(client.errors, isEmpty));

  group('the Environment policies page', () {
    late EnvironmentPoliciesBloc bloc;

    setUp(() => bloc = EnvironmentPoliciesBloc(client, readEnvironmentsWithoutPolicy: true));

    tearDown(() => bloc.dispose());

    Future<void> pumpPage(WidgetTester tester, {Size size = const Size(1600, 2400)}) => _pump(
        tester,
        client,
        BlocProvider<EnvironmentPoliciesBloc>(creator: (_, _) => bloc, child: const EnvironmentPoliciesRoute()),
        size: size);

    Finder card(String name) => find.ancestor(of: _id('environment-policy-edit-$name'), matching: find.byType(Card));

    Finder on(String name, String text) => find.descendant(of: card(name), matching: find.text(text));

    testWidgets('shows what each policy means, and its environments under headings that say what they are',
        (tester) async {
      await pumpPage(tester);

      expect(api.includeEnvironments, everyElement(isTrue));
      for (final fact in [
        'Locked when created', 'Available (un-retired) when created', "AI agents can't make changes", 'Original production policy',
        'Application', 'Environments',
        'Uni', 'ormkorn, kornaphat', 'Fwend', 'juad',
      ]) {
        expect(on('production', fact), findsOneWidget, reason: fact);
      }
      for (final fact in ['Unlocked when created', 'Retired when created', 'AI agents can make changes', 'kohn kaen']) {
        expect(on('isaan', fact), findsOneWidget, reason: fact);
      }
      expect(find.text('No delete warning'), findsNothing);
      // production has it, but it isn't one of the things shown
      expect(find.textContaining('legacy "production" field'), findsNothing);
    });

    testWidgets('says which facts are defaults for features, and which are about the environment', (tester) async {
      await pumpPage(tester);

      Finder beside(String label) => find.ancestor(of: on('production', label), matching: find.byType(Wrap)).first;
      Finder fact(String label, String text) => find.descendant(of: beside(label), matching: find.text(text));

      for (final text in ['Locked when created', 'Available (un-retired) when created']) {
        expect(fact('Feature defaults:', text), findsOneWidget, reason: text);
        expect(fact('Environment settings:', text), findsNothing, reason: text);
      }
      expect(fact('Environment settings:', "AI agents can't make changes"), findsOneWidget);
      expect(fact('Feature defaults:', "AI agents can't make changes"), findsNothing);
    });

    testWidgets('with every environment on a policy, the No policy box is only its title and facts', (tester) async {
      await pumpPage(tester);

      expect(find.text('No policy (default)'), findsOneWidget);
      expect(find.text('Every environment has a policy.'), findsNothing);
    });

    testWidgets('a policy no environment has says so, with no headings', (tester) async {
      api.policies = [_tofu()];
      await pumpPage(tester);

      expect(on('tofu', 'Not used by any environment yet.'), findsOneWidget);
      expect(on('tofu', 'Application'), findsNothing);
    });

    for (final (what, size) in [('wide', const Size(1600, 2400)), ('phone', const Size(420, 2400))]) {
      testWidgets('an environment with no policy is listed under its application and given one, on a $what screen',
          (tester) async {
        client.applicationServiceApi.applications = [
          Application(id: 'app-uni', name: 'Uni', version: 1, environments: [
            _env('ormkorn', policy: _production()),
            _env('abu chicken kwong'),
          ]),
        ];
        await pumpPage(tester, size: size);

        final name = find.text('abu chicken kwong');
        final picker = _id('environment-policy-assign-Uni-abu chicken kwong');
        expect(name, findsOneWidget);
        expect(find.text('Environment'), findsOneWidget);
        // the name has the room to be read: at most two lines
        expect(tester.getSize(name).height, lessThanOrEqualTo(40.0));

        await _tap(tester, picker);
        await _tap(tester, find.widgetWithText(PolicyChip, 'isaan').last);

        final sent = client.environmentServiceApi.sent.single;
        expect((sent.id, sent.version, sent.policyId), ('env-abu chicken kwong', 2, 'policy-isaan'));
      });
    }

    testWidgets('the original production policy can be renamed, but offers no delete', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-edit-production'));

      expect(find.text('Used by 3 environments in this portfolio.'), findsOneWidget);
      expect(_id('environment-policy-delete'), findsNothing);

      await _type(tester, 'environment-policy-name', 'live');
      await _tap(tester, _id('environment-policy-save'));

      final sent = api.updated.single;
      expect((sent.name, sent.version), ('live', 3));
      // what wasn't changed is sent as it was
      expect((sent.colour, sent.lockDefault, sent.retireDefault, sent.aiChanges, sent.deleteWarning, sent.legacyProduction),
          (EnvironmentPolicyColour.RED, true, false, false, true, true));
      expect(on('live', 'Original production policy'), findsOneWidget);
    });

    testWidgets('the editor has one heading above what new features start with', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-edit-isaan'));

      expect(find.text('Used by 1 environment in this portfolio.'), findsOneWidget);
      expect(find.text('Feature defaults'), findsOneWidget);
      expect(find.text('Applies when a feature is created.'), findsOneWidget);
    });

    testWidgets('its captions and labels can be selected and copied', (tester) async {
      await pumpPage(tester);

      for (final text in ['Environment policies are optional.', 'Locked when created', 'Feature defaults:', 'No policy (default)']) {
        expect(await _copied(tester, find.textContaining(text).first), contains(text));
      }
    });

    testWidgets('a policy is created with what is chosen for it', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-create'));

      await _type(tester, 'environment-policy-name', ' char-siu ');
      await _tap(tester, _id('environment-policy-colour-PINK'));
      expect(find.text('Colour: Pink'), findsOneWidget);
      await _tap(tester, find.text('Locked'));
      await _tap(tester, find.text('Retired'));
      await _tap(tester, find.text("Can't make changes"));
      await _tap(tester, _id('environment-policy-delete-warning'));
      await _tap(tester, _id('environment-policy-legacy-production'));
      await _tap(tester, _id('environment-policy-save'));

      expect(
          api.created.single,
          CreateEnvironmentPolicy(
              name: 'char-siu',
              colour: EnvironmentPolicyColour.PINK,
              lockDefault: true,
              retireDefault: true,
              aiChanges: false,
              deleteWarning: false,
              legacyProduction: true));
      expect(card('char-siu'), findsOneWidget);
      expect(_id('environment-policy-save'), findsNothing);
    });

    testWidgets('a new policy starts unlocked, available and open to AI, in a colour no other has', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-create'));
      await _type(tester, 'environment-policy-name', 'fwend');
      await _tap(tester, _id('environment-policy-save'));

      expect(
          api.created.single,
          CreateEnvironmentPolicy(
              name: 'fwend',
              // red is production's
              colour: EnvironmentPolicyColour.ORANGE,
              lockDefault: false,
              retireDefault: false,
              aiChanges: true,
              deleteWarning: true,
              legacyProduction: false));
    });

    testWidgets('a policy needs a name no other has, whatever its case', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-create'));

      await _tap(tester, _id('environment-policy-save'));
      expect(find.text('Enter a policy name.'), findsOneWidget);

      await _type(tester, 'environment-policy-name', 'Isaan');
      await _tap(tester, _id('environment-policy-save'));
      expect(find.text('This portfolio already has a policy called Isaan.'), findsOneWidget);
      expect(api.created, isEmpty);
    });

    testWidgets('a policy is deleted, and its environments moved to the one chosen', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-edit-isaan'));
      await _tap(tester, _id('environment-policy-delete'));

      expect(find.text('Delete the policy isaan?'), findsOneWidget);
      expect(find.text('Move its 1 environment to'), findsOneWidget);
      await _tap(tester, _id('environment-policy-replacement'));
      await _tap(tester, find.widgetWithText(PolicyChip, 'production').last);
      await _tap(tester, _id('confirm-delete'));

      expect(api.deleted, ['policy-isaan@1 to policy-production']);
      expect(card('isaan'), findsNothing);
      expect(_id('environment-policy-save'), findsNothing);
    });

    testWidgets("a deleted policy's environments are left with none unless one is chosen, and it can be kept",
        (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-edit-isaan'));
      await _tap(tester, _id('environment-policy-delete'));
      await _tap(tester, find.text('Keep it'));
      expect(_id('confirm-delete'), findsNothing);
      expect(api.deleted, isEmpty);

      await _tap(tester, _id('environment-policy-delete'));
      await _tap(tester, _id('confirm-delete'));
      expect(api.deleted, ['policy-isaan@1 to null']);
    });

    testWidgets('a delete refused as someone changed the policy says so, and the next try has their version',
        (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-edit-isaan'));
      await _tap(tester, _id('environment-policy-delete'));
      api.policies = [_production(), _isaan(version: 2)];
      api.deleteFails = ApiException(409, 'conflict');
      await _tap(tester, _id('confirm-delete'));

      expect(find.textContaining("The policy isaan wasn't deleted"), findsOneWidget);
      expect(card('isaan'), findsOneWidget);

      await _tap(tester, _id('environment-policy-delete'));
      await _tap(tester, _id('confirm-delete'));
      expect(api.deleted, ['policy-isaan@1 to null', 'policy-isaan@2 to null']);
    });

    testWidgets('changes not saved keep their policy open when another is picked', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-edit-isaan'));
      await _type(tester, 'environment-policy-name', 'kohn kaen');
      await _tap(tester, _id('environment-policy-edit-production'));

      expect(find.text('Finish or cancel the policy first.'), findsOneWidget);
      expect(_typed(tester, 'environment-policy-name'), 'kohn kaen');

      await _tap(tester, find.text('Cancel'));
      await _tap(tester, _id('environment-policy-edit-production'));
      expect(_typed(tester, 'environment-policy-name'), 'production');
    });

    testWidgets("while a policy is being saved it can't be closed or saved again", (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-edit-isaan'));
      await _type(tester, 'environment-policy-name', 'kohn kaen');
      final hold = api.hold = Completer();
      await _tap(tester, _id('environment-policy-save'));

      expect(_enabled(tester, 'environment-policy-save'), isFalse);
      expect(tester.widget<TextButton>(find.widgetWithText(TextButton, 'Cancel')).enabled, isFalse);

      api.hold = null;
      hold.complete();
      await _settle(tester);
      expect(api.updated, hasLength(1));
      expect(card('kohn kaen'), findsOneWidget);
    });

    testWidgets('a policy someone else changed meanwhile is not saved over, and what was typed is kept',
        (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-edit-isaan'));
      await _type(tester, 'environment-policy-name', 'kohn kaen');
      api.policies = [_production(), _isaan(version: 2)];
      api.updateFails = ApiException(409, 'conflict');
      await _tap(tester, _id('environment-policy-save'));

      expect(find.textContaining('someone else changed or deleted it. Close it and open it again'), findsOneWidget);
      expect(_typed(tester, 'environment-policy-name'), 'kohn kaen');

      await _tap(tester, find.text('Cancel'));
      await _tap(tester, _id('environment-policy-edit-isaan'));
      await _type(tester, 'environment-policy-name', 'kohn kaen');
      await _tap(tester, _id('environment-policy-save'));
      expect(api.updated.map((u) => u.version), [1, 2]);
    });

    testWidgets('a name taken meanwhile keeps the editor open with what was typed', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-create'));
      await _type(tester, 'environment-policy-name', 'chago');
      api.createFails = ApiException(409, 'conflict');
      await _tap(tester, _id('environment-policy-save'));

      expect(find.textContaining("The policy chago wasn't saved: the portfolio already has"), findsOneWidget);
      expect(_typed(tester, 'environment-policy-name'), 'chago');
    });

    testWidgets("a conflict whose policies can't be read again doesn't guess which it was", (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-edit-isaan'));
      await _type(tester, 'environment-policy-name', 'kohn kaen');
      api.updateFails = ApiException(409, 'conflict');
      api.readFails = ApiException(500, 'kwong pastry is closed');
      await _tap(tester, _id('environment-policy-save'));

      expect(client.errors.single, isA<ApiException>());
      client.errors.clear();
      await _tap(tester, _id('environment-policies-retry'));
      expect(card('isaan'), findsOneWidget);
    });

    testWidgets("changing portfolio shows none of the old one's policies, and Retry if the new one's can't be read",
        (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-policy-edit-isaan'));

      final hold = api.hold = Completer();
      api.readFails = ApiException(500, 'omu&co is away');
      client.currentPid = 'pid-omu';
      client.streamValley.portfolioId.add('pid-omu');
      await tester.runAsync(pumpEventQueue);
      await tester.pump();

      expect(card('isaan'), findsNothing);
      expect(_id('environment-policy-save'), findsNothing);
      expect(find.byType(CircularProgressIndicator), findsOneWidget);

      api.hold = null;
      hold.complete();
      await _settle(tester);
      expect(find.text("The portfolio's environment policies couldn't be read."), findsOneWidget);
      expect(client.errors.single, isA<ApiException>());
      client.errors.clear();

      api.policies = [_tofu()];
      await _tap(tester, _id('environment-policies-retry'));
      expect(card('tofu'), findsOneWidget);
      expect(_id('environment-policy-save'), findsNothing);
    });

    test('a read that finishes after a later one is not shown, and says it was not', () async {
      await pumpEventQueue();
      final hold = api.hold = Completer();
      final first = bloc.refresh();
      api.hold = null;

      api.policies = [_production()];
      expect(await bloc.refresh(), isTrue);
      hold.complete();
      expect(await first, isFalse);
      expect(bloc.policies!.map((p) => p.name), ['production']);
    });

    test('a read that finishes after the page has gone reports nothing', () async {
      await pumpEventQueue();
      final hold = api.hold = Completer();
      api.readFails = ApiException(500, 'kwong pastry is closed');
      final read = bloc.refresh();
      bloc.dispose();
      hold.complete();
      expect(await read, isFalse);
      expect(client.errors, isEmpty);
    });
  });

  group('the Environments page', () {
    late _ManageAppBloc bloc;

    setUp(() {
      api.policies = [_production(), _isaan(), _tofu()];
      bloc = _ManageAppBloc(client);
      // not in the order they are promoted in
      bloc.environments.add([
        _env('ormkorn', policy: _production(), after: 'lingling'),
        _env('isaan'),
        _env('lingling', policy: _isaan(), after: 'isaan'),
      ]);
    });

    Future<void> pumpPage(WidgetTester tester, {Size size = const Size(1600, 2400)}) => _pump(tester, client,
        BlocProvider<ManageAppBloc>(creator: (_, _) => bloc, child: const SingleChildScrollView(child: EnvListWidget())),
        size: size);

    Finder row(String name) => find.ancestor(of: _id('environment-open-$name'), matching: find.byType(Card));

    String? chosen(WidgetTester tester) => tester.widget<RadioGroup<String?>>(find.byType(RadioGroup<String?>)).groupValue;

    testWidgets('its labels can be selected and copied, and a click on one still opens the environment', (tester) async {
      await pumpPage(tester);

      final label = find.descendant(of: row('isaan'), matching: find.text('Unlocked when created'));
      expect(await _copied(tester, label), contains('Unlocked when created'));
      expect(_id('environment-delete'), findsNothing);

      await tester.tap(label, kind: PointerDeviceKind.mouse);
      await _settle(tester);
      expect(_id('environment-delete'), findsOneWidget);
    });

    testWidgets('lists the environments in the order they are promoted in, each with its policy', (tester) async {
      await pumpPage(tester);

      final tops = [for (final name in ['isaan', 'lingling', 'ormkorn']) tester.getTopLeft(row(name)).dy];
      expect(tops, orderedEquals([...tops]..sort()));
      expect(find.descendant(of: row('isaan'), matching: find.text('No policy')), findsOneWidget);
      expect(find.descendant(of: row('lingling'), matching: find.text('Retired when created')), findsOneWidget);
      expect(find.descendant(of: row('ormkorn'), matching: find.widgetWithText(PolicyChip, 'production')), findsOneWidget);
      expect(find.descendant(of: row('ormkorn'), matching: find.text("AI agents can't make changes")), findsOneWidget);
    });

    test('environments that follow each other in a circle are all still listed', () {
      final order = inPromotionOrder([_env('ling', after: 'orm'), _env('orm', after: 'ling'), _env('tofu')]);
      expect(order.map((e) => e.name), ['tofu', 'ling', 'orm']);
    });

    testWidgets('someone who is not a portfolio admin sees the list, and nothing to change it with', (tester) async {
      client.admin = false;
      await pumpPage(tester);

      expect(find.text('lingling'), findsOneWidget);
      expect(find.widgetWithText(PolicyChip, 'production'), findsOneWidget);
      expect(_id('environment-create'), findsNothing);
      expect(find.byTooltip('Move lingling up'), findsNothing);
      expect(find.byIcon(Icons.drag_indicator), findsNothing);
      // only portfolio admins may read which environments have each
      expect(api.includeEnvironments, isEmpty);
    });

    testWidgets('a new environment is created with the policy picked', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-create'));
      expect(chosen(tester), isNull);

      await _type(tester, 'environment-name', 'kohn kaen');
      await _tap(tester, _id('environment-policy-choice-tofu'));
      await _tap(tester, _id('environment-save'));

      expect(bloc.created, ['kohn kaen: policy-tofu']);
      expect(find.text('Pick an environment to edit'), findsOneWidget);
    });

    testWidgets('setup asks for a new environment, and the panel for it opens', (tester) async {
      bloc.newEnvironmentWanted.value = true;
      await pumpPage(tester);
      expect(_typed(tester, 'environment-name'), '');
      expect(bloc.newEnvironmentWanted.value, isFalse);
    });

    testWidgets('an environment is renamed and keeps its policy, or is given another or none', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-open-lingling'));
      expect(chosen(tester), 'policy-isaan');
      expect(_enabled(tester, 'environment-save'), isFalse);

      await _type(tester, 'environment-name', 'lingling kwong');
      await _tap(tester, _id('environment-save'));
      expect(bloc.updated, ['lingling kwong: same policy']);

      await _tap(tester, _id('environment-open-lingling'));
      await _tap(tester, _id('environment-policy-choice-tofu'));
      await _tap(tester, _id('environment-save'));
      expect(bloc.updated.last, 'same name: policy-tofu');

      await _tap(tester, _id('environment-open-lingling'));
      await _tap(tester, _id('environment-policy-choice-'));
      await _tap(tester, _id('environment-save'));
      expect(bloc.updated.last, 'same name: null');
    });

    testWidgets('an environment needs a name of two letters that no other has, whatever its case', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-open-lingling'));
      for (final (name, says) in [
        ('', 'Please enter an environment name'),
        ('o', 'Environment name needs to be at least 2 characters long'),
        ('Ormkorn', 'Ormkorn'),
      ]) {
        await _type(tester, 'environment-name', name);
        await _tap(tester, _id('environment-save'));
        expect(find.descendant(of: find.byType(EnvListWidget), matching: find.textContaining(says)), findsWidgets,
            reason: name);
      }
      expect(bloc.updated, isEmpty);
    });

    testWidgets('changes not saved keep their environment open when another is picked', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-open-lingling'));
      await _type(tester, 'environment-name', 'lingling kwong');
      await _tap(tester, _id('environment-open-ormkorn'));

      expect(find.text('Save or cancel your changes to lingling kwong first.'), findsOneWidget);
      expect(_typed(tester, 'environment-name'), 'lingling kwong');
    });

    testWidgets('policies can be picked and edited from an environment, but not created', (tester) async {
      await pumpPage(tester);
      for (final open in ['environment-open-lingling', 'environment-create']) {
        await _tap(tester, _id(open));
        expect(_id('environment-policy-choice-isaan'), findsOneWidget, reason: open);
        expect(_id('environment-policy-edit-isaan'), findsOneWidget, reason: open);
        expect(_id('environment-policy-create'), findsNothing, reason: open);
        expect(find.text('New policy'), findsNothing, reason: open);
      }
    });

    testWidgets('a policy deleted meanwhile is dropped when the save is refused, and it says so', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-open-lingling'));
      await _tap(tester, _id('environment-policy-choice-tofu'));
      api.policies = [_production(), _isaan()];
      bloc.saveFails = ApiException(400, 'no such policy');
      await _tap(tester, _id('environment-save'));

      expect(find.textContaining('someone deleted the policy tofu'), findsOneWidget);
      expect(chosen(tester), isNull);
      expect(_id('environment-policy-choice-tofu'), findsNothing);
    });

    testWidgets("policies that couldn't be read offer Retry, and nothing is saved until they are", (tester) async {
      api.readFails = ApiException(500, 'fiona is out');
      await pumpPage(tester);
      expect(client.errors.single, isA<ApiException>());
      client.errors.clear();

      await _tap(tester, _id('environment-create'));
      await _type(tester, 'environment-name', 'kohn kaen');
      expect(_enabled(tester, 'environment-save'), isFalse);

      await _tap(tester, _id('environment-policies-retry'));
      await _tap(tester, _id('environment-policy-choice-isaan'));
      await _tap(tester, _id('environment-save'));
      expect(bloc.created, ['kohn kaen: policy-isaan']);
    });

    testWidgets('deleting an environment warns more strongly when its policy says to', (tester) async {
      await pumpPage(tester);
      const strong = "Applications using its API keys will stop getting features. This can't be undone.";

      await _tap(tester, _id('environment-open-ormkorn'));
      await _tap(tester, _id('environment-delete'));
      expect(find.text(strong), findsOneWidget);
      await _tap(tester, find.text('Keep it'));
      expect(bloc.deleted, isEmpty);

      // isaan's policy has no warning, and an environment with no policy has none either
      for (final name in ['lingling', 'isaan']) {
        await _tap(tester, _id('environment-open-$name'));
        await _tap(tester, _id('environment-delete'));
        expect(find.text('Delete the environment $name?'), findsOneWidget);
        expect(find.text(strong), findsNothing);
        expect(find.text("This can't be undone."), findsOneWidget);
      }
      await _tap(tester, _id('confirm-delete'));
      expect(bloc.deleted, ['env-isaan']);
    });

    testWidgets('a click on Delete as soon as the page has scrolled to it is not lost', (tester) async {
      // too short for the panel, so the page scrolls to the question
      await pumpPage(tester, size: const Size(1600, 500));
      await _tap(tester, _id('environment-open-isaan'));
      await tester.ensureVisible(_id('environment-delete'));
      await tester.pumpAndSettle();
      final scroll = tester.state<ScrollableState>(
          find.ancestor(of: _id('environment-delete'), matching: find.byType(Scrollable)).first);
      // so the question, which is above Delete, is off the top
      scroll.position.jumpTo(scroll.position.maxScrollExtent);
      await tester.pump();
      final before = scroll.position.pixels;

      await tester.tap(_id('environment-delete'));
      await tester.pump();
      for (var frames = 0; frames < 30; frames++) {
        await tester.pump(const Duration(milliseconds: 10));
        if (tester.getCenter(_id('confirm-delete')).dy case > 0 && < 500) break;
      }
      expect(scroll.position.pixels, isNot(before), reason: 'the page had to scroll');
      await tester.tap(_id('confirm-delete'), warnIfMissed: false);
      await _settle(tester);
      expect(bloc.deleted, ['env-isaan']);
    });

    testWidgets('an environment that could not be deleted stays open, and it says so', (tester) async {
      bloc.deletes = false;
      await pumpPage(tester);
      await _tap(tester, _id('environment-open-isaan'));
      await _tap(tester, _id('environment-delete'));
      await _tap(tester, _id('confirm-delete'));
      expect(client.errors, ["Couldn't delete environment isaan"]);
      client.errors.clear();
      expect(_typed(tester, 'environment-name'), 'isaan');
    });

    testWidgets('an environment is moved with the buttons, but not past either end', (tester) async {
      await pumpPage(tester);
      IconButton button(String tooltip) =>
          tester.widget(find.ancestor(of: find.byTooltip(tooltip), matching: find.byType(IconButton)).first);
      expect(button('Move isaan up').onPressed, isNull);
      expect(button('Move ormkorn down').onPressed, isNull);

      await _tap(tester, find.byTooltip('Move ormkorn up'));
      expect(bloc.orders.single, ['isaan after null', 'ormkorn after env-isaan', 'lingling after env-ormkorn']);
    });

    testWidgets('an environment is moved by dragging it', (tester) async {
      await pumpPage(tester);
      final handle = find.descendant(of: row('ormkorn'), matching: find.byIcon(Icons.drag_indicator));
      final up = tester.getCenter(row('isaan')).dy - tester.getCenter(row('ormkorn')).dy;
      final drag = await tester.startGesture(tester.getCenter(handle));
      await tester.pump(const Duration(milliseconds: 50));
      for (var i = 0; i < 10; i++) {
        await drag.moveBy(Offset(0, (up - 10) / 10));
        await tester.pump(const Duration(milliseconds: 50));
      }
      await drag.up();
      await _settle(tester);
      expect(bloc.orders.single, ['ormkorn after null', 'isaan after env-ormkorn', 'lingling after env-isaan']);
    });

    testWidgets('picking another application closes the environment that was open', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-open-lingling'));
      bloc.applicationId = 'app-fwend';
      bloc.environments.add([_env('juad')]);
      await _settle(tester);
      expect(_id('environment-name'), findsNothing);
      expect(row('juad'), findsOneWidget);
    });

    testWidgets('on a phone the panel is under the list, and long names stay on their card', (tester) async {
      const long = 'lingling kwong and kornaphat sethratanapong';
      bloc.environments.add([_env(long, policy: _production())]);
      await pumpPage(tester, size: const Size(420, 1600));

      final card = tester.getRect(row(long));
      for (final tooltip in ['Move $long up', 'Move $long down']) {
        final button = tester.getRect(find.byTooltip(tooltip));
        expect(card.contains(button.topLeft) && card.contains(button.bottomRight), isTrue, reason: tooltip);
      }
      await _tap(tester, _id('environment-open-$long'));
      expect(tester.getTopLeft(_id('environment-name')).dy, greaterThan(tester.getBottomLeft(row(long)).dy));
    });
  });

  group('the Environments page, when its environments have changed since it read them', () {
    late _EnvironmentServer server;
    late ManageAppBloc bloc;

    setUp(() {
      api.policies = [_production(), _isaan(), _tofu()];
      server = _EnvironmentServer([
        _env('isaan'),
        _env('lingling', policy: _isaan(), after: 'isaan'),
        _env('ormkorn', policy: _production(), after: 'lingling'),
      ]);
      // turning legacy production on or off saves each environment that has the policy
      api.onUpdated = (was, update) {
        if (update.legacyProduction == was.legacyProduction) return;
        for (final env in server.environments.where((e) => e.policy?.id == was.id)) {
          server.change(env.name);
        }
      };
      client.applicationServiceApi.server = server;
      client.environmentServiceApi
        ..server = server
        ..policies = () => api.policies;
      bloc = ManageAppBloc(client);
    });

    Future<void> pumpPage(WidgetTester tester) => _pump(tester, client,
        BlocProvider<ManageAppBloc>(creator: (_, _) => bloc, child: const SingleChildScrollView(child: EnvListWidget())));

    String? chosen(WidgetTester tester) => tester.widget<RadioGroup<String?>>(find.byType(RadioGroup<String?>)).groupValue;

    Future<void> turnOffLegacyProduction(WidgetTester tester) async {
      await _tap(tester, _id('environment-open-ormkorn'));
      await _tap(tester, _id('environment-policy-edit-production'));
      await _tap(tester, _id('environment-policy-legacy-production'));
      await _tap(tester, _id('environment-policy-save'));
      expect(api.updated.single.legacyProduction, isFalse);
    }

    testWidgets("an environment is saved after its policy's legacy production is changed beside it", (tester) async {
      await pumpPage(tester);
      await turnOffLegacyProduction(tester);
      await _type(tester, 'environment-name', 'orm');
      await _tap(tester, _id('environment-save'));

      expect(client.environmentServiceApi.sent.single.version, 3);
      expect(server['orm'].policy?.id, 'policy-production');
    });

    testWidgets('a name typed while the environments are read again after a policy is saved is kept, and so is the focus',
        (tester) async {
      await pumpPage(tester);
      final reading = client.applicationServiceApi.reading = Completer<void>();
      await turnOffLegacyProduction(tester);
      final field = find.descendant(of: _id('environment-name'), matching: find.byType(EditableText));
      await tester.tap(field);
      await _type(tester, 'environment-name', 'orm');

      reading.complete();
      await _settle(tester);
      expect(tester.widget<EditableText>(field).focusNode.hasFocus, isTrue);
      expect(_typed(tester, 'environment-name'), 'orm');
      // typed after the read, into the same field
      tester.testTextInput.enterText('orm kornaphat');
      await _tap(tester, _id('environment-save'));

      expect(client.environmentServiceApi.sent.single.version, 3);
      expect(server['orm kornaphat'].policy?.id, 'policy-production');
    });

    testWidgets("environments are moved after a policy's legacy production is changed beside them", (tester) async {
      await pumpPage(tester);
      await turnOffLegacyProduction(tester);
      await _tap(tester, find.byTooltip('Move ormkorn up'));
      expect(server['ormkorn'].priorEnvironmentId, 'env-isaan');
    });

    testWidgets('a rename refused as someone changed the environment says so, and the next try keeps their policy',
        (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-open-lingling'));
      await _type(tester, 'environment-name', 'lingling kwong');
      server.change('lingling', policy: _tofu());
      await _tap(tester, _id('environment-save'));

      expect(find.textContaining("The environment lingling wasn't saved: someone else changed it"), findsOneWidget);
      expect(_typed(tester, 'environment-name'), 'lingling kwong');
      expect(chosen(tester), 'policy-tofu');

      await _tap(tester, _id('environment-save'));
      expect(server['lingling kwong'].policy?.id, 'policy-tofu');
    });

    testWidgets('another policy refused as someone renamed the environment is given on the next try, and their name kept',
        (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-open-lingling'));
      await _tap(tester, _id('environment-policy-choice-tofu'));
      server.change('lingling', to: 'lingling kwong');
      await _tap(tester, _id('environment-save'));

      expect(_typed(tester, 'environment-name'), 'lingling kwong');
      expect(chosen(tester), 'policy-tofu');
      await _tap(tester, _id('environment-save'));
      expect(server['lingling kwong'].policy?.id, 'policy-tofu');
    });

    testWidgets('a name someone else has just used says it is taken', (tester) async {
      await pumpPage(tester);
      await _tap(tester, _id('environment-open-lingling'));
      await _type(tester, 'environment-name', 'fiona');
      server.change('isaan', to: 'fiona');
      await _tap(tester, _id('environment-save'));

      expect(find.text('Environment with name fiona already exists'), findsOneWidget);
      expect(_typed(tester, 'environment-name'), 'fiona');
    });

    testWidgets('an order refused as an environment has changed is shown as it still is, and the next try is saved',
        (tester) async {
      await pumpPage(tester);
      server.change('isaan');
      await _tap(tester, find.byTooltip('Move ormkorn up'));
      expect(client.errors.single, isA<ApiException>());
      client.errors.clear();
      double top(String name) => tester.getTopLeft(_id('environment-open-$name')).dy;
      expect(top('lingling'), lessThan(top('ormkorn')));

      await _tap(tester, find.byTooltip('Move ormkorn up'));
      expect(server['ormkorn'].priorEnvironmentId, 'env-isaan');
      expect(top('ormkorn'), lessThan(top('lingling')));
    });
  });
}
