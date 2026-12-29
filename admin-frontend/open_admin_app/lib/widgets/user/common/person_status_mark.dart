import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/theme_data.dart';

/// Where someone is between being added and being deactivated, in a word or two.
class PersonStatusMark extends StatelessWidget {
  final PersonStatus status;

  /// whether the link they were to register with has expired
  final bool linkExpired;

  const PersonStatusMark(this.status, {super.key, this.linkExpired = false});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final colours = FHColors.ofTheme(theme);
    final (text, container, onContainer) = switch (status) {
      PersonStatus.active => (l10n.peopleActive, colours.successContainer, colours.onSuccessContainer),
      PersonStatus.invited when linkExpired => (
          l10n.peopleLinkExpired,
          colours.warningContainer,
          colours.onWarningContainer
        ),
      PersonStatus.invited => (l10n.peopleInvited, scheme.primaryContainer, scheme.onPrimaryContainer),
      PersonStatus.deactivated => (l10n.peopleDeactivated, scheme.surfaceContainerHighest, scheme.onSurfaceVariant),
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10.0, vertical: 3.0),
      decoration: BoxDecoration(color: container, borderRadius: FHRadius.small),
      child: Text(text, style: theme.textTheme.labelMedium?.copyWith(color: onContainer)),
    );
  }
}
