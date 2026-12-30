import 'package:flutter/gestures.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

/// Draws a ring round whatever has the keyboard's focus, over all of [child], so that someone using a keyboard always
/// sees where they are. Material shows focus only by a slightly different background (about 1.2:1), and a ring in the
/// theme would reach its buttons but not its menu items, list rows or an InkWell of our own.
///
/// The ring is `onSurface` with an edge of `surface` on both sides, so one of the two stands out (3:1 or better)
/// whatever it is drawn over. As a browser does (`:focus-visible`), it is only shown to someone using the keyboard: a
/// click hides it, and the next key shows it again. A text field has no ring, as it has a border and a cursor of its
/// own. The ring stays inside the window and whatever it scrolls in, so something partly scrolled out of sight has a
/// ring round the part that shows.
class FocusRing extends StatefulWidget {
  final ColorScheme colours;
  final Widget child;

  const FocusRing({super.key, required this.colours, required this.child});

  @override
  State<FocusRing> createState() => _FocusRingState();
}

class _FocusRingState extends State<FocusRing> {
  final _ring = ValueNotifier<RRect?>(null);
  bool _usingKeyboard = true;
  bool _followed = false;

  @override
  void initState() {
    super.initState();
    FocusManager.instance.addListener(_look);
    HardwareKeyboard.instance.addHandler(_onKey);
    GestureBinding.instance.pointerRouter.addGlobalRoute(_onPointer);
  }

  @override
  void dispose() {
    FocusManager.instance.removeListener(_look);
    HardwareKeyboard.instance.removeHandler(_onKey);
    GestureBinding.instance.pointerRouter.removeGlobalRoute(_onPointer);
    _ring.dispose();
    super.dispose();
  }

  bool _onKey(KeyEvent event) {
    if (event is KeyDownEvent && !_usingKeyboard) {
      _usingKeyboard = true;
      _look();
    }
    return false; // the key is still for whatever has the focus
  }

  void _onPointer(PointerEvent event) {
    if (event is PointerDownEvent && _usingKeyboard) {
      _usingKeyboard = false;
      _look();
    }
  }

  /// Places the ring once the next frame is laid out.
  void _look() {
    _follow();
    WidgetsBinding.instance.scheduleFrame();
  }

  /// Places the ring after each frame for as long as it is shown, as what it is round can scroll, move or go. This asks
  /// for no frames of its own, so it costs nothing while the page is still.
  void _follow() {
    if (_followed) return;
    _followed = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _followed = false;
      if (!mounted) return;
      _ring.value = _place();
      if (_usingKeyboard) _follow();
    });
  }

  RRect? _place() {
    final node = FocusManager.instance.primaryFocus;
    final context = node?.context;
    if (!_usingKeyboard ||
        node == null ||
        // a page or dialog as a whole, or something that only listens for keys
        node is FocusScopeNode ||
        node.skipTraversal ||
        context == null ||
        !context.mounted ||
        context.widget is EditableText ||
        context.findAncestorWidgetOfExactType<EditableText>() != null) {
      return null;
    }
    final box = context.findRenderObject();
    final here = this.context.findRenderObject();
    if (box is! RenderBox || !box.attached || !box.hasSize || box.size.isEmpty || here is! RenderBox) return null;

    final place = MatrixUtils.transformRect(box.getTransformTo(here), Offset.zero & box.size);
    // what can be seen of the window through everything it scrolls in
    var shown = Offset.zero & here.size;
    for (RenderObject? parent = box.parent; parent != null && parent != here; parent = parent.parent) {
      if (parent is RenderAbstractViewport && parent is RenderBox) {
        final view = parent as RenderBox;
        shown = shown.intersect(MatrixUtils.transformRect(view.getTransformTo(here), Offset.zero & view.size));
      }
    }
    // nothing is drawn round what has been scrolled out of sight
    if (!shown.overlaps(place)) return null;
    final ring = place.inflate(_FocusRingPainter.gap).intersect(shown.deflate(_FocusRingPainter.width / 2));
    // a sliver too thin to go round
    if (ring.isEmpty) return null;
    return FHRadius.small.toRRect(ring);
  }

  @override
  Widget build(BuildContext context) => Stack(
        textDirection: TextDirection.ltr,
        fit: StackFit.expand,
        children: [
          widget.child,
          IgnorePointer(
            child: RepaintBoundary(
              child: CustomPaint(painter: _FocusRingPainter(_ring, widget.colours)),
            ),
          ),
        ],
      );
}

class _FocusRingPainter extends CustomPainter {
  static const gap = 1.0;

  /// both edges included
  static const width = 4.0;

  final ValueNotifier<RRect?> ring;
  final ColorScheme colours;

  _FocusRingPainter(this.ring, this.colours) : super(repaint: ring);

  @override
  void paint(Canvas canvas, Size size) {
    final place = ring.value;
    if (place == null) return;
    final line = Paint()..style = PaintingStyle.stroke;
    canvas.drawRRect(place, line..color = colours.surface..strokeWidth = width);
    canvas.drawRRect(place, line..color = colours.onSurface..strokeWidth = width / 2);
  }

  @override
  bool shouldRepaint(_FocusRingPainter old) => old.colours != colours || old.ring != ring;
}
