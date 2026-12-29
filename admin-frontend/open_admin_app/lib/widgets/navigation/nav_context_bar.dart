import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// The top bar's "where am I": the current portfolio, then the current application, each a labelled button that opens a
/// searchable list to switch. A long name is cut short on the button and shown in full in its tooltip and list.
class NavContextBar extends StatelessWidget {
  final ManagementRepositoryClientBloc mrClient;
  final bool compact;

  const NavContextBar(
      {super.key, required this.mrClient, this.compact = false});

  @override
  Widget build(BuildContext context) {
    return Row(mainAxisSize: MainAxisSize.min, children: [
      Flexible(child: PortfolioButton(mrClient: mrClient, compact: compact)),
      // only between the two: with no portfolio chosen there is no application button after it
      StreamBuilder<String?>(
          stream: mrClient.streamValley.currentPortfolioIdStream,
          builder: (context, pid) => pid.data == null
              ? const SizedBox.shrink()
              : Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 2),
                  child: Text('/',
                      style: TextStyle(
                          color: Theme.of(context).colorScheme.outline, fontSize: 18)),
                )),
      Flexible(child: ApplicationButton(mrClient: mrClient, compact: compact)),
    ]);
  }
}

/// A button with a small caption over a name, used for the organisation, portfolio and application in the top bar.
class NavContextButton extends StatelessWidget {
  final String caption;
  final String name;
  final String tooltip;
  final Widget? badge;
  final double maxWidth;
  final VoidCallback? onPressed;
  final bool showChevron;

  /// drawn as a chip with a border, for the one the person most often switches
  final bool outlined;

  const NavContextButton(
      {super.key,
      required this.caption,
      required this.name,
      required this.tooltip,
      this.badge,
      required this.maxWidth,
      this.onPressed,
      this.showChevron = true,
      this.outlined = false});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Tooltip(
      message: tooltip,
      child: InkWell(
        onTap: onPressed,
        borderRadius: FHRadius.medium,
        child: ConstrainedBox(
          constraints: BoxConstraints(maxWidth: maxWidth),
          child: Container(
            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
            decoration: outlined
                ? BoxDecoration(
                    borderRadius: FHRadius.medium,
                    border: Border.all(color: theme.colorScheme.outlineVariant))
                : null,
            child: Row(mainAxisSize: MainAxisSize.min, children: [
              if (badge != null) ...[badge!, const SizedBox(width: 8)],
              Flexible(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(caption,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.labelSmall?.copyWith(
                            color: theme.colorScheme.onSurfaceVariant)),
                    Text(name,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.titleSmall
                            ?.copyWith(fontWeight: FontWeight.w600)),
                  ],
                ),
              ),
              if (showChevron)
                const Padding(
                  padding: EdgeInsets.only(left: 4),
                  child: Icon(Icons.keyboard_arrow_down, size: 18),
                ),
            ]),
          ),
        ),
      ),
    );
  }
}

/// A square badge with the first letters of a name, so portfolios and applications can be told apart at a glance.
class NameBadge extends StatelessWidget {
  final String name;
  final bool round;

  const NameBadge({super.key, required this.name, this.round = false});

  static String initials(String name) {
    final words = name.trim().split(RegExp(r'\s+')).where((w) => w.isNotEmpty);
    final letters = words.take(2).map((w) => w.characters.first.toUpperCase());
    return letters.isEmpty ? '?' : letters.join();
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return ExcludeSemantics(
      child: Container(
        width: 28,
        height: 28,
        alignment: Alignment.center,
        decoration: BoxDecoration(
          color: scheme.primary,
          shape: round ? BoxShape.circle : BoxShape.rectangle,
          borderRadius: round ? null : FHRadius.small,
        ),
        child: Text(initials(name),
            style: TextStyle(
                fontSize: 11,
                fontWeight: FontWeight.w700,
                color: scheme.onPrimary)),
      ),
    );
  }
}

/// Shows [builder] under [anchor], like a menu, and closes on a click outside or Esc.
Future<T?> showAnchoredPanel<T>(
    BuildContext anchor, WidgetBuilder builder,
    {double width = 420}) {
  final box = anchor.findRenderObject() as RenderBox;
  final topLeft = box.localToGlobal(Offset.zero);
  final screen = MediaQuery.of(anchor).size;
  final left = topLeft.dx.clamp(8.0, (screen.width - width - 8).clamp(8.0, double.infinity));
  final top = topLeft.dy + box.size.height + 4;
  return showDialog<T>(
    context: anchor,
    barrierColor: Colors.transparent,
    builder: (context) => Stack(children: [
      Positioned(
        left: left,
        top: top,
        width: width.clamp(0, screen.width - 16),
        // no taller than the room below the anchor, so the panel's footer stays on screen: its list scrolls instead
        child: ConstrainedBox(
          constraints: BoxConstraints(
              maxHeight: (screen.height - top - 8).clamp(0.0, double.infinity)),
          child: Material(
            elevation: 8,
            borderRadius: FHRadius.medium,
            clipBehavior: Clip.antiAlias,
            child: builder(context),
          ),
        ),
      ),
    ]),
  ).whenComplete(() {
    // the panel's search field must let go of the keyboard as the panel closes: on the web, a text field left holding
    // it keeps the browser's input, and the next dialog's fields then can't be typed into or read
    FocusManager.instance.primaryFocus?.unfocus();
  });
}

