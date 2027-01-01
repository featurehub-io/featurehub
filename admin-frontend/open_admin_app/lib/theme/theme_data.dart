import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

export 'package:open_admin_app/theme/fh_colors.dart';
export 'package:open_admin_app/theme/fh_sizes.dart';

/// The Admin UI's theme. Both brightnesses are built by [buildTheme] from a [ColorScheme] and the [FHColors]
/// extension, so they differ only in their colours.
///
/// Pages take their colours from the theme, never from fixed values:
/// - `Theme.of(context).colorScheme` for Material's roles: `primary` for actions and links, `error` for errors and
///   deletes, `onSurface` for text, `onSurfaceVariant` for secondary text and icons, `outline` for the border of
///   something to use (a field), `outlineVariant` for dividers and the borders of things that aren't,
///   `secondaryContainer` for something selected (with a mark or border in `primary`, as the background alone is hard to
///   tell from what is round it), `primaryContainer` for what stands out most, `tertiaryContainer`
///   for information set apart from the page, `scrim` behind something modal, and the `surfaceContainer...` levels
///   for backgrounds. Material's own components use them in the same way, so they need no colours of their own;
/// - `FHColors.of(context)` for what Material has no role for: success, warning, and the feature and strategy
///   colours;
/// - `Theme.of(context).textTheme` for text: `headlineSmall` a page's title, `titleMedium` a card's or dialog
///   section's title, `titleSmall` a heading within a page or menu, `bodyMedium` ordinary text, `bodySmall`
///   secondary text (already in `onSurfaceVariant`), and `labelLarge`/`labelMedium`/`labelSmall` for buttons, chips
///   and tags.
///   The title and label styles are medium weight (500) and the others regular (400): the app has Roboto in those and
///   in bold (700), which is for emphasis within text. Take the size, and any other weight, from the style.
///
/// Their corners, gaps and window widths come from [FHRadius], [FHSpace] and [FHWindow] (fh_sizes.dart). A text field
/// has its border from the theme, so its decoration doesn't give one, and a dropdown is an `FHDropdownButton`, which
/// looks like a field.
///
/// test/theme_usage_test.dart fails on a page with a fixed colour (`Colors.orange`, `Color(0x...)`), one of
/// ThemeData's older colour names (`primaryColor`, `dividerColor`...), or a text size, weight, corner, field border,
/// dropdown or window width of its own, apart from the few it lists with a reason.
final ThemeData myTheme = buildTheme(flexSchemeLight, FHColors.light);

final ThemeData darkTheme = buildTheme(flexSchemeDark, FHColors.dark);

ThemeData buildTheme(ColorScheme scheme, FHColors colors) {
  final base = ThemeData(useMaterial3: true, colorScheme: scheme);
  final text = base.textTheme.copyWith(
    bodySmall: base.textTheme.bodySmall?.copyWith(color: scheme.onSurfaceVariant),
    labelMedium: base.textTheme.labelMedium?.copyWith(color: scheme.onSurfaceVariant),
  );

  return base.copyWith(
    extensions: [colors],
    textTheme: text,
    iconTheme: IconThemeData(color: scheme.onSurfaceVariant),
    // the top bar, menu and rail share one background, a step up from the page
    appBarTheme: AppBarTheme(
      backgroundColor: scheme.surfaceContainer,
      foregroundColor: scheme.onSurface,
      elevation: 0,
      scrolledUnderElevation: 0,
      surfaceTintColor: Colors.transparent,
    ),
    drawerTheme: DrawerThemeData(
      backgroundColor: scheme.surfaceContainer,
      surfaceTintColor: Colors.transparent,
    ),
    navigationRailTheme: NavigationRailThemeData(
      backgroundColor: scheme.surfaceContainer,
      indicatorColor: scheme.secondaryContainer,
      selectedIconTheme: IconThemeData(color: scheme.onSecondaryContainer),
      unselectedIconTheme: IconThemeData(color: scheme.onSurfaceVariant),
      selectedLabelTextStyle: text.labelMedium?.copyWith(color: scheme.onSurface),
      unselectedLabelTextStyle: text.labelMedium,
    ),
    // something selected is in secondaryContainer, as in Material's own components. That is too close to the backgrounds
    // to be the only sign of it (3:1 is needed), so there is a border, or a stronger colour, in primary as well
    listTileTheme: ListTileThemeData(
      selectedTileColor: scheme.secondaryContainer,
      selectedColor: scheme.onSecondaryContainer,
    ),
    chipTheme: ChipThemeData(shape: _ChipShape(scheme)),
    // its border goes round all of its choices, so the chosen one is filled instead
    segmentedButtonTheme: SegmentedButtonThemeData(
      style: ButtonStyle(
        backgroundColor: _whenChosen(scheme.primary),
        foregroundColor: _whenChosen(scheme.onPrimary),
        iconColor: _whenChosen(scheme.onPrimary),
      ),
    ),
    cardTheme: CardThemeData(
      elevation: 2,
      surfaceTintColor: Colors.transparent,
      shadowColor: scheme.shadow.withValues(alpha: 0.3),
    ),
    // in the light a dialog is as bright as the page, which the scrim has darkened behind it
    dialogTheme: DialogThemeData(
      backgroundColor: scheme.brightness == Brightness.light ? scheme.surface : scheme.surfaceContainerHigh,
      surfaceTintColor: Colors.transparent,
    ),
    dataTableTheme: DataTableThemeData(
      headingTextStyle: text.titleSmall?.copyWith(fontWeight: FontWeight.w800),
    ),
    dividerTheme: DividerThemeData(color: scheme.outlineVariant, thickness: 1.0),
    // its colours, for each state a field can be in, are Material's: outline, primary when focused, error
    inputDecorationTheme: const InputDecorationTheme(border: OutlineInputBorder(borderRadius: FHRadius.extraSmall)),
  );
}

