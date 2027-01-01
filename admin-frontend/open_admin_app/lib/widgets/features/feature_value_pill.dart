import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';

/// The default value of [feature] in one environment.
dynamic defaultValueOf(Feature feature, FeatureValue value) {
  switch (feature.valueType) {
    case FeatureValueType.STRING:
      return value.valueString;
    case FeatureValueType.NUMBER:
      return value.valueNumber;
    case FeatureValueType.BOOLEAN:
      return value.valueBoolean ?? value.value;
    case FeatureValueType.JSON:
      return value.valueJson;
  }
}

/// A feature's value, on one line: on and off have a colour of their own, and one that isn't set looks empty.
class FeatureValuePill extends StatelessWidget {
  final FeatureValueType type;
  final dynamic value;
  final bool small;

  const FeatureValuePill({
    super.key,
    required this.type,
    required this.value,
    this.small = false,
  });

  /// what it says
  static String textOf(
    AppLocalizations l10n,
    FeatureValueType type,
    dynamic value,
  ) {
    if (type == FeatureValueType.BOOLEAN) {
      return value == true ? l10n.featureOn : l10n.featureOff;
    }
    final text = (value?.toString() ?? '').replaceAll('\n', '');
    return text.isEmpty ? l10n.notSet : text;
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final styles = Theme.of(context).textTheme;
    final palette = FeaturesPalette.of(context);
    final isFlag = type == FeatureValueType.BOOLEAN;
    // a flag always has a value
    final on = isFlag && value == true;
    final text = textOf(l10n, type, value);
    final notSet = !isFlag && (value?.toString() ?? '').isEmpty;

    final (Color? back, Color colour) = isFlag
        ? (on
              ? (palette.onBack, palette.onText)
              : (palette.offBack, palette.offText))
        : notSet
        ? (null, palette.muted)
        : (palette.valueBack, palette.valueText);

    return Container(
      padding: EdgeInsets.symmetric(
        horizontal: small ? 6 : 8,
        vertical: small ? 1 : 3,
      ),
      decoration: BoxDecoration(
        color: back,
        border: notSet ? Border.all(color: palette.border) : null,
        borderRadius: FHRadius.small,
      ),
      child: Text(
        text,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: (small ? styles.labelMedium : styles.labelLarge)?.copyWith(
          height: 1.25,
          color: colour,
          fontFamily: isFlag || notSet ? null : 'SourceCodePro',
          fontWeight: isFlag ? FontWeight.bold : null,
        ),
      ),
    );
  }
}
