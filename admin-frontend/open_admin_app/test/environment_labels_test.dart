import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/environment_labels_route.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/environment-labels/environment_label_meaning.dart';
import 'package:open_admin_app/widgets/environment-labels/environment_labels_bloc.dart';
import 'package:open_admin_app/widgets/environments/env_list_widget.dart';
import 'package:openapi_dart_common/openapi.dart';

const _pid = 'pid-kwong-pastry';

EnvironmentLabel _production() => EnvironmentLabel(
    id: 'label-production',
    name: 'production',
    description: 'New features start locked here.',
    lockDefault: true,
    retireDefault: false,
    shownAsProduction: true,
    builtInProduction: true,
    version: 3,
    environments: [
      EnvironmentLabelUse(id: 'env-ormkorn', name: 'ormkorn', applicationId: 'app-uni', applicationName: 'Uni'),
    ]);

EnvironmentLabel _isaan() => EnvironmentLabel(
    id: 'label-isaan',
    name: 'isaan',
    retireDefault: true,
    shownAsProduction: false,
    builtInProduction: false,
    mcpWrites: EnvironmentLabelMcpWrites.CONFIRM,
    version: 1);

EnvironmentLabel _tofu() => EnvironmentLabel(
    id: 'label-tofu', name: 'tofu', shownAsProduction: true, builtInProduction: false, lockDefault: false, version: 7);

class _StreamValley implements StreamValley {
  final portfolioId = StreamController<String?>.broadcast();

  @override
  Stream<String?> get currentPortfolioIdStream => portfolioId.stream;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _LabelApi implements EnvironmentLabelServiceApi {
  List<EnvironmentLabel> labels = [_production(), _isaan()];
  final created = <CreateEnvironmentLabel>[];
  final updated = <UpdateEnvironmentLabel>[];
  final deleted = <String>[];
  final includeEnvironments = <bool?>[];

  /// when set, reads, updates and deletes wait for it (and a read fails if it completes with an error)
  Completer<void>? hold;

  /// when set, the next read fails with it
  Object? readFails;

  /// when set, the next update is refused with it
  Object? updateFails;

  /// when set, the next delete is refused with it
  Object? deleteFails;

  @override
  Future<EnvironmentLabelList> listEnvironmentLabels(String id, {options, bool? includeEnvironments}) async {
    this.includeEnvironments.add(includeEnvironments);
    final read = List.of(labels);
    final waitFor = hold;
    if (waitFor != null) await waitFor.future;
    final fails = readFails;
    if (fails != null) {
      readFails = null;
      throw fails;
    }
    return EnvironmentLabelList(labels: read);
  }

  @override
  Future<EnvironmentLabel> createEnvironmentLabel(String id, CreateEnvironmentLabel createEnvironmentLabel,
      {options}) async {
    created.add(createEnvironmentLabel);
    final label = EnvironmentLabel(
        id: 'label-${createEnvironmentLabel.name}',
        name: createEnvironmentLabel.name,
        lockDefault: createEnvironmentLabel.lockDefault,
        retireDefault: createEnvironmentLabel.retireDefault,
        shownAsProduction: createEnvironmentLabel.shownAsProduction == true,
        builtInProduction: false,
        mcpWrites: createEnvironmentLabel.mcpWrites,
        version: 1);
    labels = [...labels, label];
    return label;
  }

  @override
  Future<EnvironmentLabel> updateEnvironmentLabel(String id, String labelId, UpdateEnvironmentLabel update,
      {options}) async {
    updated.add(update);
    if (hold != null) await hold!.future;
    final fails = updateFails;
    if (fails != null) {
      updateFails = null;
      throw fails;
    }
    final old = labels.firstWhere((l) => l.id == labelId);
    return old.copyWith(name: update.name, version: old.version + 1);
  }

  @override
  Future<void> deleteEnvironmentLabel(String id, String labelId, int version, {options}) async {
    deleted.add('$labelId@$version');
    if (hold != null) await hold!.future;
    final fails = deleteFails;
    if (fails != null) {
      deleteFails = null;
      throw fails;
    }
    labels = labels.where((l) => l.id != labelId).toList();
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final overlay = ValueNotifier<WidgetBuilder?>(null);
  final snackbars = <Widget?>[];
  final errors = <Object?>[];

  @override
  final _StreamValley streamValley = _StreamValley();

  @override
  final _LabelApi environmentLabelServiceApi = _LabelApi();

  @override
  String? currentPid = _pid;

  @override
  void addOverlay(WidgetBuilder builder) => overlay.value = builder;

  @override
  void removeOverlay() => overlay.value = null;

  @override
  void addSnackbar(Widget? content) => snackbars.add(content);

  @override
  bool isPortfolioOrSuperAdmin(String? pid) => true;

  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle, bool showDetails = true, String messageBody = ''}) async =>
      errors.add(e);

