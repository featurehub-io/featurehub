

import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/common/input_fields_validators/input_field_number_formatter.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/percentage_utils.dart';

class PercentageOverrideWidget extends StatefulWidget {
  final RolloutStrategyInstance strategyInstance;
  final int? originalPercentageOverride;
  final bool editable;
  final ValueChanged<int?>? onPercentageOverrideChanged;

  /// told true as something is typed, and false once that has been passed on
  final void Function(Object editor, bool typing)? onTyping;

  PercentageOverrideWidget({super.key, required this.strategyInstance, required this.editable, this.onPercentageOverrideChanged, this.onTyping}):
        originalPercentageOverride = strategyInstance.percentageOverride;

  @override
  State createState() {
    return _PercentageOverrideWidgetState();
  }
}

class _PercentageOverrideWidgetState extends State<PercentageOverrideWidget> {
  final TextEditingController _strategyPercentage = TextEditingController();
  final debouncer = Debouncer(milliseconds: 300);

  // where what is in the field came from
  String? _shown;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();

    // this is also called as the row is moved, when what is being typed may not have been passed on yet
    final percentage = percentageText(widget.strategyInstance.percentageOverride);
    if (percentage != _shown) {
      _strategyPercentage.text = _shown = percentage;
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;

    return Row(
      mainAxisAlignment: MainAxisAlignment.start,
      crossAxisAlignment: CrossAxisAlignment.center,
      children: [
        Flexible(
          child: Text(l10n.percentageOverrideRolloutAt,
              style: Theme.of(context).textTheme.bodySmall),
        ),
        const SizedBox(width: 6.0),
        SizedBox(
          width: 48.0,
          child: TextFormField(
            controller: _strategyPercentage,
            readOnly: !widget.editable,
            textAlign: TextAlign.center,
            keyboardType: TextInputType.number,
            decoration: const InputDecoration(
              isDense: true,
              contentPadding:
                  EdgeInsets.symmetric(horizontal: 6.0, vertical: 8.0),
            ),
            onFieldSubmitted: (_) {
              // do nothing, we don't want to move to the next field
              // as thats "delete" and it triggers it immediately which
              // deletes the percentage
            },
            inputFormatters: [
              DecimalTextInputFormatter(
                  decimalRange: 4, activatedNegativeValues: false)
            ],
            onChanged: (v) {
              widget.onTyping?.call(this, true);
              debouncer.run(() {
                widget.onTyping?.call(this, false);
                widget.strategyInstance.percentageOverride =
                    percentageFromText(_strategyPercentage.text);
                _shown = percentageText(widget.strategyInstance.percentageOverride);
                if (widget.onPercentageOverrideChanged != null &&
                    widget.strategyInstance.percentageOverride !=
                        widget.originalPercentageOverride) {
                  widget.onPercentageOverrideChanged!(
                      widget.strategyInstance.percentageOverride);
                }
              });
            },
          ),
        ),
        const SizedBox(width: 4.0),
        Text(l10n.percentageOverridePercentSign,
            style: Theme.of(context).textTheme.bodySmall),
      ],
    );
  }
}
