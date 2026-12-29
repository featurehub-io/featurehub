import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/theme/theme_data.dart';

/// The first letter of [name] in a colour that is always the same for that name. People and groups are in a circle, and
/// what isn't a person (a service account) in a scalloped shape, so they are told apart at a glance.
class FHShapeAvatar extends StatelessWidget {
  final String name;
  final bool machine;
  final double size;

  const FHShapeAvatar(this.name, {super.key, this.machine = false, this.size = 40.0});

  static const _colours = [
    EnvironmentPolicyColour.TEAL,
    EnvironmentPolicyColour.VIOLET,
    EnvironmentPolicyColour.AMBER,
    EnvironmentPolicyColour.PINK,
    EnvironmentPolicyColour.BLUE,
    EnvironmentPolicyColour.GREEN,
  ];

  @override
  Widget build(BuildContext context) {
    final trimmed = name.trim();
    // String.hashCode may differ from one release of the app to the next, so it isn't used
    final colour = _colours[trimmed.runes.fold(0, (sum, c) => (sum * 31 + c) % 9973) % _colours.length];
    final colours = FHColors.of(context).policy(colour);
    final shape = machine ? MaterialShapeBorder(shape: MaterialShapes.cookie9Sided) : const CircleBorder();
    // the name is always written beside it
    return ExcludeSemantics(
      child: Container(
        width: size,
        height: size,
        alignment: Alignment.center,
        decoration: ShapeDecoration(color: colours.container, shape: shape),
        child: Text(
          trimmed.isEmpty ? '?' : trimmed.characters.first.toUpperCase(),
          textScaler: TextScaler.noScaling,
          style: Theme.of(context)
              .textTheme
              .titleMedium
              ?.copyWith(fontSize: size * 0.42, height: 1.0, color: colours.onContainer),
        ),
      ),
    );
  }
}
