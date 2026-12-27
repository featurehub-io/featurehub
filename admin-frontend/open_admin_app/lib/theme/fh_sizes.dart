import 'package:material_ui/material_ui.dart';

/// Material 3's corners, from the least rounded to the most. What they are for:
/// https://m3.material.io/styles/shape/corner-radius-scale
abstract final class FHRadius {
  /// 4: fields, small tags and marks
  static const extraSmall = BorderRadius.all(Radius.circular(4.0));

  /// 8: chips, and boxes and buttons within a page
  static const small = BorderRadius.all(Radius.circular(8.0));

  /// 12: cards
  static const medium = BorderRadius.all(Radius.circular(12.0));

  /// 16: large boxes
  static const large = BorderRadius.all(Radius.circular(16.0));

  /// 28: dialogs
  static const extraLarge = BorderRadius.all(Radius.circular(28.0));

  /// round at both ends, whatever its height
  static const full = BorderRadius.all(Radius.circular(1000.0));
}

/// Gaps between things, and between them and what they are in.
abstract final class FHSpace {
  static const extraSmall = 4.0;
  static const small = 8.0;
  static const medium = 16.0;
  static const large = 24.0;
  static const extraLarge = 32.0;
}

/// Material 3's window sizes: the width each starts at, where a page may lay itself out differently.
/// https://m3.material.io/foundations/layout/applying-layout/window-size-classes
abstract final class FHWindow {
  /// 600: a small tablet. Anything narrower is a phone
  static const medium = 600.0;

  /// 840: a tablet on its side
  static const expanded = 840.0;

  /// 1200: a laptop
  static const large = 1200.0;

  /// 1600: a desktop
  static const extraLarge = 1600.0;
}
