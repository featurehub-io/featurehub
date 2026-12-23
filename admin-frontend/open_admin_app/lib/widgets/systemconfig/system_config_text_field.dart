import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';

class SystemConfigTextField extends StatefulWidget {
  final SystemConfig field;
  final InputDecoration? decoration;
  final FormFieldValidator<String>? validator;

  const SystemConfigTextField(
      {super.key,
        required this.field,
        this.decoration,
        this.validator});

  @override
  State<StatefulWidget> createState() {
    return SystemConfigTextFieldState();
  }
}

class SystemConfigTextFieldState extends State<SystemConfigTextField> {
  final TextEditingController _textField = TextEditingController();

  /// the stored value the text was last set from
  String? _shown;

  void _show() {
    _shown = widget.field.value?.toString();
    _textField.text = _shown ?? '';
  }

  /// only when the stored value (or the field) has changed: what has been typed but not saved yet survives the form
  /// being rebuilt, such as when another field on it changes
  void _showIfChanged(SystemConfigTextField? oldWidget) {
    if ((oldWidget != null && !identical(oldWidget.field, widget.field)) ||
        widget.field.value?.toString() != _shown) {
      _show();
    }
  }

  @override
  void initState() {
    super.initState();

    _show();
  }

  @override
  void didUpdateWidget(SystemConfigTextField oldWidget) {
    super.didUpdateWidget(oldWidget);

    _showIfChanged(oldWidget);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();

    _showIfChanged(null);
  }

  @override
  void dispose() {
    _textField.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Expanded(
            child: TextFormField(
              controller: _textField,
              textInputAction: TextInputAction.next,
              autofocus: true,
              validator: widget.validator,
              autocorrect: false,
              onSaved: (val) => widget.field.value = val,
              decoration: widget.decoration,
            )),
      ],
    );
  }
}