  @override
  void customError({String messageTitle = 'failure', String messageBody = ''}) => errors.add(messageTitle);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// The Environments page's bloc: what the environment dialog and list use of it.
class _ManageAppBloc implements ManageAppBloc {
  @override
  final _Client mrClient;

  /// when set, the next read of the portfolio's labels fails with it
  Object? labelsReadFails;

  /// when set, the next create or update is refused with it
  Object? saveFails;

  void _refuse() {
    final fails = saveFails;
    if (fails != null) {
      saveFails = null;
      throw fails;
    }
  }

  final environments = StreamController<List<Environment>>.broadcast();
  final createdWith = <List<String>>[];
  final updatedWith = <List<String>?>[];

  _ManageAppBloc(this.mrClient);

  @override
  Portfolio? get portfolio => null;

  @override
  Stream<List<Environment>> get environmentsStream => environments.stream;

  @override
  Future<List<EnvironmentLabel>> portfolioEnvironmentLabels() async {
    final fails = labelsReadFails;
    if (fails != null) {
      labelsReadFails = null;
      throw fails;
    }
    return (await mrClient.environmentLabelServiceApi.listEnvironmentLabels(_pid)).labels;
  }

  @override
  Future<void> createEnv(String name, List<String> labelIds) async {
    _refuse();
    createdWith.add(labelIds);
  }

  @override
  Future<void> updateEnv(Environment env, {String? name, String? desc, List<String>? labelIds}) async {
    _refuse();
    updatedWith.add(labelIds);
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

Future<void> _pump(WidgetTester tester, _Client client, Widget page, {Size size = const Size(2000, 2400)}) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(BlocProvider<ManagementRepositoryClientBloc>(
      creator: (_, _) => client,
      child: MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: Stack(children: [
            page,
            ValueListenableBuilder(
                valueListenable: client.overlay,
                builder: (context, overlay, _) => overlay?.call(context) ?? const SizedBox.shrink()),
          ]),
        ),
      )));
  await tester.pumpAndSettle();
}

Future<void> _pick(WidgetTester tester, String dropdown, String option) async {
  await tester.tap(find.widgetWithText(DropdownButtonFormField<String>, dropdown));
  await tester.pumpAndSettle();
  await tester.tap(find.text(option).last);
  await tester.pumpAndSettle();
}

Environment _env(String name, {List<EnvironmentLabel>? labels, bool? production}) =>
    Environment(id: 'env-$name', name: name, applicationId: 'app-uni', version: 2, labels: labels, production: production);

