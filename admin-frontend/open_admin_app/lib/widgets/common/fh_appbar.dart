import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/widgets/accessibility/screen_reader_support.dart';
import 'package:open_admin_app/widgets/common/external_docs_links_widget.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/dynamic-locale/fh_dynamic_locale.dart';

import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widget_creator.dart';
import 'package:open_admin_app/widgets/common/fh_person_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/dynamic-theme/fh_dynamic_theme.dart';
import 'package:open_admin_app/widgets/notifications/notification_bell.dart';
import 'package:open_admin_app/widgets/navigation/global_search.dart';
import 'package:open_admin_app/widgets/navigation/nav_context_bar.dart';
import 'package:open_admin_app/widgets/stepper/stepper_container.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

class FHappBar extends StatelessWidget {
  const FHappBar({super.key});

  @override
  Widget build(BuildContext context) {
    final mrBloc = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    final width = MediaQuery.of(context).size.width;
    final isWide = width >= FHWindow.expanded;
    final roomy = width > 1280;

    return AppBar(
      leading: StreamBuilder<bool>(
          stream: mrBloc.menuOpened,
          builder: (context, snapshot) {
            final open = snapshot.hasData && snapshot.data == true;
            return IconButton(
                tooltip: open
                    ? AppLocalizations.of(context)!.closeMenu
                    : AppLocalizations.of(context)!.openMenu,
                splashRadius: 20,
                icon: const Icon(Icons.menu, size: 20.0),
                onPressed: () => mrBloc.menuOpened.add(!open));
          }),
      titleSpacing: 0.0,
      // the organisation (where it has one), portfolio and application: where the person is, each one switchable
      title: Row(
        children: [
          ExcludeFocus(
            child: SizedBox(
              height: kToolbarHeight - 24,
              child: isWide
                  ? (Theme.of(context).brightness == Brightness.light
                      ? Image.asset('assets/logo/FeatureHub-primary-navy.png')
                      : Image.asset('assets/logo/FeatureHubPrimaryWhite.png'))
                  : Image.asset('assets/logo/FeatureHub-icon.png'),
            ),
          ),
          const SizedBox(width: 16),
          StreamBuilder<Person>(
              stream: mrBloc.personStream,
              builder: (context, snapshot) {
                if (!snapshot.hasData || !mrBloc.isLoggedIn) {
                  return const SizedBox.shrink();
                }
                return Flexible(
                  child: Row(mainAxisSize: MainAxisSize.min, children: [
                    widgetCreator.orgNameContainer(mrBloc),
                    Flexible(
                        child:
                            NavContextBar(mrClient: mrBloc, compact: !roomy)),
                  ]),
                );
              }),
        ],
      ),
      actions: <Widget>[
        StreamBuilder<Person>(
            stream: mrBloc.personStream,
            builder: (BuildContext context, AsyncSnapshot<Person> snapshot) {
              if (snapshot.hasData && mrBloc.isLoggedIn) {
                final person = snapshot.data!;
                return Row(children: [
                  GlobalSearchBox(mrClient: mrBloc, compact: !roomy),
                  const SizedBox(width: 8),
                  // the documentation and source links
                  const HelpMenu(),
                  StepperRocketButton(mrBloc: mrBloc),
                  if (mrBloc.identityProviders.notificationsSupported)
                    NotificationBell(
                        key: ValueKey('notifications-${person.id?.id}'),
                        mrBloc: mrBloc),
                  const SizedBox(width: 4),
                  // the only way to the person's own pages and to signing out, so it can't be left out of tabbing
                  _ProfileMenu(mrBloc: mrBloc, person: person, showName: isWide),
                  const SizedBox(width: 8),
                ]);
              } else {
                return const SizedBox.shrink();
              }
            })
      ],
    );
  }
}

/// The signed-in person, with their role, and a menu of their own pages (where the server has any), the language and
/// theme, and signing out.
class _ProfileMenu extends StatelessWidget {
  final ManagementRepositoryClientBloc mrBloc;
  final Person person;
  final bool showName;

  const _ProfileMenu(
      {required this.mrBloc, required this.person, required this.showName});

  static const _signOut = '#sign-out';
  static const _theme = '#theme:';
  static const _screenReader = '#screen-reader';

