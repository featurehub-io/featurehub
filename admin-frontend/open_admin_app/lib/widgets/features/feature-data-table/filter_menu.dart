import 'dart:math';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';

const _gap = 6.0;
const _edge = 12.0;

/// A button that opens a panel of choices below it. The panel stays open while things in it are ticked, and closes on
/// Escape, a click anywhere else, or the button.
class FilterMenu extends StatefulWidget {
  final String label;
  final IconData icon;

  /// whether something in the panel is narrowing what is shown
  final bool active;

  final double width;

  /// lines the panel up with the button's right edge instead of its left
  final bool alignEnd;

  /// what is in the panel, given what closes it
  final Widget Function(BuildContext context, VoidCallback close) builder;

  const FilterMenu({
    super.key,
    required this.label,
    required this.icon,
    required this.active,
    required this.width,
    required this.builder,
    this.alignEnd = false,
  });

  @override
  State<FilterMenu> createState() => _FilterMenuState();
}

class _FilterMenuState extends State<FilterMenu> {
  final _panel = OverlayPortalController();
  final _button = FocusNode();
  final _panelFocus = FocusScopeNode();

  @override
  void dispose() {
    _button.dispose();
    _panelFocus.dispose();
    super.dispose();
  }

  void _open() {
    setState(_panel.show);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted && _panel.isShowing) _panelFocus.requestFocus();
    });
  }

  void _close() {
    if (!_panel.isShowing) return;
    setState(_panel.hide);
    _button.requestFocus();
  }

  @override
  Widget build(BuildContext context) {
    final palette = FeaturesPalette.of(context);
    return OverlayPortal.overlayChildLayoutBuilder(
      controller: _panel,
      overlayChildBuilder: (context, info) {
        final button = MatrixUtils.transformRect(
          info.childPaintTransform,
          Offset.zero & info.childSize,
        );
        return Stack(
          children: [
            Positioned.fill(
              child: GestureDetector(
                behavior: HitTestBehavior.opaque,
                excludeFromSemantics: true,
                onTap: _close,
              ),
            ),
            Positioned.fill(
              child: CustomSingleChildLayout(
                delegate: _BelowButton(button, widget.width, widget.alignEnd),
                child: _panelCard(context, palette),
              ),
            ),
          ],
        );
      },
      child: Semantics(
        expanded: _panel.isShowing,
        child: OutlinedButton.icon(
          focusNode: _button,
          icon: Icon(widget.icon, size: 18),
          label: Text(widget.label),
          style: OutlinedButton.styleFrom(
            minimumSize: const Size(0, 40),
            padding: const EdgeInsets.symmetric(horizontal: 14),
            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
            shape: RoundedRectangleBorder(
              borderRadius: FHRadius.small,
            ),
            foregroundColor: widget.active
                ? palette.valueText
                : Theme.of(context).colorScheme.onSurface,
            backgroundColor: widget.active ? palette.valueBack : null,
            side: BorderSide(
              color: widget.active ? palette.valueText : palette.border,
            ),
          ),
          onPressed: _panel.isShowing ? _close : _open,
        ),
      ),
    );
  }

  Widget _panelCard(BuildContext context, FeaturesPalette palette) =>
      CallbackShortcuts(
        bindings: {const SingleActivator(LogicalKeyboardKey.escape): _close},
        child: FocusScope(
          node: _panelFocus,
          child: Semantics(
            container: true,
            explicitChildNodes: true,
            label: widget.label,
            child: Material(
              elevation: 8,
              color: palette.card,
              surfaceTintColor: Colors.transparent,
              shape: RoundedRectangleBorder(
                side: BorderSide(color: palette.border),
                borderRadius: FHRadius.medium,
              ),
              clipBehavior: Clip.antiAlias,
              child: SingleChildScrollView(
                padding: const EdgeInsets.all(16),
                child: widget.builder(context, _close),
              ),
            ),
          ),
        ),
      );
}

/// Puts the panel under the button, kept within the window.
class _BelowButton extends SingleChildLayoutDelegate {
  final Rect button;
  final double width;
  final bool alignEnd;

  _BelowButton(this.button, this.width, this.alignEnd);

  @override
  BoxConstraints getConstraintsForChild(BoxConstraints constraints) {
    final below = constraints.maxHeight - button.bottom - _gap - _edge;
    return BoxConstraints(
      minWidth: 0,
      maxWidth: max(0, min(width, constraints.maxWidth - 2 * _edge)),
      // with little room below, it covers the button rather than being too short to use
      maxHeight: max(0, min(max(below, 320), constraints.maxHeight - 2 * _edge)),
    ).tightenWidth();
  }

  @override
  Offset getPositionForChild(Size size, Size childSize) {
    double within(double start, double room, double length) =>
        max(_edge, min(start, room - _edge - length));
    return Offset(
      within(
        alignEnd ? button.right - childSize.width : button.left,
        size.width,
        childSize.width,
      ),
      within(button.bottom + _gap, size.height, childSize.height),
    );
  }

  @override
  bool shouldRelayout(_BelowButton old) =>
      button != old.button || width != old.width || alignEnd != old.alignEnd;
}

extension on BoxConstraints {
  BoxConstraints tightenWidth() => tighten(width: maxWidth);
}

/// One thing to tick in a [FilterMenu].
class FilterOption extends StatelessWidget {
  final String label;
  final bool selected;
  final ValueChanged<bool> onChanged;
  final Widget? trailing;

  const FilterOption({
    super.key,
    required this.label,
    required this.selected,
    required this.onChanged,
    this.trailing,
  });

  @override
  Widget build(BuildContext context) => CheckboxListTile(
    dense: true,
    visualDensity: VisualDensity.compact,
    contentPadding: EdgeInsets.zero,
    horizontalTitleGap: 4,
    controlAffinity: ListTileControlAffinity.leading,
    title: Text(label, style: Theme.of(context).textTheme.bodyMedium),
    secondary: trailing,
    value: selected,
    onChanged: (value) => onChanged(value == true),
  );
}

/// A titled part of a [FilterMenu].
class FilterSection extends StatelessWidget {
  final String title;
  final List<Widget> children;

  const FilterSection({super.key, required this.title, required this.children});

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    mainAxisSize: MainAxisSize.min,
    children: [
      Padding(
        padding: const EdgeInsets.only(bottom: 4),
        child: Text(
          title,
          style: Theme.of(
            context,
          ).textTheme.titleSmall?.copyWith(fontWeight: FontWeight.w600),
        ),
      ),
      ...children,
    ],
  );
}
