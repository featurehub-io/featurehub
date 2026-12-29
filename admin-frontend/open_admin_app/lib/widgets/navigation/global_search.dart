import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart' show Portfolio;
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/person_state.dart';
import 'package:open_admin_app/config/route_names.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/navigation/global_search_bloc.dart';
import 'package:open_admin_app/widgets/navigation/nav_pages.dart';

/// The search box in the top bar. It opens the search panel when clicked, or with Ctrl+K (Cmd+K on a Mac) from
/// anywhere. Narrow screens get only its icon.
class GlobalSearchBox extends StatefulWidget {
  final ManagementRepositoryClientBloc mrClient;
  final bool compact;

  const GlobalSearchBox(
      {super.key, required this.mrClient, this.compact = false});

  @override
  State<GlobalSearchBox> createState() => _GlobalSearchBoxState();
}

class _GlobalSearchBoxState extends State<GlobalSearchBox> {
  bool _open = false;

  @override
  void initState() {
    super.initState();
    HardwareKeyboard.instance.addHandler(_onKey);
  }

  @override
  void dispose() {
    HardwareKeyboard.instance.removeHandler(_onKey);
    super.dispose();
  }

  bool _onKey(KeyEvent event) {
    if (event is! KeyDownEvent || event.logicalKey != LogicalKeyboardKey.keyK) {
      return false;
    }
    final keys = HardwareKeyboard.instance;
    if (!(keys.isMetaPressed || keys.isControlPressed)) return false;
    _openPanel();
    return true;
  }

  Future<void> _openPanel() async {
    if (_open || !mounted) return;
    _open = true;
    try {
      await showGlobalSearch(context, widget.mrClient);
    } finally {
      _open = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final scheme = Theme.of(context).colorScheme;
    if (widget.compact) {
      return FHTestId('global-search-open',
          child: IconButton(
              tooltip: l10n.searchShortcut,
              icon: const Icon(Icons.search),
              onPressed: _openPanel));
    }
    return FHTestId('global-search-open',
        child: Tooltip(
          message: l10n.searchShortcut,
          child: Semantics(
            button: true,
            label: l10n.searchButton,
            excludeSemantics: true,
            child: InkWell(
              onTap: _openPanel,
              borderRadius: FHRadius.small,
              child: Container(
                width: 320,
                height: 38,
                padding: const EdgeInsets.symmetric(horizontal: 12),
                decoration: BoxDecoration(
                  color: scheme.surfaceContainerLow,
                  border: Border.all(color: scheme.outlineVariant),
                  borderRadius: FHRadius.small,
                ),
                child: Row(children: [
                  Icon(Icons.search, size: 18, color: scheme.onSurfaceVariant),
                  const SizedBox(width: 8),
                  Expanded(
                      child: Text(l10n.searchButton,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(color: scheme.onSurfaceVariant))),
                  Container(
                    padding:
                        const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                    decoration: BoxDecoration(
                        border: Border.all(color: scheme.outlineVariant),
                        borderRadius: FHRadius.extraSmall),
                    child: Text(
                        defaultTargetPlatform == TargetPlatform.macOS
                            ? '⌘K'
                            : 'Ctrl K',
                        style: Theme.of(context).textTheme.labelSmall),
                  ),
                ]),
              ),
            ),
          ),
        ));
  }
}

/// Whether the search offers a choice between the current portfolio and everywhere: only when there is a current
/// portfolio and the person can see more than one.
bool offerSearchScope(String? currentPortfolioId, List<Portfolio>? portfolios) =>
    currentPortfolioId != null && (portfolios?.length ?? 0) > 1;

/// Opens the search panel over the page.
Future<void> showGlobalSearch(
    BuildContext context, ManagementRepositoryClientBloc mrClient) {
  return showDialog<void>(
    context: context,
    barrierDismissible: true,
    builder: (context) => BlocProvider<GlobalSearchBloc>(
      creator: (c, b) => GlobalSearchBloc(mrClient),
      child: GlobalSearchPanel(mrClient: mrClient),
    ),
  );
}

/// A row of the search panel, in the order Enter takes them: features, applications, service accounts, application
/// strategies, portfolio strategies, feature groups, scheduled rollouts, people, then pages.
class SearchHit {
  /// null when the person may not open it
  final Future<void> Function()? open;

  /// one of the Admin UI's own pages, found in the app rather than by the server
  final bool page;