void main() {
  late _Client client;

  setUp(() {
    client = _Client();
  });

  group('what labels mean', () {
    late AppLocalizations l10n;

    setUp(() async {
      l10n = await AppLocalizations.delegate.load(const Locale('en'));
    });

    test('an environment is a production one when one of its labels is shown as production, or an older server marked it one',
        () {
      expect(isProductionEnvironment(_env('ormkorn', labels: [_isaan(), _tofu()])), isTrue);
      expect(isProductionEnvironment(_env('ormkorn', labels: [_isaan()])), isFalse);
      expect(isProductionEnvironment(_env('ormkorn', labels: [_isaan()], production: false)), isFalse);
      // an older server marked it during an upgrade, and it hasn't been given the production label yet
      expect(isProductionEnvironment(_env('ormkorn', labels: [_isaan()], production: true)), isTrue);
      expect(isProductionEnvironment(_env('ormkorn', production: true)), isTrue);
    });

    test('of the labels that say, locked and retired win; with none, flags start locked', () {
      expect(describeEnvironmentLabels([], l10n),
          'New features start locked if they are flags, otherwise unlocked, not retired');
      expect(describeEnvironmentLabels([_tofu()], l10n), 'New features start unlocked, not retired');
      expect(describeEnvironmentLabels([_tofu(), _production(), _isaan()], l10n), 'New features start locked, retired');
      expect(describeLabel(_production(), l10n), 'New features start locked, not retired');
      expect(describeLabel(_isaan(), l10n), 'New features start retired');
      expect(
          describeLabel(EnvironmentLabel(
              id: 'x', name: 'juad', shownAsProduction: false, builtInProduction: false, version: 1), l10n),
          'Says nothing about new features');
    });
  });

  group('the Environment Labels page', () {
    late EnvironmentLabelsBloc bloc;

    setUp(() {
      bloc = EnvironmentLabelsBloc(client);
    });

    tearDown(() {
      bloc.dispose();
      expect(client.errors, isEmpty);
    });

    Future<void> pumpPage(WidgetTester tester) => _pump(
        tester,
        client,
        BlocProvider<EnvironmentLabelsBloc>(creator: (_, _) => bloc, child: const EnvironmentLabelsRoute()));

    testWidgets('lists each label with what it means and the environments that have it', (tester) async {
      await pumpPage(tester);

      expect(client.environmentLabelServiceApi.includeEnvironments, everyElement(isTrue));
      expect(find.text('production'), findsOneWidget);
      expect(find.text('isaan'), findsOneWidget);
      expect(find.text('New features start locked, not retired'), findsOneWidget);
      expect(find.text('New features start retired'), findsOneWidget);
      expect(find.text('ormkorn (Uni)'), findsOneWidget);
      expect(find.text('Each change must be confirmed'), findsOneWidget);
      expect(find.text('Production'), findsNWidgets(2)); // the column, and the production label
    });

    testWidgets('the built-in production label offers no delete, and is always shown as production', (tester) async {
      await pumpPage(tester);

      expect(find.byTooltip('Delete production'), findsNothing);
      expect(find.byTooltip('Delete isaan'), findsOneWidget);

      await tester.tap(find.byTooltip('Edit production'));
      await tester.pumpAndSettle();

      final production = tester.widget<CheckboxListTile>(find.byType(CheckboxListTile));
      expect(production.value, isTrue);
      expect(production.onChanged, isNull);
      expect(find.textContaining("can't be deleted"), findsOneWidget);

      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();

      final sent = client.environmentLabelServiceApi.updated.single;
      expect(sent.shownAsProduction, isTrue);
      expect(sent.version, 3);
      expect(sent.lockDefault, isTrue);
      expect(sent.retireDefault, isFalse);
    });

    testWidgets('a label is created with what it says of new features', (tester) async {
      await pumpPage(tester);

      await tester.tap(find.text('Create environment label'));
      await tester.pumpAndSettle();
      await tester.enterText(find.widgetWithText(TextFormField, 'Label name'), 'char-siu');
      await _pick(tester, "A new feature's value starts", 'Locked');
      await _pick(tester, "A new feature's value starts retired", 'Not retired');
      await tester.tap(find.byType(CheckboxListTile));
      await _pick(tester, 'What AI assistants (MCP) may change', 'No changes');
      await tester.tap(find.text('Create'));
      await tester.pumpAndSettle();

      final sent = client.environmentLabelServiceApi.created.single;
      expect(sent.name, 'char-siu');
      expect(sent.lockDefault, isTrue);
      expect(sent.retireDefault, isFalse);
      expect(sent.shownAsProduction, isTrue);
      expect(sent.mcpWrites, EnvironmentLabelMcpWrites.DENY);
      expect(client.overlay.value, isNull);
      expect(find.text('char-siu'), findsOneWidget);
    });

    testWidgets('a label that says nothing sends nothing for what it leaves unsaid', (tester) async {
      await pumpPage(tester);

      await tester.tap(find.text('Create environment label'));
      await tester.pumpAndSettle();
      await tester.enterText(find.widgetWithText(TextFormField, 'Label name'), 'fwend');
      await tester.tap(find.text('Create'));
      await tester.pumpAndSettle();

      final sent = client.environmentLabelServiceApi.created.single;
      expect(sent.lockDefault, isNull);
      expect(sent.retireDefault, isNull);
      expect(sent.shownAsProduction, isFalse);
      expect(sent.mcpWrites, isNull);
    });

    testWidgets('a label is deleted with its version', (tester) async {
      await pumpPage(tester);

      await tester.tap(find.byTooltip('Delete isaan'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Delete'));
      await tester.pumpAndSettle();

      expect(client.environmentLabelServiceApi.deleted, ['label-isaan@1']);
      expect(find.text('isaan'), findsNothing);
    });

    testWidgets('a save that finishes after its editor was closed leaves the editor opened since', (tester) async {
      await pumpPage(tester);
      final api = client.environmentLabelServiceApi;

      await tester.tap(find.byTooltip('Edit isaan'));
      await tester.pumpAndSettle();
      api.hold = Completer();
      await tester.tap(find.text('Update'));
      await tester.pump();
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();
      await tester.tap(find.byTooltip('Edit production'));
      await tester.pumpAndSettle();

      api.hold!.complete();
      api.hold = null;
      await tester.pumpAndSettle();

      expect(api.updated.single.name, 'isaan');
      expect(client.overlay.value, isNotNull);
      expect(find.widgetWithText(TextFormField, 'production'), findsOneWidget);
    });

    for (final fails in [false, true]) {
      testWidgets('a delete that ${fails ? 'fails' : 'finishes'} after its dialog was closed leaves the editor opened since',
          (tester) async {
        await pumpPage(tester);
        final api = client.environmentLabelServiceApi;

        await tester.tap(find.byTooltip('Delete isaan'));
        await tester.pumpAndSettle();
        api.hold = Completer();
        if (fails) api.deleteFails = ApiException(500, 'kwong pastry is closed');
        await tester.tap(find.text('Delete'));
        await tester.pump();
        await tester.tap(find.text('Cancel'));
        await tester.pumpAndSettle();
        await tester.tap(find.byTooltip('Edit production'));
        await tester.pumpAndSettle();

        api.hold!.complete();
        api.hold = null;
        await tester.pumpAndSettle();

        expect(client.overlay.value, isNotNull);
        expect(find.widgetWithText(TextFormField, 'production'), findsOneWidget);
        if (fails) {
          expect(client.errors.single, isA<ApiException>());
          client.errors.clear();
        }
      });
    }

    testWidgets('a label someone else changed meanwhile closes its editor, so the next save has their version',
        (tester) async {
      await pumpPage(tester);
      final api = client.environmentLabelServiceApi;

      await tester.tap(find.byTooltip('Edit isaan'));
      await tester.pumpAndSettle();
      // someone else changes it
      api.labels = [_production(), _isaan().copyWith(version: 2)];
      api.updateFails = ApiException(409, 'conflict');
      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();

      expect(client.overlay.value, isNull);
      expect(client.errors.single, contains('someone else changed it meanwhile'));
      client.errors.clear();

      await tester.tap(find.byTooltip('Edit isaan'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();

      expect(api.updated.map((u) => u.version), [1, 2]);
    });

    testWidgets('a name another label has keeps the editor open with what was typed', (tester) async {
      await pumpPage(tester);
      final api = client.environmentLabelServiceApi;

      await tester.tap(find.byTooltip('Edit isaan'));
      await tester.pumpAndSettle();
      await tester.enterText(find.widgetWithText(TextFormField, 'isaan'), 'production');
      api.updateFails = ApiException(409, 'conflict');
      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();

      expect(client.overlay.value, isNotNull);
      expect(find.widgetWithText(TextFormField, 'production'), findsOneWidget);
      expect(client.errors.single, contains('already has a label with this name'));
      client.errors.clear();
    });

    testWidgets("a conflict whose labels can't be read again doesn't guess which it was, and keeps the editor open",
        (tester) async {
      await pumpPage(tester);
      final api = client.environmentLabelServiceApi;

      await tester.tap(find.byTooltip('Edit isaan'));
      await tester.pumpAndSettle();
      // someone else changes it, and then the labels can't be read
      api.labels = [_production(), _isaan().copyWith(version: 2)];
      api.updateFails = ApiException(409, 'conflict');
      api.readFails = ApiException(500, 'kwong pastry is closed');
      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();

      expect(client.overlay.value, isNotNull);
      expect(client.errors, hasLength(2));
      expect(client.errors.first, isA<ApiException>());
      expect(client.errors.last, contains('or someone else changed it. Close it and open it again'));
      client.errors.clear();
    });

    testWidgets("changing portfolio shows none of the old one's labels, and Retry if the new one's can't be read",
        (tester) async {
      await pumpPage(tester);
      final api = client.environmentLabelServiceApi;
      expect(find.text('isaan'), findsOneWidget);

      api.hold = Completer();
      api.readFails = ApiException(500, 'omu&co is away');
      client.currentPid = 'pid-omu';
      // the portfolio stream was made outside the test's fake time, so is heard in real time
      await tester.runAsync(() async {
        client.streamValley.portfolioId.add('pid-omu');
        await Future<void>.delayed(Duration.zero);
      });
      await tester.pump();

      expect(find.text('isaan'), findsNothing);
      expect(find.byType(CircularProgressIndicator), findsOneWidget);

      final hold = api.hold!;
      api.hold = null;
      // and so is the read it started
      await tester.runAsync(() async {
        hold.complete();
        await Future<void>.delayed(Duration.zero);
      });
      await tester.pumpAndSettle();

      expect(find.text('isaan'), findsNothing);
      expect(find.text("The portfolio's environment labels couldn't be read."), findsOneWidget);
      expect(client.errors.single, isA<ApiException>());
      client.errors.clear();

      api.labels = [_tofu()];
      await tester.tap(find.text('Retry'));
      await tester.pumpAndSettle();

      expect(find.text('tofu'), findsOneWidget);
    });

    test('a read that finishes after a later one is not shown, and says it was not', () async {
      final api = client.environmentLabelServiceApi;
      final hold = Completer<void>();
      api.hold = hold;
      final first = bloc.refresh();
      api.hold = null;

      api.labels = [_production()];
      expect(await bloc.refresh(), isTrue);
      expect((await bloc.labelsStream.first)!.map((l) => l.name), ['production']);

      // the first read saw isaan, which has been deleted since
      hold.complete();
      expect(await first, isFalse);
      expect((await bloc.labelsStream.first)!.map((l) => l.name), ['production']);
    });

    test('a read that finishes after the page has gone reports nothing', () async {
      final api = client.environmentLabelServiceApi;
      final hold = Completer<void>();
      api.hold = hold;
      final read = bloc.refresh();
      bloc.dispose();

      hold.complete();
      await read;
      expect(client.errors, isEmpty);
    });
  });

  group('the Environments page', () {
    late _ManageAppBloc bloc;

    setUp(() {
      client.environmentLabelServiceApi.labels = [_production(), _isaan(), _tofu()];
      bloc = _ManageAppBloc(client);
    });

    tearDown(() {
      expect(client.errors, isEmpty);
    });

    testWidgets('a new environment is created with the labels picked, in place of a production checkbox',
        (tester) async {
      await _pump(tester, client, EnvUpdateDialogWidget(bloc: bloc));

      expect(find.textContaining('Mark as production'), findsNothing);
      expect(find.text('production (production)'), findsOneWidget);
      expect(find.text('isaan'), findsOneWidget);
      expect(find.text('tofu (production)'), findsOneWidget);

      await tester.enterText(find.widgetWithText(TextFormField, 'Environment name'), 'kohn kaen');
      await tester.tap(find.text('isaan'));
      await tester.pumpAndSettle();
      expect(find.text('New features start locked if they are flags, otherwise unlocked, retired'), findsOneWidget);

      await tester.tap(find.text('tofu (production)'));
      await tester.pumpAndSettle();
      expect(find.text('A production environment. New features start unlocked, retired'), findsOneWidget);

      await tester.tap(find.text('Create'));
      await tester.pumpAndSettle();

      expect(bloc.createdWith.single, unorderedEquals(['label-isaan', 'label-tofu']));
    });

    testWidgets("an environment's labels are changed: it gets exactly those picked", (tester) async {
      final env = _env('ormkorn', labels: [_production(), _isaan()]);
      await _pump(tester, client, EnvUpdateDialogWidget(bloc: bloc, env: env));

      CheckboxListTile tile(String name) =>
          tester.widget<CheckboxListTile>(find.widgetWithText(CheckboxListTile, name));
      expect(tile('production (production)').value, isTrue);
      expect(tile('isaan').value, isTrue);
      expect(tile('tofu (production)').value, isFalse);

      await tester.tap(find.text('production (production)'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();

      expect(bloc.updatedWith.single, ['label-isaan']);
    });

    testWidgets('the list shows each environment\'s labels, and the production badge from them', (tester) async {
      await _pump(tester, client, BlocProvider<ManageAppBloc>(creator: (_, _) => bloc, child: const EnvListWidget()));
      bloc.environments.add([
        _env('ormkorn', labels: [_tofu(), _isaan()]),
        // an older server marked it as production, and it hasn't been given the production label yet
        Environment(
            id: 'env-lingling', name: 'lingling', applicationId: 'app-uni', version: 1, priorEnvironmentId: 'env-ormkorn', production: true),
      ]);
      await tester.pumpAndSettle();

      expect(find.text('tofu'), findsOneWidget);
      expect(find.text('isaan'), findsOneWidget);
      expect(find.text('New features start unlocked, retired'), findsOneWidget);
      expect(find.text('New features start locked if they are flags, otherwise unlocked, not retired'), findsOneWidget);
      expect(find.byTooltip('Production environment'), findsNWidgets(2));
    });

    testWidgets('a narrow list wraps long labels and keeps each card\'s edit and delete buttons on it', (tester) async {
      await _pump(tester, client, BlocProvider<ManageAppBloc>(creator: (_, _) => bloc, child: const EnvListWidget()),
          size: const Size(700, 1200));
      final many = [
        for (final name in ['kwong pastry from kohn kaen', 'always wonder and keep silent', 'abu chicken kwong', 'chago'])
          EnvironmentLabel(id: 'label-$name', name: name, shownAsProduction: false, builtInProduction: false, version: 1),
      ];
      bloc.environments.add([_env('lingling kwong and kornaphat sethratanapong', labels: many)]);
      await tester.pumpAndSettle();

      final card = tester.getRect(find.byType(Card));
      for (final tooltip in ['Edit lingling kwong and kornaphat sethratanapong', 'Delete lingling kwong and kornaphat sethratanapong']) {
        final button = tester.getRect(find.byTooltip(tooltip));
        expect(card.contains(button.topLeft) && card.contains(button.bottomRight), isTrue, reason: tooltip);
      }
    });

    testWidgets('deleting an environment warns that it is a production one from its labels', (tester) async {
      // the production warning is a long title on one line
      await _pump(tester, client, EnvDeleteDialogWidget(bloc: bloc, env: _env('ormkorn', labels: [_tofu()])),
          size: const Size(3200, 2400));
      expect(find.textContaining('is your production environment'), findsOneWidget);

      // an older server marked it as production, and it hasn't been given the production label yet
      await _pump(tester, client, EnvDeleteDialogWidget(bloc: bloc, env: _env('lingling', production: true)),
          size: const Size(3200, 2400));
      expect(find.textContaining('is your production environment'), findsOneWidget);

      await _pump(tester, client, EnvDeleteDialogWidget(bloc: bloc, env: _env('orm', labels: [_isaan()])));
      expect(find.textContaining('is your production environment'), findsNothing);
      expect(find.textContaining("environment 'orm'"), findsOneWidget);
    });

    testWidgets('renaming an environment an older server marked as production keeps it a production one',
        (tester) async {
      await _pump(tester, client, EnvUpdateDialogWidget(bloc: bloc, env: _env('lingling', production: true)));

      // shown with the portfolio's production label, which it is given
      expect(tester.widget<CheckboxListTile>(find.widgetWithText(CheckboxListTile, 'production (production)')).value,
          isTrue);
      await tester.enterText(find.widgetWithText(TextFormField, 'Environment name'), 'lingling kwong');
      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();

      expect(bloc.updatedWith.single, ['label-production']);
    });

    testWidgets('with no production label to give it, an untouched picker leaves its labels and production as they are',
        (tester) async {
      client.environmentLabelServiceApi.labels = [_isaan(), _tofu()];
      await _pump(tester, client, EnvUpdateDialogWidget(bloc: bloc, env: _env('lingling', production: true)));

      await tester.enterText(find.widgetWithText(TextFormField, 'Environment name'), 'lingling kwong');
      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();
      expect(bloc.updatedWith.single, isNull);
    });

    testWidgets('a label removed since the environment was read is neither offered nor sent', (tester) async {
      final gone = EnvironmentLabel(id: 'label-juad', name: 'juad', shownAsProduction: false, builtInProduction: false, version: 4);
      await _pump(tester, client, EnvUpdateDialogWidget(bloc: bloc, env: _env('ormkorn', labels: [_isaan(), gone])));

      expect(find.text('juad'), findsNothing);
      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();
      expect(bloc.updatedWith.single, ['label-isaan']);
    });

    testWidgets('a label removed after the dialog read them is dropped when the save is refused, and it says so',
        (tester) async {
      await _pump(tester, client, EnvUpdateDialogWidget(bloc: bloc, env: _env('ormkorn', labels: [_isaan(), _tofu()])));
      expect(find.text('tofu (production)'), findsOneWidget);

      // someone removes tofu, so the server refuses an environment with it
      final api = client.environmentLabelServiceApi;
      api.labels = api.labels.where((l) => l.id != 'label-tofu').toList();
      bloc.saveFails = ApiException(400, "Every label must be one of the environment's portfolio's labels");
      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();

      expect(client.errors.single, contains('removed labels chosen for it meanwhile (tofu)'));
      client.errors.clear();
      expect(find.text('tofu (production)'), findsNothing);

      await tester.tap(find.text('Update'));
      await tester.pumpAndSettle();
      expect(bloc.updatedWith.single, ['label-isaan']);
    });

    testWidgets("labels that couldn't be read offer Retry, and nothing is saved until they are", (tester) async {
      bloc.labelsReadFails = ApiException(500, 'fiona is out');
      await _pump(tester, client, EnvUpdateDialogWidget(bloc: bloc));

      expect(find.text("The portfolio's environment labels couldn't be read."), findsOneWidget);
      expect(find.text('This portfolio has no environment labels. Create them in Portfolio Settings, Environment Labels.'),
          findsNothing);
      expect(client.errors.single, isA<ApiException>());
      client.errors.clear();

      await tester.enterText(find.widgetWithText(TextFormField, 'Environment name'), 'kohn kaen');
      await tester.tap(find.text('Create'));
      await tester.pumpAndSettle();
      expect(bloc.createdWith, isEmpty);

      await tester.tap(find.text('Retry'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('isaan'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Create'));
      await tester.pumpAndSettle();
      expect(bloc.createdWith.single, ['label-isaan']);
    });
  });
}
