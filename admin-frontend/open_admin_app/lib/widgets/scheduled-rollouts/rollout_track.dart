import 'dart:math';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

/// A slider that stops at each of [count] places, and says where it is in words.
///
/// It handles the arrow keys itself, as a [Slider] moves from where it was last drawn: of two keys pressed before the
/// first is drawn, one would be lost.
class RolloutSlider extends StatefulWidget {
  final String testId;
  final int index;
  final int count;
  final String Function(int) says;
  final ValueChanged<int>? onChanged;

  /// for the line that is ahead, unless its theme says
  final Color? inactiveColor;

  const RolloutSlider({
    super.key,
    required this.testId,
    required this.index,
    required this.count,
    required this.says,
    required this.onChanged,
    this.inactiveColor,
  });

  @override
  State<RolloutSlider> createState() => _RolloutSliderState();
}

class _RolloutSliderState extends State<RolloutSlider> {
  late final _focus = FocusNode(onKeyEvent: _onKey);

  /// the way each key goes that was pressed while the one before was still to be drawn
  final _waiting = <int>[];
  bool _drawing = false;

  @override
  void dispose() {
    _focus.dispose();
    super.dispose();
  }

  /// the way a key goes, or null if it isn't for this
  int? _wayOf(KeyEvent event) {
    bool pressed(LogicalKeyboardKey key) =>
        SingleActivator(key).accepts(event, HardwareKeyboard.instance);
    final right = Directionality.of(context) == TextDirection.ltr ? 1 : -1;
    if (pressed(LogicalKeyboardKey.arrowUp)) return 1;
    if (pressed(LogicalKeyboardKey.arrowDown)) return -1;
    if (pressed(LogicalKeyboardKey.arrowRight)) return right;
    if (pressed(LogicalKeyboardKey.arrowLeft)) return -right;
    return null;
  }

  KeyEventResult _onKey(FocusNode _, KeyEvent event) {
    final way = widget.onChanged == null ? null : _wayOf(event);
    if (way == null) return KeyEventResult.ignored;
    if (!_drawing) {
      _step(way);
    } else if (event is KeyDownEvent) {
      _waiting.add(way);
    }
    // one held down moves as fast as it can be drawn, so that it stops when it is let go
    return KeyEventResult.handled;
  }

  /// Moves one place on from what is drawn, and then once that is drawn, does what was pressed meanwhile.
  void _step(int way) {
    final to = widget.index + way;
    if (to >= 0 && to < widget.count) widget.onChanged?.call(to);
    _drawing = true;
    WidgetsBinding.instance
      ..addPostFrameCallback((_) {
        _drawing = false;
        if (mounted && _waiting.isNotEmpty) _step(_waiting.removeAt(0));
      })
      ..ensureVisualUpdate();
  }

  @override
  Widget build(BuildContext context) {
    final last = widget.count - 1;
    // the last slider can still ask about its own places once there are others, so it keeps the words that go with them
    final says = widget.says;
    // a Slider puts an empty layer over the whole of its overlay for its label, shown or not. With accessibility on,
    // that layer would be over every control on the page, so it gets an overlay of its own
    return SizedBox(
      height: 48.0,
      child: Overlay.wrap(
        child: FHTestId(
          widget.testId,
          child: Slider(
            focusNode: _focus,
            value: widget.index.toDouble(),
            max: max(last, 1).toDouble(),
            divisions: max(last, 1),
            // it is said in words beside it
            inactiveColor: widget.inactiveColor,
            showValueIndicator: ShowValueIndicator.never,
            // it also asks about the next position, which isn't there with nothing to scrub
            semanticFormatterCallback: (v) => says(min(v.round(), last)),
            onChanged: last == 0 || widget.onChanged == null
                ? null
                : (v) => widget.onChanged!(v.round()),
          ),
        ),
      ),
    );
  }
}

/// A place on a [RolloutTrack]: what it is, and what to say under it.
class RolloutStop {
  final String title;
  final String? at;
  final String? note;

  /// whether the handle can be put there
  final bool enabled;

  const RolloutStop(this.title, {this.at, this.note, this.enabled = true});
}

/// The points of a scheduled rollout along a line, evenly spaced however far apart they are in time, with where it is
/// now marked and a handle that snaps to them.
class RolloutTrack extends StatelessWidget {
  static const _labelWidth = 124.0;

