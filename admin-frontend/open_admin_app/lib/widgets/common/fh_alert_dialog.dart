import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:open_admin_app/api/client_api.dart';

/// For a dialog that takes data entry: Enter in any of its text fields does what its save button does.
///
/// Give each single-line field `onEditingComplete`, rather than `onFieldSubmitted`, a call to the same method as the
/// button. The field then keeps the focus, so Tab carries on from it when the form was refused. Text fields only:
/// Enter on a dropdown, checkbox or button works that control, and in a field of several lines it starts a new line.
mixin SubmitsOnce<T extends StatefulWidget> on State<T> {
  bool _submitting = false;

  /// Runs [submit] unless the last one is still running, so that pressing Enter twice (or holding it down) doesn't
  /// create two of something.
  Future<void> submitOnce(Future<void> Function() submit) async {
    if (_submitting) return;
    _submitting = true;
    try {
      await submit();
    } finally {
      _submitting = false;
    }
  }
}

/// A dialog shown over the page by [ManagementRepositoryClientBloc.addOverlay]. It isn't a route, so it keeps the
/// keyboard to itself: it takes the focus when it opens, and Tab goes round what is in it.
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
  // only listens for Escape: Tab must not stop on it
  final FocusNode _alertDialog = FocusNode(skipTraversal: true);
  final FocusScopeNode _contents = FocusScopeNode();

  @override
  void initState() {
    super.initState();
    // autofocus wouldn't take the focus from another dialog this is shown over (an error over a form, say), which would
    // then still get the keys. It goes back there when this closes.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _contents.requestFocus();
    });
  }

  @override
  void dispose() {
    _alertDialog.dispose();
    _contents.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Stack(children: [
      ModalBarrier(
          dismissible: true,
          color: Theme.of(context).colorScheme.scrim.withValues(alpha: 0.54)),
      KeyboardListener(
        focusNode: _alertDialog,
        onKeyEvent: (key) {
          // not when it is released: that may be the Escape that closed something over this dialog
          if (key is KeyDownEvent && key.logicalKey == LogicalKeyboardKey.escape) {
            if (widget.escKey != null) {
              widget.escKey!();
            } else {
              BlocProvider.of<ManagementRepositoryClientBloc>(context)
                  .removeOverlay();
            }
          }
        },
        child: FocusScope(
          node: _contents,
          child: AlertDialog(
            scrollable: true,
            title: widget.title,
            content: widget.content,
            actions: widget.actions,
            buttonPadding: const EdgeInsets.symmetric(horizontal: 16.0),
          ),
        ),
      )
    ]);
  }
}
