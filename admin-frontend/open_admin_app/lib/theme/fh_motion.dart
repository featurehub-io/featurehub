import 'package:flutter/physics.dart';
import 'package:material_ui/material_ui.dart';

/// How long a movement takes, and its curve.
typedef Motion = ({Duration duration, Curve curve});

/// Material 3's springs, for Flutter's implicit animations (AnimatedContainer and so on), which take a duration and a
/// curve: https://m3.material.io/styles/motion/overview/how-it-works
///
/// All of them are instant for someone whose device asks for less motion, so a page uses these rather than durations of
/// its own.
abstract final class FHMotion {
  /// Things that change shape or place, and are small: a button, a chip. They go a little past where they stop.
  static Motion fast(BuildContext context) => _of(context, _fast);

  /// Things that change shape or place, and are larger: a panel, a bar.
  static Motion standard(BuildContext context) => _of(context, _standard);

  /// Colours, fading, and anything that must not go past where it stops, such as a row folding away.
  static Motion effects(BuildContext context) => _of(context, _effects);

  static const Motion _fast = (duration: Duration(milliseconds: 350), curve: SpringCurve(Springs.expressiveFastSpatial, 0.35));
  static const Motion _standard =
      (duration: Duration(milliseconds: 450), curve: SpringCurve(Springs.expressiveDefaultSpatial, 0.45));
  static const Motion _effects =
      (duration: Duration(milliseconds: 200), curve: SpringCurve(Springs.expressiveDefaultEffects, 0.2));

  static Motion _of(BuildContext context, Motion motion) =>
      MediaQuery.disableAnimationsOf(context) ? (duration: Duration.zero, curve: Curves.linear) : motion;
}

/// Where [spring], let go at 0, is on its way to 1 over [seconds], by when it has all but stopped.
class SpringCurve extends Curve {
  final SpringDescription spring;
  final double seconds;

  const SpringCurve(this.spring, this.seconds);

  @override
  double transformInternal(double t) => SpringSimulation(spring, 0.0, 1.0, 0.0).x(t * seconds);
}