  /// room for half of a label at each end
  static const _edge = _labelWidth / 2;

  /// half of the handle's overlay, which a slider keeps clear at each end
  static const _overlay = 24.0;
  static const _height = 112.0;

  final String testId;
  final List<RolloutStop> stops;

  /// where the handle is
  final int index;

  /// Where the scheduled rollout is, counted in stops. It can be part of the way to the next.
  final double now;
  final String nowLabel;

  /// Whether now moves between the stops. It is then a mark on the line with a label of its own, under theirs.
  final bool nowMoves;

  /// whether to mark what is between the handle and now as going to be undone
  final bool undoes;
  final String Function(int) says;
  final ValueChanged<int>? onChanged;

  const RolloutTrack({
    super.key,
    required this.testId,
    required this.stops,
    required this.index,
    required this.now,
    required this.nowLabel,
    required this.says,
    required this.onChanged,
    this.undoes = false,
    this.nowMoves = false,
  });

  /// The nearest stop to [to] that the handle can be put at: on past it the way it was going, or else back towards
  /// where it was.
  void _move(int to) {
    if (to == index) return;
    final way = to > index ? 1 : -1;
    var i = to;
    while (i >= 0 && i < stops.length && !stops[i].enabled) {
      i += way;
    }
    if (i < 0 || i == stops.length) {
      i = to;
      while (i != index && !stops[i].enabled) {
        i -= way;
      }
    }
    if (i != index) onChanged!(i);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colours = theme.colorScheme;
    final amber = FHColors.of(context).warning;
    final nowStop = now.round();
    return LayoutBuilder(
      builder: (context, constraints) {
        final length = constraints.maxWidth - 2 * (_edge + _overlay);
        double x(num stop) =>
            _edge + _overlay + length * stop / max(stops.length - 1, 1);

        // with no room for all of them, those that matter most
        final labelled = <int>[];
        for (final i in {
          index,
          nowStop,
          0,
          stops.length - 1,
          for (var i = 1; i < stops.length; i++) i,
        }) {
          if (labelled.every((l) => (x(l) - x(i)).abs() >= _labelWidth)) {
            labelled.add(i);
          }
        }
        final small = theme.textTheme.bodySmall!;
        Widget label(int i) {
          final stop = stops[i];
          final style = small.copyWith(
            color: i == index
                ? colours.primary
                : stop.enabled
                ? colours.onSurface
                : colours.onSurfaceVariant,
            fontWeight: i == index ? FontWeight.bold : null,
          );
          final here = !nowMoves && i == nowStop;
          Text line(String s, TextStyle style) => Text(
            s,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            textAlign: TextAlign.center,
            style: style,
          );
          return Positioned(
            left: x(i) - _labelWidth / 2,
            width: _labelWidth,
            top: 0,
            height: _height,
            // the handle says all of it
            child: ExcludeSemantics(
              child: Column(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Column(
                    children: [
                      line(stop.title, style),
                      line(stop.at ?? '', style),
                    ],
                  ),
                  here
                      ? line(
                          nowLabel,
                          small.copyWith(
                            color: amber,
                            fontWeight: FontWeight.bold,
                          ),
                        )
                      : line(stop.note ?? '', style),
                ],
              ),
            ),
          );
        }

        return SizedBox(
          height: nowMoves ? _height + 20.0 : _height,
          child: Stack(
            children: [
              for (final i in labelled) label(i),
              if (nowMoves)
                Positioned(
                  left: x(now) - _labelWidth / 2,
                  width: _labelWidth,
                  top: _height,
                  child: Text(
                    nowLabel,
                    maxLines: 1,
                    textAlign: TextAlign.center,
                    style: small.copyWith(
                      color: amber,
                      fontWeight: FontWeight.bold,
                    ),
                  ),
                ),
              Positioned.fill(
                child: CustomPaint(
                  painter: _TrackPainter(
                    xs: [for (var i = 0; i < stops.length; i++) x(i)],
                    enabled: [for (final s in stops) s.enabled],
                    nowX: x(now),
                    handleX: x(index),
                    nowMoves: nowMoves,
                    undoes: undoes && index < now,
                    done: colours.primary,
                    toCome: colours.outline,
                    surface: colours.surface,
                    amber: amber,
                  ),
                ),
              ),
              Positioned(
                left: _edge,
                right: _edge,
                top: 32.0,
                child: SliderTheme(
                  data: SliderTheme.of(context).copyWith(
                    // the line and its stops are drawn behind it
                    trackShape: const RectangularSliderTrackShape(),
                    activeTrackColor: Colors.transparent,
                    inactiveTrackColor: Colors.transparent,
                    disabledActiveTrackColor: Colors.transparent,
                    disabledInactiveTrackColor: Colors.transparent,
                    tickMarkShape: SliderTickMarkShape.noTickMark,
                    thumbShape: const RoundSliderThumbShape(
                      enabledThumbRadius: 12.0,
                      disabledThumbRadius: 12.0,
                    ),
                    overlayShape: const RoundSliderOverlayShape(
                      overlayRadius: _overlay,
                    ),
                  ),
                  child: RolloutSlider(
                    testId: testId,
                    index: index,
                    count: stops.length,
                    says: says,
                    onChanged: onChanged == null ? null : _move,
                  ),
                ),
              ),
            ],
          ),
        );
      },
    );
  }
}

