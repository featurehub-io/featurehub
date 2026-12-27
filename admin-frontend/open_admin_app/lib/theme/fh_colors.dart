import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';

/// The colours an environment policy is drawn in: [onContainer] is for text on [container], and [strong] for marks and
/// borders.
@immutable
class PolicyColours {
  final Color container;
  final Color onContainer;
  final Color strong;

  const PolicyColours({required this.container, required this.onContainer, required this.strong});

  static PolicyColours lerp(PolicyColours a, PolicyColours b, double t) => PolicyColours(
        container: Color.lerp(a.container, b.container, t)!,
        onContainer: Color.lerp(a.onContainer, b.onContainer, t)!,
        strong: Color.lerp(a.strong, b.strong, t)!,
      );
}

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

  /// Each colour an environment policy can have.
  final Map<EnvironmentPolicyColour, PolicyColours> policies;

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
    required this.policies,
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
    policies: {
      EnvironmentPolicyColour.SLATE:
          PolicyColours(container: Color(0xffE9ECEF), onContainer: Color(0xff3A4550), strong: Color(0xff66727F)),
      EnvironmentPolicyColour.RED:
          PolicyColours(container: Color(0xffFDE3E1), onContainer: Color(0xff9B1C1C), strong: Color(0xffD13438)),
      EnvironmentPolicyColour.ORANGE:
          PolicyColours(container: Color(0xffFDE8D8), onContainer: Color(0xff8A3A06), strong: Color(0xffD9620F)),
      EnvironmentPolicyColour.AMBER:
          PolicyColours(container: Color(0xffFBEFC4), onContainer: Color(0xff6B4A00), strong: Color(0xffA87E00)),
      EnvironmentPolicyColour.GREEN:
          PolicyColours(container: Color(0xffDDF3E0), onContainer: Color(0xff1B5E2B), strong: Color(0xff2C9848)),
      EnvironmentPolicyColour.TEAL:
          PolicyColours(container: Color(0xffD5F1EF), onContainer: Color(0xff0B5750), strong: Color(0xff0F9488)),
      EnvironmentPolicyColour.BLUE:
          PolicyColours(container: Color(0xffDCEBFD), onContainer: Color(0xff124C94), strong: Color(0xff2477DB)),
      EnvironmentPolicyColour.VIOLET:
          PolicyColours(container: Color(0xffEBE4FC), onContainer: Color(0xff5429A8), strong: Color(0xff7C4DDB)),
      EnvironmentPolicyColour.PINK:
          PolicyColours(container: Color(0xffFCE1EF), onContainer: Color(0xff94195E), strong: Color(0xffD6408F)),
      EnvironmentPolicyColour.BROWN:
          PolicyColours(container: Color(0xffEFE4DB), onContainer: Color(0xff5F3D24), strong: Color(0xff94694A)),
    },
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
    policies: {
      EnvironmentPolicyColour.SLATE:
          PolicyColours(container: Color(0xff2B323A), onContainer: Color(0xffC6D0DA), strong: Color(0xff8C99A6)),
      EnvironmentPolicyColour.RED:
          PolicyColours(container: Color(0xff4A1F20), onContainer: Color(0xffFFB4AE), strong: Color(0xffF0625D)),
      EnvironmentPolicyColour.ORANGE:
          PolicyColours(container: Color(0xff48290F), onContainer: Color(0xffFFBE8F), strong: Color(0xffF28A3C)),
      EnvironmentPolicyColour.AMBER:
          PolicyColours(container: Color(0xff40330A), onContainer: Color(0xffF5D469), strong: Color(0xffE0B32E)),
      EnvironmentPolicyColour.GREEN:
          PolicyColours(container: Color(0xff193A22), onContainer: Color(0xff9EE0AC), strong: Color(0xff4DBB68)),
      EnvironmentPolicyColour.TEAL:
          PolicyColours(container: Color(0xff0F3936), onContainer: Color(0xff8CE0D8), strong: Color(0xff2FB8AB)),
      EnvironmentPolicyColour.BLUE:
          PolicyColours(container: Color(0xff16335A), onContainer: Color(0xffA9CEFF), strong: Color(0xff559CF2)),
      EnvironmentPolicyColour.VIOLET:
          PolicyColours(container: Color(0xff33235C), onContainer: Color(0xffCFBBFF), strong: Color(0xffA07DF0)),
      EnvironmentPolicyColour.PINK:
          PolicyColours(container: Color(0xff471933), onContainer: Color(0xffFFB0D5), strong: Color(0xffEB6BAE)),
      EnvironmentPolicyColour.BROWN:
          PolicyColours(container: Color(0xff3A2B20), onContainer: Color(0xffDFC1A9), strong: Color(0xffB58A68)),
    },
  );

  /// The colours for [colour]. A newer server's colour that this app doesn't know reads as null, and is drawn as slate.
  PolicyColours policy(EnvironmentPolicyColour? colour) =>
      policies[colour] ?? policies[EnvironmentPolicyColour.SLATE]!;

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
    Map<EnvironmentPolicyColour, PolicyColours>? policies,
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
        policies: policies ?? this.policies,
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
      policies: {
        for (final MapEntry(key: colour, value: colours) in policies.entries)
          colour: PolicyColours.lerp(colours, other.policy(colour), t),
      },
    );
  }
}