/// [colour] for something chosen that can be used, and Material's own otherwise.
WidgetStateProperty<Color?> _whenChosen(Color colour) => WidgetStateProperty.resolveWith((states) =>
    states.contains(WidgetState.selected) && !states.contains(WidgetState.disabled) ? colour : null);

/// A chip's corners and border. The border isn't given to the theme as its `side`, as one that depends on the state is
/// read as if nothing were selected while the light and dark themes fade into each other.
class _ChipShape extends RoundedRectangleBorder implements WidgetStateOutlinedBorder {
  final ColorScheme scheme;

  const _ChipShape(this.scheme) : super(borderRadius: FHRadius.small);

  @override
  OutlinedBorder resolve(Set<WidgetState> states) {
    final disabled = states.contains(WidgetState.disabled);
    return RoundedRectangleBorder(
      borderRadius: borderRadius,
      side: states.contains(WidgetState.selected)
          ? BorderSide(color: disabled ? scheme.outline : scheme.primary, width: 2)
          : BorderSide(color: disabled ? scheme.onSurface.withValues(alpha: 0.12) : scheme.outlineVariant),
    );
  }

  @override
  ShapeBorder? lerpFrom(ShapeBorder? a, double t) =>
      a is _ChipShape ? _ChipShape(ColorScheme.lerp(a.scheme, scheme, t)) : super.lerpFrom(a, t);

  @override
  bool operator ==(Object other) => other is _ChipShape && other.scheme == scheme;

  @override
  int get hashCode => scheme.hashCode;
}

// The colour schemes. The surfaceContainer levels are the backgrounds, each a step further from the page (surface):
// surfaceContainerLow for cards, surfaceContainer for the top bar, side menu and menus, surfaceContainerHigh for
// dialogs in the dark and surfaceContainerHighest for tags and headings within a card.
// primary is FeatureHub's blue at the shade where white on it, and it on the page and the menu, meet WCAG AA (4.5:1)
const ColorScheme flexSchemeLight = ColorScheme(
  brightness: Brightness.light,
  primary: Color(0xff3553FE),
  onPrimary: Color(0xffffffff),
  primaryContainer: Color(0xffDDE3FF),
  onPrimaryContainer: Color(0xff14237A),
  secondary: Color(0xff4C5A92),
  onSecondary: Color(0xffffffff),
  secondaryContainer: Color(0xffD1D7FF),
  onSecondaryContainer: Color(0xff2c3e50),
  tertiary: Color(0xff0277bd),
  onTertiary: Color(0xffffffff),
  tertiaryContainer: Color(0xff92deff),
  onTertiaryContainer: Color(0xff0d1214),
  error: Color(0xffba1a1a),
  onError: Color(0xffffffff),
  errorContainer: Color(0xffffdad6),
  onErrorContainer: Color(0xff410002),
  surface: Color(0xfff8f9fa),
  onSurface: Color(0xff212529),
  onSurfaceVariant: Color(0xff495057),
  surfaceContainerLowest: Color(0xffffffff),
  surfaceContainerLow: Color(0xffeff1f4),
  surfaceContainer: Color(0xffe9ecef),
  surfaceContainerHigh: Color(0xffe6eaed),
  surfaceContainerHighest: Color(0xffdee2e6),
  outline: Color(0xff717a83),
  outlineVariant: Color(0xffc3cad1),
  shadow: Color(0xff000000),
  scrim: Color(0xff000000),
  inverseSurface: Color(0xff111112),
  onInverseSurface: Color(0xfffafafa),
  inversePrimary: Color(0xffaedfff),
  surfaceTint: Color(0xff1565c0),
);

const ColorScheme flexSchemeDark = ColorScheme(
  brightness: Brightness.dark,
  // a lighter tone of the same blue, with dark text on it, as Material 3 does in the dark, so both meet WCAG AA
  primary: Color(0xff8C9EFF),
  onPrimary: Color(0xff1A1A1A),
  primaryContainer: Color(0xff2A3566),
  onPrimaryContainer: Color(0xffDDE3FF),
  secondary: Color(0xffB0B0B0),
  onSecondary: Color(0xff1A1A1A),
  secondaryContainer: Color(0xff38455B),
  onSecondaryContainer: Color(0xffE0E0E0),
  tertiary: Color(0xff909090),
  onTertiary: Color(0xff1A1A1A),
  tertiaryContainer: Color(0xff2C2F3A),
  onTertiaryContainer: Color(0xffE0E0E0),
  error: Color(0xffEF5350),
  onError: Color(0xff1A1A1A),
  errorContainer: Color(0xff5C1A1A),
  onErrorContainer: Color(0xffFFB4AB),
  surface: Color(0xff0A0A0A),
  onSurface: Color(0xffE0E0E0),
  onSurfaceVariant: Color(0xffB0B0B0),
  surfaceContainerLowest: Color(0xff000000),
  surfaceContainerLow: Color(0xff181D26),
  surfaceContainer: Color(0xff1D222C),
  surfaceContainerHigh: Color(0xff232934),
  surfaceContainerHighest: Color(0xff2B323F),
  outline: Color(0xff757f90),
  outlineVariant: Color(0xff3b4351),
  shadow: Color(0xff000000),
  scrim: Color(0xff000000),
  inverseSurface: Color(0xffE0E0E0),
  onInverseSurface: Color(0xff1A1A1A),
  inversePrimary: Color(0xff2C2C2C),
  surfaceTint: Color(0x00000000),
);
