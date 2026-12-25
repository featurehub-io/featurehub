import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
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

  const FeatureValuePill({super.key, required this.type, required this.value});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final palette = FeaturesPalette.of(context);
    final isFlag = type == FeatureValueType.BOOLEAN;
    // a flag always has a value
    final on = isFlag && value == true;
    final text = isFlag
        ? (on ? l10n.featureOn : l10n.featureOff)
        : (value?.toString() ?? '').replaceAll('\n', '');
    final notSet = text.isEmpty;

    final (Color? back, Color colour) = isFlag
        ? (on
            ? (palette.onBack, palette.onText)
            : (palette.offBack, palette.offText))
        : notSet
            ? (null, palette.muted)
            : (palette.valueBack, palette.valueText);

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
          color: back,
          border: notSet ? Border.all(color: palette.border) : null,
          borderRadius: BorderRadius.circular(6)),
      child: Text(notSet ? l10n.notSet : text,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(
              fontSize: 13,
              height: 1.25,
              color: colour,
              fontFamily: isFlag || notSet ? null : 'SourceCodePro',
              fontWeight: isFlag ? FontWeight.w600 : FontWeight.w500)),
    );
  }
}
