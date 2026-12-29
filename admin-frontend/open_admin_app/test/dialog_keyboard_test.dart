import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/edit_user_route.dart';
import 'package:open_admin_app/routes/feature_filters_route.dart';
import 'package:open_admin_app/widgets/apps/app_update_dialog_widget.dart';
import 'package:open_admin_app/widgets/apps/apps_bloc.dart';
import 'package:open_admin_app/widgets/apps/manage_service_accounts_bloc.dart';
import 'package:open_admin_app/widgets/apps/service_account_list_widget.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_group_update_dialog_widget.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_groups_bloc.dart';
import 'package:open_admin_app/widgets/features/edit-feature/create_update_feature_dialog_widget.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/widgets/group/group_bloc.dart';
import 'package:open_admin_app/widgets/group/group_update_widget.dart';
import 'package:open_admin_app/widgets/portfolio/feature_filter_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_widget.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_dialogs.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/user/edit/edit_user_bloc.dart';

// Every dialog that takes data entry can be used from the keyboard: Tab goes round its controls and never out to the
// page behind it, and Enter in any of its text fields does what its save button does.

class _Client implements ManagementRepositoryClientBloc {
  final overlay = ValueNotifier<WidgetBuilder?>(null);
  final error = ValueNotifier<WidgetBuilder?>(null);

  @override
  bool get userHasFeatureCreationRoleInCurrentApplication => true;

  @override
  void addOverlay(WidgetBuilder builder) => overlay.value = builder;

  @override
  void removeOverlay() => overlay.value = null;

