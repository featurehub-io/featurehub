import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// What was just done, with a button that undoes it: for addSnackbar, which keeps it up longer than other messages so
/// there is time to use it.
class FHUndoMessage extends StatefulWidget {
  static const shownFor = Duration(seconds: 10);

  final String message;
  final VoidCallback onUndo;

  const FHUndoMessage(this.message, {super.key, required this.onUndo});

  @override
  State<FHUndoMessage> createState() => _FHUndoMessageState();
}

class _FHUndoMessageState extends State<FHUndoMessage> {
  /// it can still be pressed while the message goes away, and undoing twice is refused
  bool _pressed = false;

  @override
  Widget build(BuildContext context) => Row(
        children: [
          Expanded(child: Text(widget.message)),
          FHTestId('undo',
              child: TextButton(
                style: TextButton.styleFrom(foregroundColor: Theme.of(context).colorScheme.inversePrimary),
                onPressed: () {
                  if (_pressed) return;
                  _pressed = true;
                  ScaffoldMessenger.maybeOf(context)?.hideCurrentSnackBar();
                  widget.onUndo();
                },
                child: Text(AppLocalizations.of(context)!.undo),
              )),
        ],
      );
}

/// Shows [content] at the foot of the page. What can be undone replaces the messages before it at once: waiting its turn
/// behind them, it would leave the undo of something older under what was just done.
void showMessage(ScaffoldMessengerState messenger, Widget content) {
  if (content is! FHUndoMessage) {
    messenger.showSnackBar(SnackBar(content: content));
    return;
  }
  messenger.clearSnackBars();
  messenger.showSnackBar(SnackBar(content: content, duration: FHUndoMessage.shownFor));
}
