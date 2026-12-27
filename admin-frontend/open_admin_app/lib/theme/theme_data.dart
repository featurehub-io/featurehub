import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

export 'package:open_admin_app/theme/fh_colors.dart';

/// The Admin UI's theme. Both brightnesses are built by [buildTheme] from a [ColorScheme] and the [FHColors]
/// extension, so they differ only in their colours.
///
/// Pages take their colours from the theme, never from fixed values:
/// - `Theme.of(context).colorScheme` for Material's roles: `primary` for actions and links, `error` for errors and
///   deletes, `onSurface` for text, `onSurfaceVariant` for secondary text and icons, `outline` and `outlineVariant`
///   for borders, `tertiaryContainer` for something selected, `scrim` behind something modal, and the
///   `surfaceContainer...` levels for backgrounds;
/// - `FHColors.of(context)` for what Material has no role for: success, warning, and the feature and strategy
///   colours;
/// - `Theme.of(context).textTheme` for text: `headlineSmall` a page's title, `titleMedium` a card's or dialog
///   section's title, `titleSmall` a heading within a page or menu, `bodyMedium` ordinary text, `bodySmall`
///   secondary text (already in `onSurfaceVariant`), and `labelLarge`/`labelMedium`/`labelSmall` for buttons, chips
///   and tags.
///   The title and label styles are medium weight (500) and the others regular (400): the app has Roboto in those and
///   in bold (700), which is for emphasis within text. Take the weight from the style where one fits.
///
/// test/theme_usage_test.dart fails on a page with a fixed colour (`Colors.orange`, `Color(0x...)`) or one of
/// ThemeData's older colour names (`primaryColor`, `dividerColor`...), apart from the few it lists with a reason.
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
      indicatorColor: scheme.tertiaryContainer,
      selectedIconTheme: IconThemeData(color: scheme.onTertiaryContainer),
      unselectedIconTheme: IconThemeData(color: scheme.onSurfaceVariant),
      selectedLabelTextStyle: text.labelMedium?.copyWith(color: scheme.onSurface),
      unselectedLabelTextStyle: text.labelMedium,
    ),
    // something selected is in tertiaryContainer everywhere
    listTileTheme: ListTileThemeData(
      selectedTileColor: scheme.tertiaryContainer,
      selectedColor: scheme.onTertiaryContainer,
    ),
    cardTheme: CardThemeData(
      elevation: 2,
      surfaceTintColor: Colors.transparent,
      shadowColor: scheme.shadow.withValues(alpha: 0.3),
    ),
    dialogTheme: const DialogThemeData(surfaceTintColor: Colors.transparent),
    dataTableTheme: DataTableThemeData(
      headingTextStyle: text.titleSmall?.copyWith(fontWeight: FontWeight.w800),
    ),
    snackBarTheme: SnackBarThemeData(
      backgroundColor: colors.warning,
      contentTextStyle: text.bodyMedium?.copyWith(color: colors.onWarning),
      actionTextColor: colors.onWarning,
    ),
    dividerTheme: DividerThemeData(color: scheme.outline, thickness: 1.0),
    inputDecorationTheme: const InputDecorationTheme(filled: false),
  );
}

// The colour schemes. The surfaceContainer levels are the backgrounds, from the page (surface) up:
// surfaceContainerLow for cards, surfaceContainer for the top bar and menu, surfaceContainerHigh for dialogs.
// primary is FeatureHub's blue at the shade where white on it, and it on the page and the menu, meet WCAG AA (4.5:1)
const ColorScheme flexSchemeLight = ColorScheme(
  brightness: Brightness.light,
  primary: Color(0xff3553FE),
  onPrimary: Color(0xffffffff),
  primaryContainer: Color(0xffe9ecef),
  onPrimaryContainer: Color(0xff2c3e50),
  secondary: Color(0xff039be5),
  onSecondary: Color(0xffffffff),
  secondaryContainer: Color(0xff92deff),
  onSecondaryContainer: Color(0xff0d1214),
  tertiary: Color(0xff0277bd),
  onTertiary: Color(0xffffffff),
  tertiaryContainer: Color(0xffD1D7FF),
  onTertiaryContainer: Color(0xff2c3e50),
  error: Color(0xffba1a1a),
  onError: Color(0xffffffff),
  errorContainer: Color(0xffffdad6),
  onErrorContainer: Color(0xff410002),
  surface: Color(0xfff8f9fa),
  onSurface: Color(0xff212529),
  onSurfaceVariant: Color(0xff495057),
  surfaceContainerLowest: Color(0xffffffff),
  surfaceContainerLow: Color(0xffe9ecef),
  surfaceContainer: Color(0xffe9ecef),
  surfaceContainerHigh: Color(0xfff8f9fa),
  surfaceContainerHighest: Color(0xffdee2e6),
  outline: Color(0xffadb5bd),
  outlineVariant: Color(0xffdee2e6),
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
  primaryContainer: Color(0xff2C2F3A),
  onPrimaryContainer: Color(0xffE0E0E0),
  secondary: Color(0xffB0B0B0),
  onSecondary: Color(0xff1A1A1A),
  secondaryContainer: Color(0xff2C2F3A),
  onSecondaryContainer: Color(0xffE0E0E0),
  tertiary: Color(0xff909090),
  onTertiary: Color(0xff1A1A1A),
  tertiaryContainer: Color(0xff38455B),
  onTertiaryContainer: Color(0xffE0E0E0),
  error: Color(0xffEF5350),
  onError: Color(0xffFFFFFF),
  errorContainer: Color(0xff5C1A1A),
  onErrorContainer: Color(0xffFFB4AB),
  surface: Color(0xff0A0A0A),
  onSurface: Color(0xffE0E0E0),
  onSurfaceVariant: Color(0xffB0B0B0),
  surfaceContainerLowest: Color(0xff000000),
  surfaceContainerLow: Color(0xff181D26),
  surfaceContainer: Color(0xff1D222C),
  surfaceContainerHigh: Color(0xff1D222C),
  surfaceContainerHighest: Color(0xff252525),
  outline: Color(0xff404040),
  outlineVariant: Color(0xff2C2C2C),
  shadow: Color(0xff000000),
  scrim: Color(0xff000000),
  inverseSurface: Color(0xffE0E0E0),
  onInverseSurface: Color(0xff1A1A1A),
  inversePrimary: Color(0xff2C2C2C),
  surfaceTint: Color(0x00000000),
);
