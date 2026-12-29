import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/manage_group_route.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_undo_message.dart';
import 'package:open_admin_app/widgets/group/group_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

AnemicPerson _person(String id, String name, [PersonType type = PersonType.person]) =>
    AnemicPerson(id: id, name: name, type: type, email: type == PersonType.person ? '$id@kwongpastry.example' : null);

final _everyone = {
  for (final p in [
    _person('ling', 'Lingling Kwong'),
    _person('orm', 'Orm Kornaphat'),
    _person('lingorm', 'หลิงหลิง ศิริลักษณ์ คองi'),
    _person('juad', 'juad', PersonType.serviceAccount),
  ])
    p.id: p
};

class _Groups implements GroupServiceApi {
  final members = {
    'g-omu': ['ling', 'juad'],
    'g-admin': ['orm', 'ling'],
  };
  final hold = <String, Completer<void>>{};
  Object? refuses;

  /// who a directory group puts in every group: the server puts them back
  String? fromDirectory;

  Group read(String id) => Group(
      id: id,
      name: const {'g-admin': 'LingOrm Administrators', 'g-uni': 'uni'}[id] ?? 'Omu&Co',
      version: 1,
      admin: id == 'g-admin',
      portfolioId: 'p-omu',
      superMembers: ['orm'],
      simpleMembers: [for (final m in members[id]!) _everyone[m]!]);

