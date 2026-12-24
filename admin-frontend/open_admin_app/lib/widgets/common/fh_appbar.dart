import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/dynamic-locale/fh_dynamic_locale.dart';

import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/version.dart';
import 'package:open_admin_app/widget_creator.dart';
import 'package:open_admin_app/widgets/common/fh_person_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/dynamic-theme/fh_dynamic_theme.dart';
import 'package:open_admin_app/widgets/notifications/notification_bell.dart';
import 'package:open_admin_app/widgets/stepper/stepper_container.dart';

class FHappBar extends StatelessWidget {
  const FHappBar({super.key});

  @override
  Widget build(BuildContext context) {
    final mrBloc = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    bool isWide = MediaQuery.of(context).size.width > 815;

    return AppBar(
      leading: Builder(
        builder: (BuildContext context) {
          return StreamBuilder<bool>(
              stream: mrBloc.menuOpened,
              builder: (context, snapshot) {
                if (snapshot.hasData && snapshot.data == true) {
                  return IconButton(
                      tooltip: AppLocalizations.of(context)!.closeMenu,
                      splashRadius: 20,
                      icon: const Icon(Icons.menu, size: 20.0),
                      onPressed: () => mrBloc.menuOpened.add(false));
                } else {
                  return IconButton(
                      tooltip: AppLocalizations.of(context)!.openMenu,
                      splashRadius: 20,
                      icon: const Icon(Icons.menu, size: 20.0),
                      onPressed: () => mrBloc.menuOpened.add(true));
                }
              });
        },
      ),
      titleSpacing: 0.0,
      title: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          SizedBox(
            height: kToolbarHeight - 20,
            child: isWide
                ? (Theme.of(context).brightness == Brightness.light
                    ? Image.asset('assets/logo/FeatureHub-primary-navy.png')
                    : Image.asset('assets/logo/FeatureHubPrimaryWhite.png'))
                : Image.asset(
                    'assets/logo/FeatureHub-icon.png',
                  ),
          ),
          if (appVersion != 'main')
            Padding(
              padding: const EdgeInsets.only(bottom: 8.0),
              child: Row(
                children: [
                  Text(
                    ' (v$appVersion)',
                    style: const TextStyle(fontSize: 10.0),
                  ),
                  const SizedBox(
                    width: 16.0,
                  ),
                  if (isWide) widgetCreator.newVersionCheckWidget()
                ],
              ),
            )
        ],
      ),
      actions: <Widget>[
        widgetCreator.orgNameContainer(mrBloc),
        const SizedBox(width: 8.0),
        StreamBuilder<Person>(
            stream: mrBloc.personStream,
            builder: (BuildContext context, AsyncSnapshot<Person> snapshot) {
              if (snapshot.hasData && mrBloc.isLoggedIn) {
                final person = snapshot.data!;
                var light = Theme.of(context).brightness == Brightness.light;
                return Row(children: [
                  if (mrBloc.identityProviders.notificationsSupported)
                    NotificationBell(
                        key: ValueKey('notifications-${person.id?.id}'),
                        mrBloc: mrBloc),
                  // the only way to the person's own pages, so it can't be left out of tabbing like the rest
                  _ProfileMenu(mrBloc: mrBloc, person: person),
                  ExcludeFocus(
                    excluding: true, // prevent tabbing to the app bar
                    child: Row(
                      children: [
                        if (isWide)
                          const SizedBox(
                            width: 32.0,
                          ),
                        widgetCreator.externalDocsLinksWidget(),
                        if (isWide)
                          const SizedBox(
                            width: 16.0,
                          ),
                        _LanguageDropdown(),
                        IconButton(
                            // splashRadius: 20,
                            tooltip: light
                                ? AppLocalizations.of(context)!.darkMode
                                : AppLocalizations.of(context)!.lightMode,
                            color: Theme.of(context).colorScheme.primary,
                            icon: Icon(light
                                ? Icons.dark_mode_outlined
                                : Icons.light_mode_outlined),
                            onPressed: () {
                              DynamicTheme.of(context).setBrightness(
                                  light ? Brightness.dark : Brightness.light);
                            }),
                        StepperRocketButton(mrBloc: mrBloc),
                        IconButton(
                            onPressed: () async {
                              await mrBloc.logout();
                              ManagementRepositoryClientBloc.router
                                  .navigateTo('/');
                            },
                            color: Theme.of(context).colorScheme.primary,
                            icon: const Icon(Icons.exit_to_app),
                            tooltip: AppLocalizations.of(context)!.signOut),
                      ],
                    ),
                  )
                ]);
              } else {
                return const SizedBox.shrink();
              }
            })
      ],
    );
  }
}

/// The signed-in person, with a menu of the pages about themselves where the server has any.
class _ProfileMenu extends StatelessWidget {
  final ManagementRepositoryClientBloc mrBloc;
  final Person person;

  const _ProfileMenu({required this.mrBloc, required this.person});

  @override
  Widget build(BuildContext context) {
    final who = "${person.name} \n${person.email}";
    final avatar = PersonAvatar(person: person);
    final tokens = mrBloc.identityProviders.accessTokensSupported;
    final mcp = mrBloc.identityProviders.mcpSupported;
    if (!tokens && !mcp) {
      return Tooltip(message: who, child: avatar);
    }
    return FHTestId('profile-menu',
        child: PopupMenuButton<String>(
          tooltip: who,
          offset: const Offset(0, kToolbarHeight),
          onSelected: (route) =>
              ManagementRepositoryClientBloc.router.navigateTo(route),
          itemBuilder: (context) => [
            if (tokens)
              PopupMenuItem(
                  value: '/access-tokens',
                  child: FHTestId('profile-menu-access-tokens',
                      child: Text(AppLocalizations.of(context)!.accessTokens))),
            if (mcp)
              PopupMenuItem(
                  value: '/ai-assistants',
                  child: FHTestId('profile-menu-ai-assistants',
                      child: Text(AppLocalizations.of(context)!.mcpConnections))),
          ],
          child: avatar,
        ));
  }
}

class _LanguageDropdown extends StatelessWidget {
  static const _languages = <String, String>{
    'en': 'English',
    'zh': '中文',
  };

  static const _abbreviations = <String, String>{
    'en': 'En',
    'zh': '中',
  };

  @override
  Widget build(BuildContext context) {
    final localeState = DynamicLocale.of(context);
    final currentCode = localeState.locale.languageCode;
    final currentAbbr = _abbreviations[currentCode] ?? currentCode;

    return PopupMenuButton<String>(
      tooltip: 'Select language',
      initialValue: currentCode,
      offset: const Offset(0, kToolbarHeight),
      onSelected: (code) => localeState.setLocale(Locale(code)),
      itemBuilder: (_) => _languages.entries
          .map<PopupMenuEntry<String>>((e) => PopupMenuItem<String>(
                value: e.key,
                child: Text(e.value),
              ))
          .toList(),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 8.0),
        child: Text(
          currentAbbr,
          style: TextStyle(
            color: Theme.of(context).colorScheme.primary,
            fontWeight: FontWeight.bold,
            fontSize: 14,
          ),
        ),
      ),
    );
  }
}