class _TrackPainter extends CustomPainter {
  final List<double> xs;
  final List<bool> enabled;
  final double nowX;
  final double handleX;
  final bool nowMoves;
  final bool undoes;
  final Color done;
  final Color toCome;
  final Color surface;
  final Color amber;

  const _TrackPainter({
    required this.xs,
    required this.enabled,
    required this.nowX,
    required this.handleX,
    required this.nowMoves,
    required this.undoes,
    required this.done,
    required this.toCome,
    required this.surface,
    required this.amber,
  });

  @override
  void paint(Canvas canvas, Size size) {
    // the middle of the slider
    const y = 56.0;
    final line = Paint()..strokeWidth = 6.0;
    canvas.drawLine(Offset(xs.first, y), Offset(nowX, y), line..color = done);
    for (var x = nowX; x < xs.last; x += 14.0) {
      canvas.drawLine(
        Offset(x, y),
        Offset(min(x + 8.0, xs.last), y),
        line..color = toCome,
      );
    }
    if (undoes) {
      final undone = RRect.fromLTRBR(
        handleX,
        y - 9.0,
        nowX,
        y + 9.0,
        FHRadius.extraSmall.topLeft,
      );
      canvas.drawRRect(undone, Paint()..color = surface);
      canvas.save();
      canvas.clipRRect(undone);
      for (var x = handleX - 18.0; x < nowX; x += 10.0) {
        canvas.drawLine(
          Offset(x, y + 9.0),
          Offset(x + 18.0, y - 9.0),
          Paint()
            ..color = amber.withValues(alpha: 0.5)
            ..strokeWidth = 3.0,
        );
      }
      canvas.restore();
      canvas.drawRRect(
        undone,
        Paint()
          ..color = amber
          ..style = PaintingStyle.stroke,
      );
    }
    for (final (i, x) in xs.indexed) {
      final at = Offset(x, y);
      canvas.drawCircle(at, 7.0, Paint()..color = surface);
      canvas.drawCircle(
        at,
        6.0,
        Paint()
          ..color = enabled[i] && x <= nowX ? done : toCome
          ..style = PaintingStyle.stroke
          ..strokeWidth = 2.0,
      );
    }
    if (nowMoves) {
      canvas.drawRRect(
        RRect.fromRectAndRadius(
          Rect.fromCenter(center: Offset(nowX, y), width: 4.0, height: 36.0),
          FHRadius.full.topLeft,
        ),
        Paint()..color = amber,
      );
      return;
    }
    canvas.drawCircle(Offset(nowX, y), 10.0, Paint()..color = surface);
    canvas.drawCircle(Offset(nowX, y), 8.0, Paint()..color = amber);
  }

  @override
  bool shouldRepaint(_TrackPainter old) =>
      old.nowX != nowX ||
      old.handleX != handleX ||
      old.undoes != undoes ||
      old.xs.length != xs.length ||
      old.xs.last != xs.last ||
      old.done != done ||
      old.amber != amber ||
      old.enabled.indexed.any((e) => e.$2 != enabled[e.$1]);
}
