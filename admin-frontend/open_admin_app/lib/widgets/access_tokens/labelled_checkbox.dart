import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// A checkbox that its label ticks too, no wider than the two of them.
class LabelledCheckbox extends StatelessWidget {
  final String testId;
  final String label;
  final bool value;
  final bool autofocus;
  final ValueChanged<bool> onChanged;

  const LabelledCheckbox(
      {super.key,
      required this.testId,
      required this.label,
      required this.value,
      this.autofocus = false,
      required this.onChanged});

  @override
  Widget build(BuildContext context) => IntrinsicWidth(
      child: FHTestId(testId,
          child: CheckboxListTile(
              dense: true,
              contentPadding: const EdgeInsets.only(right: 8.0),
              controlAffinity: ListTileControlAffinity.leading,
              title:
                  Text(label, style: Theme.of(context).textTheme.bodyMedium),
              value: value,
              autofocus: autofocus,
              onChanged: (ticked) => onChanged(ticked ?? false))));
}
