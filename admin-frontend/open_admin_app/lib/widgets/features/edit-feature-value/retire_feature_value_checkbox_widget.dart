import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

class RetireFeatureValueCheckboxWidget extends StatefulWidget {
  final EnvironmentFeatureValues environmentFeatureValue;
  final EditingFeatureValueBloc fvBloc;
  final bool editable;
  final bool retired;

  const RetireFeatureValueCheckboxWidget(
      {super.key,
      required this.environmentFeatureValue,
      required this.fvBloc,
      required this.editable,
      required this.retired});

  @override
  RetireFeatureValueCheckboxWidgetState createState() =>
      RetireFeatureValueCheckboxWidgetState();
}

class RetireFeatureValueCheckboxWidgetState
    extends State<RetireFeatureValueCheckboxWidget> {
  bool retired = false;

  @override
  void initState() {
    super.initState();
    retired = widget.retired;
  }

  @override
  Widget build(BuildContext context) {
    return FHTestId('feature-value-retired', child: Row(
      children: [
        Checkbox(
          value: retired,
          activeColor: Theme.of(context).colorScheme.error,
          onChanged: (bool? value) {
            if (widget.editable) {
              setState(() {
                retired = value!;
              });
              widget.fvBloc.updateFeatureValueRetiredStatus(value);
            } else {
              null;
            }
          },
        ),
        Text(AppLocalizations.of(context)!.retired,
            style: Theme.of(context).textTheme.bodySmall),
      ],
    ));
  }
}