class PortfolioButton extends StatelessWidget {
  final ManagementRepositoryClientBloc mrClient;
  final bool compact;

  const PortfolioButton(
      {super.key, required this.mrClient, this.compact = false});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return StreamBuilder<List<Portfolio>>(
        stream: mrClient.streamValley.portfolioListStream,
        builder: (context, list) {
          if (!list.hasData || list.data!.isEmpty) {
            return const SizedBox.shrink();
          }
          return StreamBuilder<ReleasedPortfolio>(
              stream: mrClient.streamValley.currentPortfolioStream,
              builder: (context, current) {
                final rel = current.data;
                final name = rel == null || rel.isNull()
                    ? l10n.selectPortfolio
                    : rel.portfolio.name;
                return Builder(
                  builder: (anchor) => FHTestId('portfolio-selector',
                      child: NavContextButton(
                        caption: l10n.navPortfolio,
                        name: name,
                        tooltip: l10n.navSwitchPortfolio(name),
                        badge: NameBadge(name: name),
                        outlined: true,
                        maxWidth: compact ? 200 : 320,
                        onPressed: () => showAnchoredPanel(
                            anchor,
                            (_) => PortfolioSwitcher(
                                mrClient: mrClient,
                                portfolios: list.data!,
                                currentId: rel == null || rel.isNull()
                                    ? null
                                    : rel.portfolio.id)),
                      )),
                );
              });
        });
  }
}

class ApplicationButton extends StatelessWidget {
  final ManagementRepositoryClientBloc mrClient;
  final bool compact;

  const ApplicationButton(
      {super.key, required this.mrClient, this.compact = false});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return StreamBuilder<String?>(
        stream: mrClient.streamValley.currentPortfolioIdStream,
        builder: (context, pid) {
          if (pid.data == null) return const SizedBox.shrink();
          return StreamBuilder<ReleasedApplication>(
              stream: mrClient.streamValley.currentAppStream,
              builder: (context, current) {
                final app = current.data;
                final name = app == null || app.isNull()
                    ? l10n.navChooseApplication
                    : app.application.name;
                return Builder(
                  builder: (anchor) => FHTestId('current-application-selector',
                      child: NavContextButton(
                        caption: l10n.navApplication,
                        name: name,
                        tooltip: l10n.navSwitchApplication(name),
                        maxWidth: compact ? 180 : 260,
                        onPressed: () {
                          mrClient.streamValley.getCurrentPortfolioApplications();
                          showAnchoredPanel(
                              anchor,
                              (_) => ApplicationSwitcher(
                                  mrClient: mrClient,
                                  currentId: app == null || app.isNull()
                                      ? null
                                      : app.application.id),
                              width: 360);
                        },
                      )),
                );
              });
        });
  }
}

/// A list of things to switch to, with a search field over it. Each row's accessible name is exactly the thing's name,
/// so it can be found by it.
class _SwitcherList extends StatefulWidget {
  final String searchHint;
  final String searchTestId;
  final List<({String id, String name, String? detail})> items;
  final String? currentId;
  final ValueChanged<String> onChosen;
  final String emptyText;
  final Widget? footer;

  const _SwitcherList(
      {required this.searchHint,
      required this.searchTestId,
      required this.items,
      required this.currentId,
      required this.onChosen,
      required this.emptyText,
      this.footer});

  @override
  State<_SwitcherList> createState() => _SwitcherListState();
}

class _SwitcherListState extends State<_SwitcherList> {
  String _filter = '';

  // the current entry, so a long list opens scrolled to it rather than to the top; the entries may arrive after the
  // list first shows, so this happens the first time it is there
  final _currentKey = GlobalKey();
  bool _scrolledToCurrent = false;

