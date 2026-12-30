import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// What was just done, with a button for what can be done about it: for addSnackbar, which keeps it up longer than other
/// messages so there is time to use it.
class FHActionMessage extends StatefulWidget {
  static const shownFor = Duration(seconds: 10);

  final String message;
  final String testId;
  final String? label;
  final VoidCallback onPressed;

  const FHActionMessage(this.message, {super.key, required this.testId, this.label, required this.onPressed});

  @override
  State<FHActionMessage> createState() => _FHActionMessageState();
}

class _FHActionMessageState extends State<FHActionMessage> {
  /// it can still be pressed while the message goes away, and undoing twice is refused
  bool _pressed = false;

  @override
  Widget build(BuildContext context) => Row(
        children: [
          Expanded(child: Text(widget.message)),
          FHTestId(widget.testId,
              child: TextButton(
                style: TextButton.styleFrom(foregroundColor: Theme.of(context).colorScheme.inversePrimary),
                onPressed: () {
                  if (_pressed) return;
                  _pressed = true;
                  ScaffoldMessenger.maybeOf(context)?.hideCurrentSnackBar();
                  widget.onPressed();
                },
                child: Text(widget.label ?? AppLocalizations.of(context)!.undo),
              )),
        ],
      );
}

/// What was just done, with a button that undoes it.
class FHUndoMessage extends FHActionMessage {
  const FHUndoMessage(super.message, {super.key, required VoidCallback onUndo})
      : super(testId: 'undo', onPressed: onUndo);
}

/// Shows [content] at the foot of the page. One with a button replaces the messages before it at once: waiting its turn
/// behind them, it would leave the undo of something older under what was just done.
void showMessage(ScaffoldMessengerState messenger, Widget content) {
  if (content is! FHActionMessage) {
    messenger.showSnackBar(SnackBar(content: content));
    return;
  }
  messenger.clearSnackBars();
  messenger.showSnackBar(SnackBar(content: content, duration: FHActionMessage.shownFor));
}
