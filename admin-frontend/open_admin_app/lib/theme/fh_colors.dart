import 'package:material_ui/material_ui.dart';

/// The colours the Admin UI needs that Material's [ColorScheme] has no role for: success and warning, and the
/// colours that tell the kinds of feature value and strategy apart. Everything else comes from the [ColorScheme].
///
/// Read it with `FHColors.of(context)`. Like the [ColorScheme], each `onX` colour is for text and icons drawn on `x`,
/// and each pair meets WCAG AA contrast (4.5:1).
@immutable
class FHColors extends ThemeExtension<FHColors> {
  /// Something worked, is on, or is allowed (as text or an icon on the surface).
  final Color success;
  final Color onSuccess;
  final Color successContainer;
  final Color onSuccessContainer;

  /// Something needs attention but isn't an error: a lock, a warning, a notice (as text or an icon on the surface).
  final Color warning;
  final Color onWarning;
  final Color warningContainer;
  final Color onWarningContainer;

  /// A boolean feature that is on, and one that is off.
  final Color featureOn;
  final Color featureOff;

  /// The default value of a feature, and each kind of strategy that can change it.
  final Color defaultValue;
  final Color rolloutStrategy;
  final Color groupStrategy;
  final Color applicationStrategy;
  final Color portfolioStrategy;

  const FHColors({
    required this.success,
    required this.onSuccess,
    required this.successContainer,
    required this.onSuccessContainer,
    required this.warning,
    required this.onWarning,
    required this.warningContainer,
    required this.onWarningContainer,
    required this.featureOn,
    required this.featureOff,
    required this.defaultValue,
    required this.rolloutStrategy,
    required this.groupStrategy,
    required this.applicationStrategy,
    required this.portfolioStrategy,
  });

  static const light = FHColors(
    success: Color(0xff276B2B),
    onSuccess: Color(0xffFFFFFF),
    successContainer: Color(0xffC8E6C9),
    onSuccessContainer: Color(0xff0B3D10),
    warning: Color(0xff9A4507),
    onWarning: Color(0xffFFFFFF),
    warningContainer: Color(0xffFFE9B3),
    onWarningContainer: Color(0xff4A2A00),
    featureOn: Color(0xff11C8B5),
    featureOff: Color(0xffF44C49),
    defaultValue: Color(0xff4DA1FF),
    rolloutStrategy: Color(0xff2DCD7A),
    groupStrategy: Color(0xffE1AE46),
    applicationStrategy: Color(0xffE040FB),
    portfolioStrategy: Color(0xffFF7043),
  );

  static const dark = FHColors(
    success: Color(0xff81C784),
    onSuccess: Color(0xff0B3D10),
    successContainer: Color(0xff1E3A20),
    onSuccessContainer: Color(0xffC8E6C9),
    warning: Color(0xffFFB74D),
    onWarning: Color(0xff1A1A1A),
    warningContainer: Color(0xff4A3000),
    onWarningContainer: Color(0xffFFDDB0),
    featureOn: Color(0xff11C8B5),
    featureOff: Color(0xffF44C49),
    defaultValue: Color(0xff4DA1FF),
    rolloutStrategy: Color(0xff2DCD7A),
    groupStrategy: Color(0xffE1AE46),
    applicationStrategy: Color(0xffE040FB),
    portfolioStrategy: Color(0xffFF7043),
  );

  /// The theme's colours, or those for its brightness when the theme has none (a test that builds its own
  /// [ThemeData]).
  static FHColors of(BuildContext context) => ofTheme(Theme.of(context));

  /// As [of], for code that has the [ThemeData] but no [BuildContext] to hand.
  static FHColors ofTheme(ThemeData theme) =>
      theme.extension<FHColors>() ?? (theme.brightness == Brightness.dark ? dark : light);

  @override
  FHColors copyWith({
    Color? success,
    Color? onSuccess,
    Color? successContainer,
    Color? onSuccessContainer,
    Color? warning,
    Color? onWarning,
    Color? warningContainer,
    Color? onWarningContainer,
    Color? featureOn,
    Color? featureOff,
    Color? defaultValue,
    Color? rolloutStrategy,
    Color? groupStrategy,
    Color? applicationStrategy,
    Color? portfolioStrategy,
  }) =>
      FHColors(
        success: success ?? this.success,
        onSuccess: onSuccess ?? this.onSuccess,
        successContainer: successContainer ?? this.successContainer,
        onSuccessContainer: onSuccessContainer ?? this.onSuccessContainer,
        warning: warning ?? this.warning,
        onWarning: onWarning ?? this.onWarning,
        warningContainer: warningContainer ?? this.warningContainer,
        onWarningContainer: onWarningContainer ?? this.onWarningContainer,
        featureOn: featureOn ?? this.featureOn,
        featureOff: featureOff ?? this.featureOff,
        defaultValue: defaultValue ?? this.defaultValue,
        rolloutStrategy: rolloutStrategy ?? this.rolloutStrategy,
        groupStrategy: groupStrategy ?? this.groupStrategy,
        applicationStrategy: applicationStrategy ?? this.applicationStrategy,
        portfolioStrategy: portfolioStrategy ?? this.portfolioStrategy,
      );

  @override
  FHColors lerp(ThemeExtension<FHColors>? other, double t) {
    if (other is! FHColors) return this;
    Color l(Color a, Color b) => Color.lerp(a, b, t)!;
    return FHColors(
      success: l(success, other.success),
      onSuccess: l(onSuccess, other.onSuccess),
      successContainer: l(successContainer, other.successContainer),
      onSuccessContainer: l(onSuccessContainer, other.onSuccessContainer),
      warning: l(warning, other.warning),
      onWarning: l(onWarning, other.onWarning),
      warningContainer: l(warningContainer, other.warningContainer),
      onWarningContainer: l(onWarningContainer, other.onWarningContainer),
      featureOn: l(featureOn, other.featureOn),
      featureOff: l(featureOff, other.featureOff),
      defaultValue: l(defaultValue, other.defaultValue),
      rolloutStrategy: l(rolloutStrategy, other.rolloutStrategy),
      groupStrategy: l(groupStrategy, other.groupStrategy),
      applicationStrategy: l(applicationStrategy, other.applicationStrategy),
      portfolioStrategy: l(portfolioStrategy, other.portfolioStrategy),
    );
  }
}
