import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

/// The colour's name, such as "Teal".
String policyColourName(EnvironmentPolicyColour colour, AppLocalizations l10n) => switch (colour) {
      EnvironmentPolicyColour.SLATE => l10n.envPolicyColourSlate,
      EnvironmentPolicyColour.RED => l10n.envPolicyColourRed,
      EnvironmentPolicyColour.ORANGE => l10n.envPolicyColourOrange,
      EnvironmentPolicyColour.AMBER => l10n.envPolicyColourAmber,
      EnvironmentPolicyColour.GREEN => l10n.envPolicyColourGreen,
      EnvironmentPolicyColour.TEAL => l10n.envPolicyColourTeal,
      EnvironmentPolicyColour.BLUE => l10n.envPolicyColourBlue,
      EnvironmentPolicyColour.VIOLET => l10n.envPolicyColourViolet,
      EnvironmentPolicyColour.PINK => l10n.envPolicyColourPink,
      EnvironmentPolicyColour.BROWN => l10n.envPolicyColourBrown,
    };

/// The colours [policy] is drawn with, null for no policy.
PolicyColours? policyColoursOf(BuildContext context, EnvironmentPolicy? policy) =>
    policy == null ? null : FHColors.of(context).policy(policy.colour);

/// "Policy: Production", or that there is none
String policyText(AppLocalizations l10n, EnvironmentPolicy? policy) =>
    policy == null ? l10n.envPolicyNone : l10n.envPolicyNamed(policy.name);

/// A policy's name in its colour, or "No policy" in an outline.
class PolicyChip extends StatelessWidget {
  final String name;

  /// null draws it as "No policy" is
  final PolicyColours? colours;

  const PolicyChip._(this.name, this.colours);

  factory PolicyChip.named(String name, PolicyColours colours) => PolicyChip._(name, colours);

  factory PolicyChip.of(BuildContext context, EnvironmentPolicy? policy) => PolicyChip._(
      policy?.name ?? AppLocalizations.of(context)!.envPolicyNone, policyColoursOf(context, policy));

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final c = colours;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10.0, vertical: 3.0),
      decoration: BoxDecoration(
        color: c?.container,
        border: Border.all(color: c?.strong ?? scheme.outline),
        borderRadius: FHRadius.medium,
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (c != null) ...[
            Container(width: 8.0, height: 8.0, decoration: BoxDecoration(color: c.strong, shape: BoxShape.circle)),
            const SizedBox(width: 7.0),
          ],
          Flexible(
            child: Text(
              name,
              overflow: TextOverflow.ellipsis,
              style: Theme.of(context)
                  .textTheme
                  .labelLarge
                  ?.copyWith(fontSize: 13.0, color: c?.onContainer ?? scheme.onSurfaceVariant),
            ),
          ),
        ],
      ),
    );
  }
}

/// A small square in the colour of an environment's policy, an outline when it has none. The environment's name is
/// always written beside it; hovering says which policy.
class PolicyMark extends StatelessWidget {
  final EnvironmentPolicy? policy;
  final double size;

  const PolicyMark(this.policy, {super.key, this.size = 12.0});

  @override
  Widget build(BuildContext context) {
    final colours = policyColoursOf(context, policy);
    final l10n = AppLocalizations.of(context)!;
    return Tooltip(
      message: policy == null ? l10n.envPolicyNone : l10n.envPolicyNamed(policy!.name),
      child: Container(
        width: size,
        height: size,
        decoration: BoxDecoration(
          color: colours?.strong,
          border: colours == null ? Border.all(color: Theme.of(context).colorScheme.outline, width: 2.0) : null,
          borderRadius: FHRadius.extraSmall,
        ),
      ),
    );
  }
}

/// An environment's name, after a mark in the colour of its policy.
class EnvironmentName extends StatelessWidget {
  final String name;
  final EnvironmentPolicy? policy;
  final TextStyle? style;

  const EnvironmentName({super.key, required this.name, required this.policy, this.style});

  @override
  Widget build(BuildContext context) => Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          PolicyMark(policy),
          const SizedBox(width: FHSpace.small),
          Flexible(child: Text(name, style: style, overflow: TextOverflow.ellipsis)),
        ],
      );
}

/// What [policy], or having none, means for an environment: the defaults a new feature starts with there, and apart
/// from them what holds for the environment itself, such as whether AI agents can make changes in it.
class PolicyFacts extends StatelessWidget {
  final EnvironmentPolicy? policy;

  const PolicyFacts(this.policy, {super.key});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final p = policy;
    final colour = theme.colorScheme.onSurfaceVariant;

    Widget fact(IconData icon, String text) => Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(icon, size: 16.0, color: colour),
            const SizedBox(width: 5.0),
            Flexible(child: Text(text, style: theme.textTheme.bodySmall?.copyWith(fontSize: 13.0, color: colour))),
          ],
        );

    Widget group(String label, List<Widget> facts) => Wrap(
          spacing: 14.0,
          runSpacing: 4.0,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Text(label, style: theme.textTheme.labelMedium?.copyWith(fontSize: 13.0, color: colour)),
            ...facts,
          ],
        );

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      spacing: 6.0,
      children: [
        group(l10n.envPolicyFeatureDefaults, [
          p?.lockDefault == true
              ? fact(Icons.lock, l10n.envPolicyFactLocked)
              : fact(Icons.lock_open_outlined, l10n.envPolicyFactUnlocked),
          p?.retireDefault == true
              ? fact(Icons.block, l10n.envPolicyFactRetired)
              : fact(Icons.check_circle_outline, l10n.envPolicyFactAvailable),
        ]),
        group(l10n.envPolicyEnvironmentSettings, [
          p?.aiChanges == false
              ? fact(Icons.do_not_disturb_on_outlined, l10n.envPolicyFactNoAi)
              : fact(Icons.smart_toy_outlined, l10n.envPolicyFactAi),
          if (p != null && !p.deleteWarning) fact(Icons.warning_amber_outlined, l10n.envPolicyFactNoDeleteWarning),
          if (p?.legacyProduction == true) fact(Icons.flag_outlined, l10n.envPolicyFactLegacyProduction),
        ]),
      ],
    );
  }
}