  SearchHit(this.open, {this.page = false});
}

/// What Enter opens: the first row that can be opened. While a search is on its way, the rows the server found answer
/// the query before it, so then only a page (always matched against what is in the box) can be opened by Enter.
Future<void> Function()? enterTarget(List<SearchHit> hits, GlobalSearchState state) => hits
    .firstWhereOrNull((h) => h.open != null && (h.page || !state.loading))
    ?.open;

/// Whether a service account found by the search can be opened: its list is only for superusers and the admins of
/// its own portfolio, which need not be the current one.
bool canOpenServiceAccount(PersonState person, String portfolioId) =>
    person.isPersonSuperUserOrPortfolioAdmin(portfolioId);

/// Where a person found by the search can be managed, as that page is only for superusers and portfolio admins, in
/// the portfolio it opens in: null when the person searching may not; otherwise the portfolio to switch to first, or
/// a null [switchTo] to stay in the current one.
({String? switchTo})? whereToManagePeople(PersonState person, String? currentPid) {
  if (person.userIsSuperAdmin || person.isPersonSuperUserOrPortfolioAdmin(currentPid)) {
    return (switchTo: null);
  }
  final administered = person.groupList
      .firstWhereOrNull((g) => g.admin == true && g.portfolioId != null)
      ?.portfolioId;
  return administered == null ? null : (switchTo: administered);
}

class GlobalSearchPanel extends StatefulWidget {
  final ManagementRepositoryClientBloc mrClient;

  const GlobalSearchPanel({super.key, required this.mrClient});

  @override
  State<GlobalSearchPanel> createState() => _GlobalSearchPanelState();
}

class _GlobalSearchPanelState extends State<GlobalSearchPanel> {
  final _field = TextEditingController();
  List<NavPage>? _pages;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _pages ??= navPages(context, widget.mrClient);
  }

  @override
  void dispose() {
    _field.dispose();
    super.dispose();
  }

