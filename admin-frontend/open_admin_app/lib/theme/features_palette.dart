import 'package:material_ui/material_ui.dart';

/// The colours of the features table and the page that edits a feature's value, for the light and dark themes. Text
/// colours have a contrast of at least 4.5:1 with what they are drawn on.
class FeaturesPalette {
  final Color card;
  final Color border;
  final Color muted;
  final Color header;
  final Color hover;
  final Color production;
  final Color productionHeader;
  final Color productionText;
  final Color productionBadge;
  final Color onBack;
  final Color onText;
  final Color offBack;
  final Color offText;
  final Color valueBack;
  final Color valueText;
  final Color retiredBack;
  final Color retiredText;
  final Color lockedBack;
  final Color lockedText;

  /// under [onAccent] text
  final Color accent;
  final Color onAccent;

  /// Each kind of strategy in the features table: a custom one, and an application, portfolio and group strategy. All
  /// have a contrast over 3:1 with what they are on.
  final Color customStrategy;
  final Color applicationStrategy;
  final Color portfolioStrategy;
  final Color groupStrategy;

  const FeaturesPalette._({
    required this.card,
    required this.border,
    required this.muted,
    required this.header,
    required this.hover,
    required this.production,
    required this.productionHeader,
    required this.productionText,
    required this.productionBadge,
    required this.onBack,
    required this.onText,
    required this.offBack,
    required this.offText,
    required this.valueBack,
    required this.valueText,
    required this.retiredBack,
    required this.retiredText,
    required this.lockedBack,
    required this.lockedText,
    required this.accent,
    required this.onAccent,
    required this.customStrategy,
    required this.applicationStrategy,
    required this.portfolioStrategy,
    required this.groupStrategy,
  });

  static const light = FeaturesPalette._(
    card: Color(0xffffffff),
    border: Color(0xffe3e6eb),
    muted: Color(0xff5b6372),
    header: Color(0xfff7f8fa),
    hover: Color(0xfff5f7ff),
    production: Color(0xfffffcf7),
    productionHeader: Color(0xfffff3e3),
    productionText: Color(0xff6b3300),
    productionBadge: Color(0xffffd9a8),
    onBack: Color(0xffd9f2e3),
    onText: Color(0xff11522f),
    offBack: Color(0xffeceef2),
    offText: Color(0xff454c59),
    valueBack: Color(0xffeef1ff),
    valueText: Color(0xff2a3aa6),
    retiredBack: Color(0xfffbe4e4),
    retiredText: Color(0xff8e1f1f),
    lockedBack: Color(0xfffff3e3),
    lockedText: Color(0xff7a3b00),
    accent: Color(0xff3b50d9),
    onAccent: Color(0xffffffff),
    customStrategy: Color(0xff1e7f4f),
    applicationStrategy: Color(0xff6b3fc0),
    portfolioStrategy: Color(0xffb2441d),
    groupStrategy: Color(0xff8a5600),
  );

  static const dark = FeaturesPalette._(
    card: Color(0xff181d26),
    border: Color(0xff323a49),
    muted: Color(0xffa8b0be),
    header: Color(0xff1f2530),
    hover: Color(0xff202735),
    production: Color(0xff211d19),
    productionHeader: Color(0xff33281a),
    productionText: Color(0xffffd9a8),
    productionBadge: Color(0xff6b3d0c),
    onBack: Color(0xff12402a),
    onText: Color(0xffa5e8c2),
    offBack: Color(0xff2f3643),
    offText: Color(0xffd3d8e0),
    valueBack: Color(0xff262f57),
    valueText: Color(0xffc9d1ff),
    retiredBack: Color(0xff5c1a1a),
    retiredText: Color(0xffffc9c4),
    lockedBack: Color(0xff33281a),
    lockedText: Color(0xffffc27a),
    accent: Color(0xff4a5fe8),
    onAccent: Color(0xffffffff),
    customStrategy: Color(0xff5cc491),
    applicationStrategy: Color(0xffb095f0),
    portfolioStrategy: Color(0xfff0906a),
    groupStrategy: Color(0xffdda94a),
  );

  static FeaturesPalette of(BuildContext context) =>
      Theme.of(context).brightness == Brightness.light ? light : dark;
}
