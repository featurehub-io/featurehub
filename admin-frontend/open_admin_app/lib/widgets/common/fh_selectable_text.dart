import 'package:material_ui/material_ui.dart';

/// [SelectableText] that screen readers and browser automation can read. On the web, Flutter mirrors a
/// SelectableText as a read-only text field with no name, so the text a person sees (a page title, an environment's
/// name in a permissions table) is not in the accessibility tree at all. This names it with its text and hides the
/// empty text field; the text can still be selected with the mouse.
class FHSelectableText extends StatelessWidget {
  final String? data;
  final TextSpan? textSpan;
  final TextStyle? style;

  const FHSelectableText(String this.data, {super.key, this.style})
      : textSpan = null;

  const FHSelectableText.rich(TextSpan this.textSpan, {super.key, this.style})
      : data = null;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      label: data ?? textSpan!.toPlainText(),
      container: true,
      child: ExcludeSemantics(
        child: textSpan == null
            ? SelectableText(data!, style: style)
            : SelectableText.rich(textSpan!, style: style),
      ),
    );
  }
}