  void _scrollToCurrent(Duration _) {
    final ctx = _currentKey.currentContext;
    if (!mounted || ctx == null || _scrolledToCurrent) return;
    _scrolledToCurrent = true;
    Scrollable.ensureVisible(ctx, alignment: 0.5);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final f = _filter.trim().toLowerCase();
    final shown = f.isEmpty
        ? widget.items
        : widget.items.where((i) => i.name.toLowerCase().contains(f)).toList();
    final current = widget.items.where((i) => i.id == widget.currentId);
    if (!_scrolledToCurrent && f.isEmpty && current.isNotEmpty) {
      WidgetsBinding.instance.addPostFrameCallback(_scrollToCurrent);
    }

    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 12, 12, 4),
          child: FHTestId(widget.searchTestId,
              child: TextField(
                autofocus: true,
                decoration: InputDecoration(
                  isDense: true,
                  prefixIcon: const Icon(Icons.search, size: 18),
                  hintText: widget.searchHint,
                  labelText: widget.searchHint,
                ),
                onChanged: (v) => setState(() => _filter = v),
                onSubmitted: (_) {
                  if (shown.isNotEmpty) widget.onChosen(shown.first.id);
                },
              )),
        ),
        if (widget.items.isNotEmpty)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 2),
            child: Text(l10n.navShownOf(shown.length.toString(),
                    widget.items.length.toString()),
                style: theme.textTheme.bodySmall),
          ),
        if (f.isEmpty && current.isNotEmpty && current.first.detail != null)
          Container(
            margin: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
            padding: const EdgeInsets.all(8),
            decoration: BoxDecoration(
                color: theme.colorScheme.surfaceContainerHighest,
                borderRadius: FHRadius.small),
            child: Text(current.first.detail!,
                maxLines: 3,
                overflow: TextOverflow.ellipsis,
                style: theme.textTheme.bodySmall),
          ),
        // the list gives up height first when the panel is short of room, so the search field and footer stay
        Flexible(
          child: ConstrainedBox(
          constraints: const BoxConstraints(maxHeight: 360),
          child: shown.isEmpty
              ? Padding(
                  padding: const EdgeInsets.all(16),
                  child: Text(
                      widget.items.isEmpty ? widget.emptyText : l10n.navNoMatch))
              : SingleChildScrollView(
                  child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    for (final item in shown)
                      Semantics(
                        key: item.id == widget.currentId ? _currentKey : null,
                        button: true,
                        selected: item.id == widget.currentId,
                        label: item.name,
                        excludeSemantics: true,
                        onTap: () => widget.onChosen(item.id),
                        child: ListTile(
                          dense: true,
                          selected: item.id == widget.currentId,
                          // the background alone is hard to tell from the list's
                          shape: item.id == widget.currentId
                              ? Border(
                                  left: BorderSide(
                                      width: 4,
                                      color: theme.colorScheme.primary))
                              : null,
                          leading: NameBadge(name: item.name),
                          title: Text(item.name,
                              maxLines: 2, overflow: TextOverflow.ellipsis),
                          trailing: item.id == widget.currentId
                              ? Text(l10n.navCurrent,
                                  style: theme.textTheme.labelSmall)
                              : null,
                          onTap: () => widget.onChosen(item.id),
                        ),
                      ),
                  ],
                )),
          ),
        ),
        if (widget.footer != null) ...[
          const Divider(height: 1),
          widget.footer!,
        ],
      ],
    );
  }
}

class PortfolioSwitcher extends StatelessWidget {
  final ManagementRepositoryClientBloc mrClient;
  final List<Portfolio> portfolios;
  final String? currentId;

  const PortfolioSwitcher(
      {super.key,
      required this.mrClient,
      required this.portfolios,
      required this.currentId});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final router = ManagementRepositoryClientBloc.router;
    final sorted = [...portfolios]
      ..sort((a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()));
    return _SwitcherList(
      searchHint: l10n.navFindPortfolio,
      searchTestId: 'portfolio-switcher-search',
      items: [
        for (final p in sorted)
          (
            id: p.id,
            name: p.name,
            detail: (p.description ?? '').trim().isEmpty ? null : p.description
          )
      ],
      currentId: currentId,
      emptyText: l10n.navNoMatch,
      onChosen: (id) {
        Navigator.of(context).pop();
        if (id != currentId) {
          mrClient.setCurrentPid(id);
          mrClient.setCurrentAid(null);
        }
      },
      footer: router.canUseRoute('/portfolios')
          ? TextButton.icon(
              icon: const Icon(Icons.cases_outlined, size: 18),
              label: Text(l10n.navManagePortfolios),
              onPressed: () {
                Navigator.of(context).pop();
                router.navigateTo('/portfolios');
              })
          : null,
    );
  }
}

class ApplicationSwitcher extends StatelessWidget {
  final ManagementRepositoryClientBloc mrClient;
  final String? currentId;

  const ApplicationSwitcher(
      {super.key, required this.mrClient, required this.currentId});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return StreamBuilder<List<Application>>(
        stream: mrClient.streamValley.currentPortfolioApplicationsStream,
        builder: (context, snapshot) {
          final apps = [...(snapshot.data ?? <Application>[])]
            ..sort((a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()));
          return _SwitcherList(
            searchHint: l10n.navFindApplication,
            searchTestId: 'application-switcher-search',
            items: [
              for (final a in apps)
                (
                  id: a.id,
                  name: a.name,
                  detail: (a.description ?? '').trim().isEmpty
                      ? null
                      : a.description
                )
            ],
            currentId: currentId,
            emptyText: l10n.navNoApplications,
            onChosen: (id) {
              Navigator.of(context).pop();
              mrClient.setCurrentAid(id);
            },
            footer: TextButton.icon(
                icon: const Icon(Icons.apps_outlined, size: 18),
                label: Text(l10n.navAllApplications),
                onPressed: () {
                  Navigator.of(context).pop();
                  ManagementRepositoryClientBloc.router.navigateTo('/applications');
                }),
          );
        });
  }
}
