import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';

typedef CopyToClipboardTextProvider = Future<String?> Function();

class FHCopyToClipboardFlatButton extends StatelessWidget {
  final String? text;
  final String? caption;
  final Text? captionText;
  final String? tooltip;
  final CopyToClipboardTextProvider? textProvider;

  const FHCopyToClipboardFlatButton(
      {super.key,
      this.text,
      this.textProvider,
      this.caption,
      this.captionText,
      this.tooltip})
      : assert(caption != null || captionText != null),
        assert(text != null || textProvider != null);

  @override
  Widget build(BuildContext context) {
    Widget fb = TextButton(
      onPressed: () async {
        final clipboardText = text ?? (await textProvider!());
        if (clipboardText != null) {
          await Clipboard.setData(ClipboardData(text: clipboardText));
        }
      },
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const Padding(
            padding: EdgeInsets.only(right: 8.0),
            child: Icon(
              Icons.content_copy,
              size: 15.0,
            ),
          ),
          // a long caption goes onto a second line where the button is as wide as it can be
          Flexible(child: captionText ?? Text(caption!, style: Theme.of(context).textTheme.titleSmall!)),
        ],
      ),
    );

    if (tooltip != null) {
      fb = Tooltip(
        message: tooltip!,
        child: fb,
      );
    }

    return fb;
  }
}

class FHCopyToClipboard extends StatelessWidget {
  const FHCopyToClipboard({
    super.key,
    required this.tooltipMessage,
    required this.copyString,
    this.tooltipExtra,
  });

  final String tooltipMessage;
  final String copyString;

  /// shown in the tooltip under [tooltipMessage]
  final Widget? tooltipExtra;

  @override
  Widget build(BuildContext context) {
    final button = FHIconButton(
      icon: const Icon(Icons.content_copy),
      tooltip: tooltipExtra == null ? tooltipMessage : null,
      onPressed: () async {
        await Clipboard.setData(ClipboardData(text: copyString));
      },
    );

    if (tooltipExtra == null) {
      return button;
    }

    // a WidgetSpan's plain text is only a placeholder character, so the tooltip's own semantics would lose the
    // message: the button carries it for screen readers instead, merged into the button's own node so that it
    // can't be folded into a surrounding one
    return Tooltip(
      excludeFromSemantics: true,
      richMessage: WidgetSpan(
          child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: [
            Text(tooltipMessage,
                style: TextStyle(
                    color: Theme.of(context).colorScheme.onInverseSurface)),
            tooltipExtra!
          ])),
      child: MergeSemantics(
          child: Semantics(tooltip: tooltipMessage, child: button)),
    );
  }
}
