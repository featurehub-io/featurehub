import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:open_admin_app/api/client_api.dart';

class FHAlertDialog extends StatefulWidget {
  final Widget title;
  final Widget content;
  final List<Widget> actions;
  final Function? escKey;

  const FHAlertDialog(
      {super.key,
      required this.title,
      required this.content,
      required this.actions,
      this.escKey});

  @override
  State<StatefulWidget> createState() {
    return _FHAlertDialogState();
  }
}

class _FHAlertDialogState extends State<FHAlertDialog> {
  final FocusNode _alertDialog = FocusNode();

  @override
  Widget build(BuildContext context) {
    return Stack(children: [
      ModalBarrier(
          dismissible: true,
          color: Theme.of(context).colorScheme.scrim.withValues(alpha: 0.54)),
      KeyboardListener(
        focusNode: _alertDialog,
        onKeyEvent: (key) {
          if (key.logicalKey == LogicalKeyboardKey.escape) {
            if (widget.escKey != null) {
              widget.escKey!();
            } else {
              BlocProvider.of<ManagementRepositoryClientBloc>(context)
                  .removeOverlay();
            }
          }
        },
        child: AlertDialog(
          scrollable: true,
          title: widget.title,
          content: widget.content,
          actions: widget.actions,
          buttonPadding: const EdgeInsets.symmetric(horizontal: 16.0),
        ),
      )
    ]);
  }
}