  Future<void> _go(Future<void> Function() open) async {
    final l10n = AppLocalizations.of(context)!;
    final mrClient = widget.mrClient;
    Navigator.of(context).pop();
    try {
      await open();
    } on PortfolioUnavailable {
      mrClient.customError(
          messageTitle: l10n.searchCannotOpenTitle,
          messageBody: l10n.searchCannotOpen);
    } on ApplicationUnavailable {
      mrClient.customError(
          messageTitle: l10n.searchCannotOpenTitle,
          messageBody: l10n.searchCannotOpenApplication);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final bloc = BlocProvider.of<GlobalSearchBloc>(context);
    final size = MediaQuery.of(context).size;
    final theme = Theme.of(context);

    return Align(
      alignment: Alignment.topCenter,
      child: Padding(
        padding: const EdgeInsets.only(top: 56, left: 16, right: 16),
        child: Material(
          elevation: 8,
          borderRadius: FHRadius.medium,
          clipBehavior: Clip.antiAlias,
          child: ConstrainedBox(
            constraints: BoxConstraints(
                maxWidth: 640, maxHeight: size.height * 0.75),
            child: StreamBuilder<GlobalSearchState>(
                stream: bloc.state,
                initialData: bloc.current,
                builder: (context, snapshot) {
                  final state = snapshot.data!;
                  final sections = _sections(context, bloc, state);
                  final hits = sections.expand((s) => s.hits).toList();
                  return Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Padding(
                        padding: const EdgeInsets.fromLTRB(16, 8, 8, 0),
                        child: Row(children: [
                          const Icon(Icons.search),
                          const SizedBox(width: 12),
                          Expanded(
                            child: FHTestId('global-search-field',
                                child: TextField(
                                  controller: _field,
                                  autofocus: true,
                                  maxLength: GlobalSearchBloc.maxQuery,
                                  decoration: InputDecoration(
                                    hintText: l10n.searchHint,
                                    labelText: l10n.searchButton,
                                    border: InputBorder.none,
                                    counterText: '',
                                  ),
                                  onChanged: bloc.setQuery,
                                  onSubmitted: (_) {
                                    final open = enterTarget(hits, state);
                                    if (open != null) _go(open);
                                  },
                                )),
                          ),
                          if (state.loading)
                            const SizedBox(
                                width: 16,
                                height: 16,
                                child:
                                    CircularProgressIndicator(strokeWidth: 2)),
                          IconButton(
                              tooltip: l10n.searchClose,
                              icon: const Icon(Icons.close),
                              onPressed: () => Navigator.of(context).pop()),
                        ]),
                      ),
                      // "this portfolio" and "everywhere" are the same search for someone who can see only one portfolio
                      // (as in most organizations), so the choice is only offered when there is more than one
                      StreamBuilder<List<Portfolio>>(
                        stream: widget.mrClient.streamValley.portfolioListStream,
                        builder: (context, portfolios) => !offerSearchScope(
                                widget.mrClient.currentPid, portfolios.data)
                            ? const SizedBox.shrink()
                            : Padding(
                          padding: const EdgeInsets.symmetric(horizontal: 16),
                          child: Wrap(spacing: 8, children: [
                            FHTestId('global-search-scope-portfolio',
                                child: ChoiceChip(
                                    label: Text(l10n.searchScopePortfolio),
                                    selected: !state.everywhere,
                                    onSelected: (_) =>
                                        bloc.setEverywhere(false))),
                            FHTestId('global-search-scope-everywhere',
                                child: ChoiceChip(
                                    label: Text(l10n.searchScopeEverywhere),
                                    selected: state.everywhere,
                                    onSelected: (_) =>
                                        bloc.setEverywhere(true))),
                          ]),
                        ),
                      ),
                      const Divider(height: 16),
                      Flexible(
                        child: ListView(
                          shrinkWrap: true,
                          padding: const EdgeInsets.only(bottom: 8),
                          children: [
                            ..._message(context, state, sections),
                            for (final section in sections)
                              if (section.hits.isNotEmpty) ...section.widgets,
                          ],
                        ),
                      ),
                      Container(
                        color: theme.colorScheme.surfaceContainerHighest,
                        padding: const EdgeInsets.symmetric(
                            horizontal: 16, vertical: 6),
                        child: Text(l10n.searchKeys,
                            style: theme.textTheme.bodySmall),
                      ),
                    ],
                  );
                }),
          ),
        ),
      ),
    );
  }

  List<Widget> _message(
      BuildContext context, GlobalSearchState state, List<_Section> sections) {
    final l10n = AppLocalizations.of(context)!;
    String? text;
    if (state.failed) {
      text = l10n.searchFailed;
    } else if (!state.searchable &&
        sections.every((s) => s.hits.isEmpty)) {
      text = l10n.searchTooShort;
    } else if (state.searchable &&
        state.results != null &&
        !state.loading &&
        sections.every((s) => s.hits.isEmpty)) {
      text = l10n.searchNothing(state.query.trim());
    }
    if (text == null) return const [];
    return [
      FHTestId('global-search-message',
          child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
              child: Text(text)))
    ];
  }

  List<_Section> _sections(
      BuildContext context, GlobalSearchBloc bloc, GlobalSearchState state) {
    final l10n = AppLocalizations.of(context)!;
    final results = state.searchable ? state.results : null;
    final router = ManagementRepositoryClientBloc.router;
    final sections = <_Section>[];

    if (results != null) {
      sections.add(_Section(context, l10n.searchResultsFeatures, results.moreFeatures, [
        for (final f in results.features)
          _Row(
            id: 'search-feature-${f.id}',
            icon: Icons.flag_outlined,
            title: f.key,
            detail: f.name == f.key ? null : f.name,
            where: l10n.searchInPortfolio(f.applicationName, f.portfolioName),
            open: () => bloc.open(
                portfolioId: f.portfolioId,
                applicationId: f.applicationId,
                route: routeNameFeatureDashboard),
          ),
      ]));
      sections.add(_Section(
          context, l10n.searchApplications, results.moreApplications, [
        for (final a in results.applications)
          _Row(
            id: 'search-application-${a.id}',
            icon: Icons.apps_outlined,
            title: a.name,
            detail: a.description,
            where: a.portfolioName,
            open: () => bloc.open(
                portfolioId: a.portfolioId,
                applicationId: a.id,
                route: routeNameFeatureDashboard),
          ),
      ]));
      // the other kinds: each opens what its own list opens (the server always gives the application and environment
      // of those that are in one), in its portfolio (and application). Their names can be
      // the same in different applications and portfolios, so their rows are known by id, as the features and
      // applications are. Whether one can be opened is decided in its own portfolio, not the current one
      final person = widget.mrClient.personState;
      sections.add(_Section(context, l10n.searchResultsServiceAccounts,
          results.moreServiceAccounts, [
        for (final i in results.serviceAccounts)
          _Row(
            id: 'search-service-account-${i.id}',
            icon: Icons.build_outlined,
            title: i.name,
            where: i.portfolioName,
            open: canOpenServiceAccount(person, i.portfolioId)
                ? () => bloc.open(
                    portfolioId: i.portfolioId, route: '/service-accounts')
                : null,
          ),
      ]));
      sections.add(_Section(context, l10n.searchApplicationStrategies,
          results.moreApplicationStrategies, [
        for (final i in results.applicationStrategies)
          _Row(
            id: 'search-application-strategy-${i.id}',
            icon: Icons.call_split_outlined,
            title: i.name,
            where: l10n.searchInPortfolio(
                i.applicationName ?? '', i.portfolioName),
            open: () => bloc.open(
                portfolioId: i.portfolioId,
                applicationId: i.applicationId,
                route: '/application-strategies'),
          ),
      ]));
      sections.add(_Section(context, l10n.searchPortfolioStrategies,
          results.morePortfolioStrategies, [
        for (final i in results.portfolioStrategies)
          _Row(
            id: 'search-portfolio-strategy-${i.id}',
            icon: Icons.call_split_outlined,
            title: i.name,
            where: i.portfolioName,
            open: () => bloc.open(
                portfolioId: i.portfolioId, route: '/portfolio-strategies'),
          ),
      ]));
      sections.add(_Section(
          context, l10n.searchFeatureGroups, results.moreFeatureGroups, [
        for (final i in results.featureGroups)
          _Row(
            id: 'search-feature-group-${i.id}',
            icon: Icons.auto_awesome_motion_outlined,
            title: i.name,
            where: l10n.searchInEnvironment(
                i.applicationName ?? '', i.environmentName ?? ''),
            open: () => bloc.open(
                portfolioId: i.portfolioId,
                applicationId: i.applicationId,
                route: '/edit-feature-group-strategy-values',
                params: {
                  'appid': [i.applicationId ?? ''],
                  'envid': [i.environmentId ?? ''],
                  'groupid': [i.id],
                }),
          ),
      ]));
      sections.add(_Section(context, l10n.searchScheduledRollouts,
          results.moreScheduledRollouts, [
        for (final i in results.scheduledRollouts)
          _Row(
            id: 'search-scheduled-rollout-${i.id}',
            icon: Icons.schedule_outlined,
            title: i.name,
            where: l10n.searchInEnvironment(
                i.applicationName ?? '', i.environmentName ?? ''),
            open: () => bloc.open(
                portfolioId: i.portfolioId,
                applicationId: i.applicationId,
                environmentId: i.environmentId,
                route: '/scheduled-rollouts'),
          ),
      ]));
      // only someone who may manage people can open one, in a portfolio they administer (people aren't in a
      // portfolio); others (a group member manager) just see who matched
      final manage = whereToManagePeople(person, widget.mrClient.currentPid);
      sections.add(_Section(context, l10n.searchPeople, results.morePeople, [
        for (final p in results.people)
          _Row(
            id: 'search-person-${p.id}',
            icon: Icons.person_outline,
            title: p.name,
            detail: p.email,
            open: manage == null
                ? null
                : manage.switchTo == null
                    ? () async => router.navigateTo('/manage-user', params: {
                          'id': [p.id]
                        })
                    : () => bloc.open(
                        portfolioId: manage.switchTo!,
                        route: '/manage-user',
                        params: {
                          'id': [p.id]
                        }),
          ),
      ]));
    }

    final pages = matchingNavPages(_pages ?? const [], state.query);
    sections.add(_Section(context, l10n.searchPages, false, [
      for (final page in pages)
        _Row(
          id: 'search-page-${page.route}${page.params['tab']?.first ?? ''}',
          icon: page.icon,
          title: page.name,
          where: page.section,
          open: () async => router.navigateTo(page.route, params: page.params),
          page: true,
        ),
    ]));

    return sections;
  }
}

