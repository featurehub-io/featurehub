import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/utils/browser/browser.dart' as browser;
import 'package:open_admin_app/widget_creator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// A page outside the Admin UI that the help menu links to, opened in a new tab.
class HelpLink {
  final String label;
  final String url;

  /// the menu item's id for tests: `help-link-<id>`
  final String id;

  const HelpLink({required this.label, required this.url, required this.id});
}

/// The links open-source FeatureHub offers: its documentation and its source.
List<HelpLink> defaultHelpLinks() => const [
      HelpLink(
          label: 'Documentation',
          url: 'https://docs.featurehub.io',
          id: 'docs'),
      HelpLink(
          label: 'GitHub',
          url: 'https://github.com/featurehub-io/featurehub',
          id: 'github'),
    ];

/// The "?" in the top bar: a menu of [WidgetCreator.helpLinks], each opening in a new tab.
class HelpMenu extends StatelessWidget {
  const HelpMenu({super.key});

  @override
  Widget build(BuildContext context) {
    final links = widgetCreator.helpLinks();
    if (links.isEmpty) return const SizedBox.shrink();
    return FHTestId('help-menu',
        child: PopupMenuButton<HelpLink>(
          tooltip: AppLocalizations.of(context)!.helpMenu,
          icon: const Icon(Icons.help_outline),
          position: PopupMenuPosition.under,
          onSelected: (link) => browser.openWindow(link.url, 'new tab'),
          itemBuilder: (context) => [
            for (final link in links)
              PopupMenuItem<HelpLink>(
                value: link,
                child: FHTestId('help-link-${link.id}',
                    child: Row(children: [
                      Expanded(child: Text(link.label)),
                      const SizedBox(width: 16),
                      const Icon(Icons.arrow_outward_outlined, size: 16),
                    ])),
              ),
          ],
        ));
  }
}