  String _role(AppLocalizations l10n) {
    if (mrBloc.userIsSuperAdmin) return l10n.userRoleSuperuser;
    if (mrBloc.userIsCurrentPortfolioAdmin) return l10n.userRolePortfolioAdmin;
    return l10n.userRoleMember;
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final tokens = mrBloc.identityProviders.accessTokensSupported;
    final mcp = mrBloc.identityProviders.mcpSupported;
    final name = person.name ?? '';

    return StreamBuilder<ReleasedPortfolio>(
        // the role depends on the current portfolio
        stream: mrBloc.streamValley.currentPortfolioStream,
        builder: (context, _) {
          final role = _role(l10n);
          return FHTestId('profile-menu',
              child: PopupMenuButton<String>(
                tooltip: l10n.userMenu(name),
                offset: const Offset(0, kToolbarHeight),
                // wide enough for the three themes side by side
                constraints:
                    const BoxConstraints(minWidth: 112, maxWidth: 360),
                onSelected: (choice) async {
                  if (choice == _signOut) {
                    await mrBloc.logout();
                    ManagementRepositoryClientBloc.router.navigateTo('/');
                  } else if (choice.startsWith(_theme)) {
                    DynamicTheme.of(context).setMode(ThemeMode.values
                        .byName(choice.substring(_theme.length)));
                  } else if (choice == _screenReader) {
                    screenReaderSupport.choose(!screenReaderSupport.value);
                  } else if (choice.startsWith('#locale:')) {
                    DynamicLocale.of(context)
                        .setLocale(Locale(choice.substring(8)));
                  } else {
                    ManagementRepositoryClientBloc.router.navigateTo(choice);
                  }
                },
                itemBuilder: (context) => [
                  PopupMenuItem<String>(
                    enabled: false,
                    child: ListTile(
                      contentPadding: EdgeInsets.zero,
                      leading: PersonAvatar(person: person),
                      // it can't be chosen, but it is there to be read, so it isn't faded as something disabled is
                      title: Text(name,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(color: theme.colorScheme.onSurface)),
                      subtitle: Text('${person.email ?? ''}\n$role',
                          maxLines: 2, overflow: TextOverflow.ellipsis),
                    ),
                  ),
                  if (tokens || mcp) const PopupMenuDivider(),
                  if (tokens)
                    PopupMenuItem(
                        value: '/access-tokens',
                        child: FHTestId('profile-menu-access-tokens',
                            child: Text(l10n.accessTokens))),
                  if (mcp)
                    PopupMenuItem(
                        value: '/ai-agents',
                        child: FHTestId('profile-menu-ai-agents',
                            child: Text(l10n.mcpConnections))),
                  const PopupMenuDivider(),
                  for (final language in _Languages.languages.entries)
                    PopupMenuItem(
                        value: '#locale:${language.key}',
                        child: Row(children: [
                          Icon(
                              DynamicLocale.of(context).locale.languageCode ==
                                      language.key
                                  ? Icons.radio_button_checked
                                  : Icons.radio_button_unchecked,
                              size: 18),
                          const SizedBox(width: 12),
                          Text('${l10n.userLanguage}: ${language.value}'),
                        ])),
                  const PopupMenuDivider(),
                  _ThemeChoice(DynamicTheme.of(context).mode),
                  const PopupMenuDivider(),
                  PopupMenuItem(
                      value: _screenReader,
                      child: Row(children: [
                        const Icon(Icons.accessibility_new, size: 18),
                        const SizedBox(width: 12),
                        Text(screenReaderSupport.value
                            ? l10n.screenReaderSupportOff
                            : l10n.screenReaderSupportOn),
                      ])),
                  const PopupMenuDivider(),
                  PopupMenuItem(
                      value: _signOut,
                      child: Row(children: [
                        const Icon(Icons.exit_to_app, size: 18),
                        const SizedBox(width: 12),
                        Text(l10n.signOut),
                      ])),
                ],
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 4),
                  child: Row(mainAxisSize: MainAxisSize.min, children: [
                    PersonAvatar(person: person),
                    if (showName) ...[
                      const SizedBox(width: 8),
                      ConstrainedBox(
                        constraints: const BoxConstraints(maxWidth: 160),
                        child: Column(
                            mainAxisSize: MainAxisSize.min,
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(name,
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: theme.textTheme.titleSmall),
                              Text(role,
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: theme.textTheme.labelSmall),
                            ]),
                      ),
                      const Icon(Icons.keyboard_arrow_down, size: 18),
                    ],
                  ]),
                ),
              ));
        });
  }
}

/// Light, dark or as the system is, in one row of the profile menu.
class _ThemeChoice extends PopupMenuEntry<String> {
  final ThemeMode mode;

  const _ThemeChoice(this.mode);

  @override
  double get height => 88;

  @override
  bool represents(String? value) => false;

  @override
  State<_ThemeChoice> createState() => _ThemeChoiceState();
}

class _ThemeChoiceState extends State<_ThemeChoice> {
  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    ButtonSegment<ThemeMode> segment(
            ThemeMode mode, IconData icon, String label) =>
        ButtonSegment(
            value: mode,
            icon: Icon(icon, size: 18),
            label: FHTestId('profile-menu-theme-${mode.name}',
                child: Text(label)));

    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Text(l10n.theme, style: Theme.of(context).textTheme.labelLarge),
        const SizedBox(height: 8),
        Semantics(
          container: true,
          explicitChildNodes: true,
          label: l10n.theme,
          child: SegmentedButton<ThemeMode>(
            showSelectedIcon: false,
            segments: [
              segment(ThemeMode.light, Icons.light_mode_outlined,
                  l10n.themeLight),
              segment(
                  ThemeMode.dark, Icons.dark_mode_outlined, l10n.themeDark),
              segment(ThemeMode.system, Icons.computer, l10n.themeSystem),
            ],
            selected: {widget.mode},
            // so that choosing the one there already closes the menu, as it does for a language
            emptySelectionAllowed: true,
            onSelectionChanged: (chosen) => Navigator.pop(context,
                '${_ProfileMenu._theme}${(chosen.firstOrNull ?? widget.mode).name}'),
          ),
        ),
      ]),
    );
  }
}

/// The languages the Admin UI is translated into, by language code.
class _Languages {
  static const languages = <String, String>{
    'en': 'English',
    'zh': '中文',
  };
}