  @override
  Future<void> dialogError(Object? e, StackTrace? s,
      {String? messageTitle, bool showDetails = true, String messageBody = ''}) async {
    throw StateError('$e');
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// what was saved, and a way of keeping the save from finishing
class _Saves {
  final client = _Client();
  final saved = <String>[];
  Completer<void>? hold;

  Future<void> save(String what) async {
    saved.add(what);
    await hold?.future;
  }
}

abstract class _Fake {
  final _Saves saves;
  _Fake(this.saves);
  ManagementRepositoryClientBloc get mrClient => saves.client;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Filters extends _Fake implements FeatureFilterBloc {
  _Filters(super.saves);
  @override
  Stream<SearchFeatureFilterResult?> get filterResultStream => const Stream.empty();
  @override
  Stream<MatchingFilterResults?> get matchingResultsStream => const Stream.empty();
  @override
  Future<FeatureFilter?> createFilter(String name, String description) async {
    await saves.save('$name/$description');
    return FeatureFilter(id: 'f-chago', name: name, description: description, version: 1);
  }
}

class _ServiceAccounts extends _Fake implements ManageServiceAccountsBloc {
  _ServiceAccounts(super.saves);
  @override
  Future<void> createServiceAccount(String serviceAccountName, String description,
          {List<String>? featureFilterIds}) =>
      saves.save('$serviceAccountName/$description');
}

class _Apps extends _Fake implements AppsBloc {
  _Apps(super.saves);
  @override
  Future<void> createApplication(String applicationName, String appDescription) =>
      saves.save('$applicationName/$appDescription');
}

class _Groups extends _Fake implements GroupBloc {
  _Groups(super.saves);
  @override
  Future<void> createGroup(String name, {Set<PortfolioGroupRoleType>? portfolioRoles}) => saves.save(name);
}

class _Portfolios extends _Fake implements PortfolioBloc {
  _Portfolios(super.saves);
  @override
  Future createPortfolio(String name, String desc) => saves.save('$name/$desc');
  @override
  Future refreshPortfolios() async => saves.hold?.future;
  @override
  Future<void> refresh() async {}
}

class _FeatureGroups extends _Fake implements FeatureGroupsBloc {
  _FeatureGroups(super.saves);
  @override
  Future<void> createFeatureGroup(String name, String? description) => saves.save('$name/$description');
}

class _Features extends _Fake implements PerApplicationFeaturesBloc {
  _Features(super.saves);
  @override
  Future<void> createFeature(String name, String key, FeatureValueType featureValueType, String featureAlias,
          String featureLink, String featureDescription, {List<String>? featureFilterIds}) =>
      saves.save('$name/$key/$featureDescription/$featureLink');
  @override
  Future<void> updateApplicationFeatureValuesStream() async {}
}

class _User extends _Fake implements EditUserBloc {
  _User(super.saves);
  @override
  Future<void> resetUserPassword(String password) => saves.save(password);
}

/// a page with a control in its app bar and one in its body, which show [_Client.overlay] over them as FHScaffold does
Future<void> _page(WidgetTester tester, _Client client, WidgetBuilder dialog) async {
  tester.view.physicalSize = const Size(1600, 1400);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(MaterialApp(
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: BlocProvider<ManagementRepositoryClientBloc>.fromBloc(
      bloc: client,
      child: Scaffold(
        appBar: AppBar(actions: [TextButton(onPressed: () {}, child: const Text('Profile'))]),
        body: ValueListenableBuilder(
          valueListenable: client.overlay,
          builder: (context, overlay, _) => Stack(children: [
            ExcludeFocus(
              excluding: overlay != null,
              child: TextButton(onPressed: () => client.addOverlay(dialog), child: const Text('Open')),
            ),
            if (overlay != null) Builder(builder: overlay),
            ValueListenableBuilder(
                valueListenable: client.error,
                builder: (context, error, _) => error == null ? const SizedBox.shrink() : error(context)),
          ]),
        ),
      ),
    ),
  ));
  await tester.pumpAndSettle();
  await tester.tap(find.text('Open'));
  await tester.pumpAndSettle();
}

BuildContext get _focused => FocusManager.instance.primaryFocus!.context!;

/// what has the focus: a field's label, or the words of a button
String _focusedName() {
  final field = _focused.findAncestorWidgetOfExactType<TextField>();
  if (field != null) return field.decoration!.labelText!;
  String? text;
  void visit(Element e) {
    if (e.widget is Text) text ??= (e.widget as Text).data;
    if (text == null) e.visitChildren(visit);
  }

  (_focused as Element).visitChildren(visit);
  return text ?? 'nothing (${_focused.widget})';
}

Future<void> _tab(WidgetTester tester) async {
  await tester.sendKeyEvent(LogicalKeyboardKey.tab);
  await tester.pumpAndSettle();
}

Future<void> _enter(WidgetTester tester) async {
  await tester.testTextInput.receiveAction(TextInputAction.done);
  await tester.pump();
}

void main() {
  late _Saves saves;
  setUp(() => saves = _Saves());

  Widget withFilters(Widget child) =>
      BlocProvider<FeatureFilterBloc>.fromBloc(bloc: _Filters(saves), child: child);
  Widget serviceAccount(BuildContext _) =>
      withFilters(ServiceAccountUpdateDialogWidget(bloc: _ServiceAccounts(saves)));

  group('Tab', () {
    testWidgets('goes round the dialog, stopping only on its controls', (tester) async {
      await _page(tester, saves.client, serviceAccount);

      final stops = [_focusedName()];
      for (var i = 0; i < 4; i++) {
        await _tab(tester);
        stops.add(_focusedName());
      }
      final [name, description, ...buttons, again] = stops;
      expect(name, 'Service account name');
      expect(description, 'Service account description');
      expect(buttons, ['Cancel', 'Create']);
      expect(again, name);

      await tester.sendKeyDownEvent(LogicalKeyboardKey.shiftLeft);
      await _tab(tester);
      await tester.sendKeyUpEvent(LogicalKeyboardKey.shiftLeft);
      expect(_focusedName(), 'Create', reason: 'and backwards');
    });

    testWidgets('carries on in the dialog once an error over it is closed', (tester) async {
      await _page(tester, saves.client, serviceAccount);
      await _tab(tester);
      saves.client.error.value = (_) => FHAlertDialog(
          title: const Text('Taken'),
          content: const Text('ormkorn already exists'),
          escKey: () => saves.client.error.value = null,
          actions: [TextButton(onPressed: () {}, child: const Text('Close'))]);
      await tester.pumpAndSettle();
      await _tab(tester);
      expect(_focusedName(), 'Close');

      await tester.sendKeyEvent(LogicalKeyboardKey.escape);
      await tester.pumpAndSettle();
      expect(find.text('Taken'), findsNothing);
      expect(find.byType(ServiceAccountUpdateDialogWidget), findsOneWidget,
          reason: 'Escape closes only what is on top');
      expect(_focusedName(), 'Service account description');
    });
  });

  testWidgets('Escape closes a dialog whether or not anything in it was given the focus', (tester) async {
    await _page(
        tester,
        saves.client,
        (_) => FHAlertDialog(
            title: const Text('Sure?'),
            content: const Text('tofu'),
            actions: [TextButton(onPressed: () {}, child: const Text('Yes'))]));
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.pumpAndSettle();
    expect(find.text('Sure?'), findsNothing);
  });

  group('Enter', () {
    testWidgets('on a form that is refused says why and leaves the focus where it was', (tester) async {
      await _page(tester, saves.client, serviceAccount);
      await tester.enterText(find.byType(TextFormField).first, 'ormkorn');
      await _enter(tester);
      await tester.pumpAndSettle();

      expect(saves.saved, isEmpty);
      expect(find.text('Please enter service account description'), findsOneWidget);
      expect(_focusedName(), 'Service account name');
      await _tab(tester);
      expect(_focusedName(), 'Service account description');
    });

    /// each dialog, with what is typed into its text fields and what that saves
    final dialogs = <String, (WidgetBuilder Function(), List<String>, String)>{
      'service account': (() => serviceAccount, ['ormkorn', 'kwong pastry'], 'ormkorn/kwong pastry'),
      'application': (() => (_) => AppUpdateDialogWidget(bloc: _Apps(saves)), ['kwong', 'pastry'], 'kwong/pastry'),
      'group': (() => (_) => GroupUpdateDialogWidget(bloc: _Groups(saves)), ['หลิงหลิง'], 'หลิงหลิง'),
      'portfolio': (
        () => (_) => PortfolioUpdateDialogWidget(bloc: _Portfolios(saves)),
        ['Omu&Co', 'always wonder'],
        'Omu&Co/always wonder'
      ),
      'feature group': (
        () => (_) => FeatureGroupUpdateDialogWidget(bloc: _FeatureGroups(saves)),
        ['Fwend', 'keep silent'],
        'Fwend/keep silent'
      ),
      'feature filter': (
        () => (_) => FeatureFilterEditDialog(bloc: _Filters(saves)),
        ['chago', 'fiona'],
        'chago/fiona'
      ),
      'password': (
        () => (_) => UserPasswordUpdateDialogWidget(bloc: _User(saves)),
        ['juad-khon-kaen', 'juad-khon-kaen'],
        'juad-khon-kaen'
      ),
    };

    for (final MapEntry(key: name, value: (dialog, typed, saved)) in dialogs.entries) {
      for (var from = 0; from < typed.length; from++) {
        testWidgets('saves the $name once from field ${from + 1}, however often it is pressed', (tester) async {
          saves.hold = Completer();
          await _page(tester, saves.client, dialog());
          expect(_focused.findAncestorWidgetOfExactType<TextField>(), isNotNull,
              reason: 'the first field has the focus when it opens');

          for (var i = 0; i < typed.length; i++) {
            await tester.enterText(find.byType(TextFormField).at(i), typed[i]);
          }
          await tester.showKeyboard(find.byType(TextFormField).at(from));
          await _enter(tester);
          if (saves.client.overlay.value != null && find.byType(TextFormField).evaluate().isNotEmpty) {
            await _enter(tester);
          }
          expect(saves.saved, [saved]);

          saves.hold!.complete();
          await tester.pumpAndSettle();
          expect(saves.client.overlay.value, isNull, reason: 'it closes once it has saved');
        });
      }
    }

    testWidgets('saves a feature from any field, once it has a type', (tester) async {
      await _page(tester, saves.client,
          (_) => withFilters(CreateFeatureDialogWidget(bloc: _Features(saves))));
      const typed = ['ling dark mode', 'LING_DARK', 'uni', 'https://omuandco.example'];
      for (var i = 0; i < typed.length; i++) {
        await tester.enterText(find.byType(TextFormField).at(i), typed[i]);
      }
      await _enter(tester);
      await tester.pumpAndSettle();
      expect(saves.saved, isEmpty);
      expect(find.text('Select feature type'), findsNWidgets(2), reason: 'the hint, and now the error');

      await tester.tap(find.byType(FHDropdownButton<FeatureValueType>));
      await tester.pumpAndSettle();
      await tester.tap(find.textContaining('(boolean)').last);
      await tester.pumpAndSettle();
      await tester.showKeyboard(find.byType(TextFormField).first);
      await _enter(tester);
      await tester.pumpAndSettle();
      expect(saves.saved, [typed.join('/')]);
    });

    testWidgets('changes a step from its percentage', (tester) async {
      DraftStep? step;
      await _page(
          tester,
          saves.client,
          (_) => StepDialog(
              client: saves.client,
              type: FeatureValueType.BOOLEAN,
              target: DraftTarget(ScheduledRolloutTargetType.FV_INLINE, 's-orm'),
              title: 'orm',
              step: null,
              onStep: (s) => step = s));
      await tester.enterText(find.byType(TextField), '35');
      await _enter(tester);
      await tester.pumpAndSettle();
      expect(step?.percentage, 350000);
      expect(saves.client.overlay.value, isNull);
    });
  });
}
