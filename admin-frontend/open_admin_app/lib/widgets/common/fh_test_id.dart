import 'package:flutter/widgets.dart';

/// Gives [child] a stable id for browser automation (Playwright, AI agents) to find it by. On web, with accessibility
/// turned on (see configure_web.dart), it is the `flt-semantics-identifier` attribute of the element mirroring
/// [child]. Ids name what the control is in FeatureHub's terms, not where it sits, so a layout change keeps them:
/// `setup-step-service-account-permission`, `sa-permission-production-READ`.
///
/// Put it around one control (a button, checkbox, dropdown), not around a group of them: they would be merged into
/// one element.
///
/// [value] adds a state the element's accessible name then carries, for state that is otherwise only shown as
/// colour or an icon (a setup step being complete, say).
class FHTestId extends StatelessWidget {
  final String id;
  final String? value;
  final Widget child;

  const FHTestId(this.id, {super.key, this.value, required this.child});

  @override
  Widget build(BuildContext context) {
    // merged, the id, the value and the control (its role, label, state and actions) are one semantics node, so one
    // DOM element: a test finds the button or checkbox itself by the id, not an element wrapped around it
    //
    // keyed by the value, a change of state is a new node: Flutter web does not put the id on an element that changes
    // role (a disabled step, only text, becoming a button)
    return MergeSemantics(
        key: ValueKey('$id/$value'),
        child: Semantics(identifier: id, value: value, child: child));
  }
}
