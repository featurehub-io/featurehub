import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:open_admin_app/widgets/user/list/list_users_widget.dart';
import 'package:openapi_dart_common/openapi.dart';

class _Client implements ManagementRepositoryClientBloc {
  @override
  late final ServerCapabilities identityProviders = ServerCapabilities(this, ApiClient());

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// 25 people, of whom every one is deactivated, so each row has the icon coloured from the theme
class _People implements ListUsersBloc {
  @override
  final ManagementRepositoryClientBloc mrClient = _Client();

  /// the offset of each page asked for
  final offsets = <int?>[];

  final _people = [
    for (var i = 0; i < 25; i++)
      SearchPerson(
          id: 'ling-$i',
          name: 'Lingling Kwong $i',
          email: 'ling$i@kwong-pastry.com',
          version: 1,
          personType: PersonType.person,
          groupCount: 1,
          whenDeactivated: DateTime(2026, 12, 1))
  ];

  @override
  Future<SearchPersonResult> findPeople(int? pageSize, int? startAt, String? filter, SortOrder? sortOrder,
      PersonType personType,
      {SearchPersonSortBy? sortBy, bool? includeDeactivated}) async {
    offsets.add(startAt);
    final page = _people.skip(startAt ?? 0).take(pageSize ?? 10).toList();
    return SearchPersonResult(
        max: _people.length, people: [], summarisedPeople: page, outstandingRegistrations: []);
  }

  @override
  List<SearchPersonEntry> transformPeople(SearchPersonResult data) => [
        for (final p in data.summarisedPeople)
          SearchPersonEntry(p, OutstandingRegistration(expired: false, id: '', token: ''), data.max)
      ];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

void main() {
  testWidgets('switching theme on page 2 stays on page 2, loads nothing again, and gives the rows the new colours',
      (tester) async {
    tester.view.physicalSize = const Size(1600, 1200);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);

    final people = _People();
    final mode = ValueNotifier(ThemeMode.light);
    await tester.pumpWidget(ValueListenableBuilder<ThemeMode>(
        valueListenable: mode,
        builder: (context, themeMode, _) => MaterialApp(
              theme: myTheme,
              darkTheme: darkTheme,
              themeMode: themeMode,
              localizationsDelegates: AppLocalizations.localizationsDelegates,
              supportedLocales: AppLocalizations.supportedLocales,
              home: Scaffold(
                  body: SingleChildScrollView(
                      child: BlocProvider<ListUsersBloc>(
                          creator: (c, b) => people, child: const PersonListWidget()))),
            )));
    await tester.pumpAndSettle();

    await tester.tap(find.byTooltip('Next page'));
    await tester.pumpAndSettle();
    expect(find.text('Lingling Kwong 10'), findsOneWidget);
    expect(people.offsets, [0, 10]);

    Color iconColour() => tester
        .widget<Icon>(find.descendant(
            of: find.ancestor(of: find.text('Lingling Kwong 10'), matching: find.byType(Table)),
            matching: find.byIcon(Icons.restart_alt_sharp)).first)
        .color!;
    expect(iconColour(), myTheme.colorScheme.error);

    mode.value = ThemeMode.dark;
    await tester.pumpAndSettle();

    expect(find.text('Lingling Kwong 10'), findsOneWidget);
    expect(find.text('Lingling Kwong 0'), findsNothing);
    expect(people.offsets, [0, 10]);
    expect(iconColour(), darkTheme.colorScheme.error);
  });
}