class _Row {
  final String id;
  final IconData icon;
  final String title;
  final String? detail;
  final String? where;
  final Future<void> Function()? open;
  final bool page;

  _Row(
      {required this.id,
      required this.icon,
      required this.title,
      this.detail,
      this.where,
      this.open,
      this.page = false});
}

class _Section {
  final List<SearchHit> hits;
  final List<Widget> widgets;

  _Section._(this.hits, this.widgets);

  factory _Section(
      BuildContext context, String heading, bool more, List<_Row> rows) {
    final theme = Theme.of(context);
    final l10n = AppLocalizations.of(context)!;
    final state = context.findAncestorStateOfType<_GlobalSearchPanelState>()!;
    return _Section._(rows.map((r) => SearchHit(r.open, page: r.page)).toList(), [
      Padding(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 4),
        child: Semantics(
            header: true,
            child: Text(heading.toUpperCase(),
                style: theme.textTheme.labelSmall
                    ?.copyWith(letterSpacing: 0.8))),
      ),
      for (final r in rows)
        FHTestId(r.id,
            child: ListTile(
              dense: true,
              leading: Icon(r.icon, size: 20),
              enabled: r.open != null,
              title: Text.rich(TextSpan(children: [
                TextSpan(
                    text: r.title,
                    style: const TextStyle(fontWeight: FontWeight.w600)),
                if (r.detail != null && r.detail!.isNotEmpty)
                  TextSpan(
                      text: '  ${r.detail}',
                      style: TextStyle(
                          color: theme.colorScheme.onSurfaceVariant)),
              ]), overflow: TextOverflow.ellipsis),
              trailing: r.where == null
                  ? null
                  : ConstrainedBox(
                      constraints: const BoxConstraints(maxWidth: 220),
                      child: Text(r.where!,
                          overflow: TextOverflow.ellipsis,
                          style: theme.textTheme.bodySmall)),
              onTap: r.open == null ? null : () => state._go(r.open!),
            )),
      if (more)
        Padding(
          padding: const EdgeInsets.fromLTRB(56, 0, 16, 4),
          child: Text(l10n.searchMore, style: theme.textTheme.bodySmall),
        ),
    ]);
  }
}
