import 'package:material_ui/material_ui.dart';

/// A table whose first column and header stay in sight while the rest scrolls under them. Rows are as high as their
/// highest cell.
class PinnedTable extends StatefulWidget {
  /// the header's cells, the first over the pinned column
  final List<Widget> header;

  /// each as long as [header]
  final List<List<Widget>> rows;
  final double pinnedWidth;

  /// the least width of the other columns: they share what more there is
  final double columnWidth;
  final double maxColumnWidth;
  final double maxHeight;
  final double headerHeight;

  /// of a row, whatever is in it: the pinned cell has to fit
  final double minRowHeight;
  final Color borderColor;

  /// which rows these are: other ones are shown from the first
  final Object? rowsId;

  const PinnedTable({
    super.key,
    required this.header,
    required this.rows,
    required this.pinnedWidth,
    required this.columnWidth,
    required this.maxColumnWidth,
    required this.maxHeight,
    required this.headerHeight,
    required this.minRowHeight,
    required this.borderColor,
    this.rowsId,
  });

  @override
  State<PinnedTable> createState() => _PinnedTableState();
}

class _PinnedTableState extends State<PinnedTable> {
  final _across = ScrollController();
  final _down = ScrollController();

  // changes when how far across it can be scrolled does. That can move the table without the controller saying so
  final _acrossChanged = ValueNotifier(0);
  late final _shift = Listenable.merge([_across, _acrossChanged]);

  @override
  void didUpdateWidget(PinnedTable oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.rowsId != widget.rowsId) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted && _down.hasClients) _down.jumpTo(0);
      });
    }
  }

  @override
  void dispose() {
    _across.dispose();
    _down.dispose();
    _acrossChanged.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(
      builder: (context, constraints) {
        final columns = widget.header.length - 1;
        final left = constraints.maxWidth - widget.pinnedWidth;
        final columnWidth = columns == 0
            ? 0.0
            : (left / columns).clamp(widget.columnWidth, widget.maxColumnWidth);
        final width = widget.pinnedWidth + columnWidth * columns;

        // one scroll view inside the other, with both bars drawn around the pair so that they are always in sight
        return Scrollbar(
          controller: _across,
          thumbVisibility: true,
          notificationPredicate: (n) => n.metrics.axis == Axis.horizontal,
          child: Scrollbar(
            controller: _down,
            thumbVisibility: true,
            notificationPredicate: (n) => n.metrics.axis == Axis.vertical,
            child: ScrollConfiguration(
              behavior: ScrollConfiguration.of(context)
                  .copyWith(scrollbars: false),
              child: NotificationListener<ScrollMetricsNotification>(
                onNotification: (n) {
                  if (n.metrics.axis == Axis.horizontal) _acrossChanged.value++;
                  return false;
                },
                child: ConstrainedBox(
                  constraints: BoxConstraints(maxHeight: widget.maxHeight),
                  child: SingleChildScrollView(
                    controller: _across,
                    scrollDirection: Axis.horizontal,
                    physics: const ClampingScrollPhysics(),
                    child: SizedBox(
                      width: width,
                      child: Column(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          SizedBox(
                            height: widget.headerHeight,
                            child: _row(widget.header, columnWidth),
                          ),
                          Flexible(
                            child: SingleChildScrollView(
                              controller: _down,
                              physics: const ClampingScrollPhysics(),
                              child: Column(
                                children: [
                                  for (final row in widget.rows)
                                    RepaintBoundary(
                                      child: ConstrainedBox(
                                        constraints: BoxConstraints(
                                          minHeight: widget.minRowHeight,
                                        ),
                                        child: IntrinsicHeight(
                                          child: _row(row, columnWidth),
                                        ),
                                      ),
                                    ),
                                  // so that the bar along the bottom doesn't
                                  // cover the last row
                                  if (width > constraints.maxWidth)
                                    const SizedBox(height: 14),
                                ],
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ),
        );
      },
    );
  }

  Widget _row(List<Widget> cells, double columnWidth) {
    final side = BorderSide(color: widget.borderColor);
    Widget cell(Widget child) => DecoratedBox(
      position: DecorationPosition.foreground,
      decoration: BoxDecoration(
        border: Border(right: side, bottom: side),
      ),
      child: child,
    );

    // laid out from the right, so that the pinned cell is the last child: that paints it over those that scroll under
    // it, while it still counts towards how high the row is
    return Row(
      textDirection: TextDirection.rtl,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (final child in cells.skip(1).toList().reversed)
          SizedBox(width: columnWidth, child: cell(child)),
        // moved as far as the table was scrolled, so that it doesn't seem to
        AnimatedBuilder(
          animation: _shift,
          builder: (context, child) => Transform.translate(
            offset: Offset(
              _across.hasClients && _across.position.hasPixels
                  ? _across.offset
                  : 0,
              0,
            ),
            child: child,
          ),
          child: SizedBox(width: widget.pinnedWidth, child: cell(cells.first)),
        ),
      ],
    );
  }
}