  @override
  dynamic noSuchMethod(Invocation invocation) {
    final args = invocation.positionalArguments;
    if (invocation.memberName == #createGroup) {
      members['g-uni'] = [];
      return Future.value(Group(id: 'g-uni', name: 'uni', version: 1, portfolioId: 'p-omu'));
    }
    return Future<Group>(() async {
      final fails = refuses;
      if (fails != null && invocation.memberName != #getGroup) throw fails;
      final id = args[0] as String;
      await hold[id]?.future;
      if (invocation.memberName == #deletePersonFromGroup && args[1] != fromDirectory) members[id]!.remove(args[1]);
      if (invocation.memberName == #addPersonsToGroup) {
        members[id]!.addAll(invocation.namedArguments[#personId] as List<String>);
      }
      return read(id);
    });
  }
}

class _People implements PersonServiceApi {
  final searches = <String>[];
  Object? fails;

  @override
  dynamic noSuchMethod(Invocation invocation) => Future<SearchPersonResult>(() {
        if (fails != null) throw fails!;
        final filter = invocation.namedArguments[#filter] as String;
        searches.add(filter);
        final found = _everyone.values
            .where((p) => p.type == PersonType.person && '${p.name} ${p.email}'.toLowerCase().contains(filter.toLowerCase()))
            .toList();
        return SearchPersonResult(max: found.length, summarisedPeople: [], outstandingRegistrations: [], people: [
          for (final p in found) Person(id: PersonId(id: p.id), name: p.name, email: p.email)
        ]);
      });
}

class _Valley implements StreamValley {
  final groups = BehaviorSubject<List<Group>>.seeded([
    Group(id: 'g-omu', name: 'Omu&Co', version: 1, portfolioId: 'p-omu', memberCount: 2),
    Group(id: 'g-admin', name: 'LingOrm Administrators', version: 1, admin: true, portfolioId: 'p-omu', memberCount: 9),
  ]);

  @override
  Stream<List<Group>> get currentPortfolioGroupsStream => groups.stream;

  @override
  Future<List<Group>> getCurrentPortfolioGroups({bool force = false}) async {
    groups.add([...groups.value, Group(id: 'g-uni', name: 'uni', version: 1, portfolioId: 'p-omu')]);
    return groups.value;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  bool admin = true;
  final said = <Widget>[];
  final errors = <Object?>[];
  @override
  final _Valley streamValley = _Valley();
  @override
  final _Groups groupServiceApi = _Groups();
  @override
  final _People personServiceApi = _People();

  @override
  String? get currentPid => 'p-omu';
  @override
  bool isPortfolioOrSuperAdminForCurrentPid() => admin;
  @override
  bool canManageGroupMembers(String? pid) => true;
  @override
  void addSnackbar(Widget? content) => said.add(content!);
  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle, bool showDetails = true, String messageBody = ''}) async =>
      errors.add(e);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

Finder _id(String id) =>
    find.byWidgetPredicate((w) => w is Semantics && w.properties.identifier == id, description: 'test id $id');

void main() {
  late _Client client;
  late GroupBloc bloc;
  setUp(() => client = _Client());

  Future<void> show(WidgetTester tester, {Size size = const Size(1300, 900), bool still = false, ThemeData? theme}) async {
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(
      theme: theme ?? buildTheme(flexSchemeLight, FHColors.light),
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      builder: (context, child) =>
          MediaQuery(data: MediaQuery.of(context).copyWith(disableAnimations: still), child: child!),
      home: Scaffold(
        body: BlocProvider<GroupBloc>(
            creator: (_, _) => bloc = GroupBloc('g-omu', client),
            child: const SingleChildScrollView(child: ManageGroupRoute(createGroup: false))),
      ),
    ));
    await tester.pumpAndSettle();
  }

  Future<void> look(WidgetTester tester, String text) async {
    await tester.enterText(find.byType(TextField), text);
    await tester.pump(const Duration(milliseconds: 400));
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, String id) async {
    await tester.tap(_id(id));
    await tester.pumpAndSettle();
  }

  String message() => (client.said.last as FHUndoMessage).message;

  testWidgets('the list says how many are in each group, and keeps up with changes made here', (tester) async {
    await show(tester);
    Finder inTile(String group, String words) => find.descendant(of: _id('group-select-$group'), matching: find.text(words));
    expect(inTile('Omu&Co', '2 members'), findsOneWidget);
    // not read yet, so it is as many as the list came with
    expect(inTile('LingOrm Administrators', '9 members · Portfolio administrators'), findsOneWidget);

    await tap(tester, 'group-member-remove-ling@kwongpastry.example');
    expect(inTile('Omu&Co', '1 member'), findsOneWidget);
    await tap(tester, 'group-select-LingOrm Administrators');
    expect(inTile('LingOrm Administrators', '2 members · Portfolio administrators'), findsOneWidget);
    expect(inTile('Omu&Co', '1 member'), findsOneWidget, reason: 'it stays right once another is picked');

    // the list is read again
    client.streamValley.groups.add([
      for (final g in client.streamValley.groups.value) g.copyWith(memberCount: 5)
    ]);
    await tester.pumpAndSettle();
    expect(inTile('Omu&Co', '5 members'), findsOneWidget);
  });

  testWidgets('shows who is in the group, telling machines from people', (tester) async {
    await show(tester);
    expect(find.text('2 members'), findsNWidgets(2), reason: 'over the group and in the list');
    expect(find.text('ling@kwongpastry.example'), findsOneWidget);
    expect(find.text('Machine'), findsOneWidget);
  });

  for (final still in [false, true]) {
    testWidgets('someone removed is gone, and undoing puts them back${still ? ', with no animations' : ''}',
        (tester) async {
      await show(tester, still: still);
      await tap(tester, 'group-member-remove-ling@kwongpastry.example');
      expect(client.groupServiceApi.members['g-omu'], ['juad']);
      expect(find.text('Lingling Kwong'), findsNothing);
      expect(find.text('1 member'), findsNWidgets(2), reason: 'over the group and in the list');
      expect(message(), 'Lingling Kwong removed from Omu&Co');

      (client.said.last as FHUndoMessage).onPressed();
      await tester.pumpAndSettle();
      expect(client.groupServiceApi.members['g-omu'], ['juad', 'ling']);
      expect(find.text('Lingling Kwong'), findsOneWidget);
    });
  }

  testWidgets('an admin service account, which has no email, is removed and put back too', (tester) async {
    await show(tester);
    await tap(tester, 'group-member-remove-juad');
    expect(client.groupServiceApi.members['g-omu'], ['ling']);
    (client.said.last as FHUndoMessage).onPressed();
    await tester.pumpAndSettle();
    expect(client.groupServiceApi.members['g-omu'], ['ling', 'juad']);
  });

  testWidgets('someone who could not be removed stays', (tester) async {
    await show(tester);
    client.groupServiceApi.refuses = ApiException(500, 'chago');
    await tap(tester, 'group-member-remove-juad');
    expect(client.errors, hasLength(1));
    expect(client.said, isEmpty);
    expect(find.text('juad'), findsOneWidget);
  });

  testWidgets('one field finds members, and people to add', (tester) async {
    await show(tester);
    await look(tester, 'orm');
    expect(find.textContaining('Nobody in this group matches "orm"'), findsOneWidget);
    expect(_id('group-member-add-orm@kwongpastry.example'), findsOneWidget);
    await look(tester, 'kwongpastry');
    expect(_id('group-member-add-ling@kwongpastry.example'), findsNothing, reason: 'she is in it already');
    expect(_id('group-member-remove-ling@kwongpastry.example'), findsOneWidget);

    await tap(tester, 'group-member-add-orm@kwongpastry.example');
    expect(client.groupServiceApi.members['g-omu'], ['ling', 'juad', 'orm']);
    expect(message(), 'Orm Kornaphat added to Omu&Co');
    expect(tester.widget<TextField>(find.byType(TextField)).controller!.text, isEmpty, reason: 'ready for the next');
    expect(find.text('3 members'), findsNWidgets(2), reason: 'over the group and in the list');
  });

  testWidgets('what is typed while someone is being added is kept, and so is the name of one who was refused',
      (tester) async {
    String typed() => tester.widget<TextField>(find.byType(TextField)).controller!.text;
    await show(tester);
    await look(tester, 'orm');
    final slow = client.groupServiceApi.hold['g-omu'] = Completer();
    await tester.tap(_id('group-member-add-orm@kwongpastry.example'));
    await tester.pump();
    await tester.enterText(find.byType(TextField), 'หลิงหลิง');
    slow.complete();
    await tester.pumpAndSettle();
    expect(client.groupServiceApi.members['g-omu'], ['ling', 'juad', 'orm']);
    expect(typed(), 'หลิงหลิง');
    expect(_id('group-member-add-lingorm@kwongpastry.example'), findsOneWidget);

    client.groupServiceApi.refuses = ApiException(500, 'chago');
    await tap(tester, 'group-member-add-lingorm@kwongpastry.example');
    expect(typed(), 'หลิงหลิง');
  });

  testWidgets('a group just made can have people added to it', (tester) async {
    await show(tester);
    // the answer about the group shown before comes after the new one is made
    final late = client.groupServiceApi.hold['g-omu'] = Completer();
    await bloc.createGroup('uni');
    late.complete();
    await tester.pumpAndSettle();
    expect(find.text('No members yet'), findsWidgets);
    await look(tester, 'orm');
    await tap(tester, 'group-member-add-orm@kwongpastry.example');
    expect(client.groupServiceApi.members['g-uni'], ['orm']);
  });

  testWidgets('someone the identity provider puts in the group is said to stay, with nothing to undo', (tester) async {
    await show(tester);
    client.groupServiceApi.fromDirectory = 'ling';
    await tap(tester, 'group-member-remove-ling@kwongpastry.example');
    expect((client.said.single as Text).data, contains('Lingling Kwong stays in Omu&Co'));
    expect(_id('group-member-remove-ling@kwongpastry.example'), findsOneWidget);
  });

  testWidgets('a group that is made after the page is left is not shown', (tester) async {
    await show(tester);
    final making = bloc.createGroup('uni');
    // what leaving the page does, before the server has answered
    bloc.dispose();
    await expectLater(making, completes);
    await tester.pumpAndSettle();
  });

  testWidgets('enter adds the only one it can mean, and nobody when there are several', (tester) async {
    await show(tester);
    await look(tester, 'kwongpastry');
    await tester.testTextInput.receiveAction(TextInputAction.done);
    await tester.pumpAndSettle();
    expect(client.groupServiceApi.members['g-omu'], ['ling', 'juad']);
    await look(tester, 'หลิงหลิง');
    await tester.testTextInput.receiveAction(TextInputAction.done);
    await tester.pumpAndSettle();
    expect(client.groupServiceApi.members['g-omu'], ['ling', 'juad', 'lingorm']);
  });

  testWidgets('people are searched for once typing stops, and a failed search says so', (tester) async {
    await show(tester);
    for (final text in ['o', 'or', 'orm']) {
      await tester.enterText(find.byType(TextField), text);
      await tester.pump(const Duration(milliseconds: 50));
    }
    await tester.pumpAndSettle(const Duration(milliseconds: 100));
    expect(client.personServiceApi.searches, ['orm']);
    client.personServiceApi.fails = ApiException(500, 'fiona');
    await look(tester, 'uni');
    expect(find.text("People couldn't be searched. Try again."), findsOneWidget);
    expect(client.errors, isEmpty);
  });

  testWidgets('a superuser can not be removed from administrators, and administrators can not be deleted',
      (tester) async {
    await show(tester);
    expect(find.byTooltip('Delete Omu&Co'), findsOneWidget);
    await tap(tester, 'group-select-LingOrm Administrators');
    expect(find.text('Superuser'), findsOneWidget);
    expect(_id('group-member-remove-orm@kwongpastry.example'), findsNothing);
    expect(_id('group-member-remove-ling@kwongpastry.example'), findsOneWidget);
    expect(find.byTooltip('Delete LingOrm Administrators'), findsNothing);
  });

  testWidgets('a group whose members arrive late does not replace the one picked since', (tester) async {
    await show(tester);
    final late = client.groupServiceApi.hold['g-admin'] = Completer();
    await tester.tap(_id('group-select-LingOrm Administrators'));
    await tester.pump(const Duration(milliseconds: 50));
    expect(find.byType(TextField), findsOneWidget, reason: 'it can be typed in meanwhile');
    expect(find.text('No members yet'), findsNothing, reason: "that isn't known yet");
    await tap(tester, 'group-select-Omu&Co');
    late.complete();
    await tester.pumpAndSettle();
    expect(find.text('juad'), findsOneWidget);
    expect(_id('group-member-remove-orm@kwongpastry.example'), findsNothing);
  });

  testWidgets('a group member manager can change members, but not the groups themselves', (tester) async {
    client.admin = false;
    await show(tester);
    expect(find.text('Create new group'), findsNothing);
    expect(find.byTooltip('Edit Omu&Co'), findsNothing);
    expect(_id('group-member-remove-ling@kwongpastry.example'), findsOneWidget);
  });

  testWidgets('a narrow window has a dropdown of groups instead of a list, in dark too', (tester) async {
    await show(tester, size: const Size(390, 800), theme: buildTheme(flexSchemeDark, FHColors.dark));
    expect(_id('group-select-Omu&Co'), findsNothing);
    await tap(tester, 'group-selector');
    await tester.tap(find.text('LingOrm Administrators').last);
    await tester.pumpAndSettle();
    expect(find.text('Orm Kornaphat'), findsOneWidget);
  });
}
