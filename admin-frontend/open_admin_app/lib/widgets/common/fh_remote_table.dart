import 'dart:math' as math;

import 'package:logging/logging.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';

final _log = Logger('remote-table');

/// The rows the server returned, and how many it has in all.
class RemoteTablePage<T> {
  final int totalRows;
  final List<T> rows;

  RemoteTablePage(this.totalRows, this.rows);
}

/// What a [FHRemoteTable] shows: which page, in which order, and the rows the server returned for them. Extend it with
/// how to ask the server for the rows and how to draw one. It loads only while a table is showing it.
abstract class RemoteTableSource<T> extends ChangeNotifier {
  int _firstRowIndex = 0;
  int _rowsPerPage;
  int _sortColumnIndex;
  bool _sortAscending = true;
  bool _loading = true;
  Object? _error;
  RemoteTablePage<T> _page = RemoteTablePage(0, []);

  // the latest request: the answer to an earlier one is out of date
  int _request = 0;

  RemoteTableSource({this._rowsPerPage = 10, this._sortColumnIndex = 0});

  int get firstRowIndex => _firstRowIndex;
  int get rowsPerPage => _rowsPerPage;
  int get sortColumnIndex => _sortColumnIndex;
  bool get sortAscending => _sortAscending;
  bool get loading => _loading;
  Object? get error => _error;
  int get totalRows => _page.totalRows;
  List<T> get rows => _page.rows;

  /// Asks the server for the [rowsPerPage] rows from [firstRowIndex], sorted by [sortColumnIndex].
  Future<RemoteTablePage<T>> fetchPage();

  /// Draws [item], which is at [index] on the page.
  DataRow buildRow(int index, T item);

  /// Loads again from the first page, such as after a row was deleted or the search changed.
  void reload() => showPageFrom(0);

  void showPageFrom(int firstRowIndex) {
    _firstRowIndex = firstRowIndex;
    _load();
  }

  /// Changes the page size, staying on the page that has the row now at the top.
  void showRowsPerPage(int rowsPerPage) {
    _rowsPerPage = rowsPerPage;
    showPageFrom(_firstRowIndex ~/ rowsPerPage * rowsPerPage);
  }

  /// A [DataColumn.onSort].
  void sort(int columnIndex, bool ascending) {
    _sortColumnIndex = columnIndex;
    _sortAscending = ascending;
    _load();
  }

  Future<void> _load() async {
    // no table is showing this: it loads when one does
    if (!hasListeners) return;

    final request = ++_request;
    _loading = true;
    _error = null;
    notifyListeners();

    RemoteTablePage<T>? page;
    Object? error;
    try {
      page = await fetchPage();
    } catch (e, s) {
      // in the message too: the app prints that and the stack trace, not the error
      _log.severe('Failed to load the rows of a table: $e', e, s);
      error = e;
    }

    if (request != _request || !hasListeners) return;

    // rows have gone since, and this page with them: show what is now the last page
    if (page != null && _firstRowIndex > 0 && _firstRowIndex >= page.totalRows) {
      return showPageFrom(
          math.max(page.totalRows - 1, 0) ~/ _rowsPerPage * _rowsPerPage);
    }

    _page = page ?? RemoteTablePage(0, []);
    _error = error;
    _loading = false;
    notifyListeners();
  }
}

/// A table of rows that come from the server, a page at a time.
class FHRemoteTable extends StatefulWidget {
  final RemoteTableSource source;
  final List<DataColumn> columns;

  /// The page sizes to choose from.
  final List<int> availableRowsPerPage;

  /// For rows with more than a line in them.
  final double? rowHeight;

  /// Shown under the headings when there are no rows.
  final Widget? whenEmpty;

  const FHRemoteTable(
      {super.key,
      required this.source,
      required this.columns,
      required this.availableRowsPerPage,
      this.rowHeight,
      this.whenEmpty});

  @override
  State<FHRemoteTable> createState() => _FHRemoteTableState();
}

class _FHRemoteTableState extends State<FHRemoteTable> {
  final _scroller = ScrollController();

  @override
  void initState() {
    super.initState();
    _show(widget.source);
  }

  @override
  void didUpdateWidget(FHRemoteTable oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.source != widget.source) {
      oldWidget.source.removeListener(_changed);
      _show(widget.source);
    }
  }

  @override
  void dispose() {
    widget.source.removeListener(_changed);
    _scroller.dispose();
    super.dispose();
  }

  void _show(RemoteTableSource source) {
    source.addListener(_changed);
    source.reload();
  }

  void _changed() => setState(() {});

  @override
  Widget build(BuildContext context) {
    final source = widget.source;
    if (source.loading) {
      return const Padding(
        padding: EdgeInsets.all(20),
        child: Center(child: CircularProgressIndicator()),
      );
    }
    if (source.error != null) {
      return FHLoadingError(
          error: source.error,
          onRetry: () => source.showPageFrom(source.firstRowIndex));
    }

    // the server can return more than the page asked for (webhooks: never fewer than 20)
    final rows = source.rows.take(source.rowsPerPage);

    return Scrollbar(
      controller: _scroller,
      // it shows only when the table is wider than the page: without it, nothing says that there are more columns
      thumbVisibility: true,
      child: Card(
        semanticContainer: false,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            // inside the card, which is narrower than the page: the table fills it, and no more
            LayoutBuilder(
              builder: (context, constraints) => SingleChildScrollView(
                controller: _scroller,
                scrollDirection: Axis.horizontal,
                child: ConstrainedBox(
                  constraints: BoxConstraints(minWidth: constraints.maxWidth),
                  child: DataTable(
                    columns: widget.columns,
                    columnSpacing: FHSpace.large,
                    sortColumnIndex: source.sortColumnIndex,
                    sortAscending: source.sortAscending,
                    // the card is the table's background and border
                    decoration: const BoxDecoration(),
                    // the rows can be tapped, not selected
                    showCheckboxColumn: false,
                    showBottomBorder: true,
                    dataRowMinHeight: widget.rowHeight,
                    dataRowMaxHeight: widget.rowHeight,
                    rows: [
                      for (final (index, item) in rows.indexed)
                        source.buildRow(index, item)
                    ],
                  ),
                ),
              ),
            ),
            if (rows.isEmpty) ?widget.whenEmpty,
            Align(
              alignment: Alignment.centerRight,
              // the pager scrolls as well, and nearly always fits: the scrollbar must not take its size for the table's,
              // or it doesn't show until the table is scrolled
              child: NotificationListener<Notification>(
                onNotification: (n) => n is ScrollMetricsNotification || n is ScrollNotification,
                child: _Pager(source, widget.availableRowsPerPage),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// The page size, which rows are shown, and the buttons that change page.
class _Pager extends StatelessWidget {
  final RemoteTableSource source;
  final List<int> availableRowsPerPage;

  const _Pager(this.source, this.availableRowsPerPage);

  @override
  Widget build(BuildContext context) {
    final localizations = MaterialLocalizations.of(context);
    final textStyle = Theme.of(context).textTheme.bodySmall!;
    final first = source.firstRowIndex;
    final size = source.rowsPerPage;
    final total = source.totalRows;
    final hasPrevious = first > 0;
    final hasNext = first + size < total;

    Widget button(IconData icon, String tooltip, bool enabled, int goTo) =>
        IconButton(
          icon: Icon(icon),
          padding: EdgeInsets.zero,
          tooltip: tooltip,
          onPressed: enabled ? () => source.showPageFrom(goTo) : null,
        );

    return DefaultTextStyle(
      style: textStyle,
      child: IconTheme.merge(
        data: const IconThemeData(opacity: 0.54),
        child: SizedBox(
          height: 56.0,
          child: SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            child: Row(
              children: [
                const SizedBox(width: 14.0),
                Text(localizations.rowsPerPageTitle),
                ConstrainedBox(
                  constraints: const BoxConstraints(minWidth: 64.0),
                  child: Align(
                    alignment: AlignmentDirectional.centerEnd,
                    child: FHDropdownButton<int>(
                      bordered: false,
                      items: [
                        for (final rows in availableRowsPerPage)
                          DropdownMenuItem(value: rows, child: Text('$rows'))
                      ],
                      value: size,
                      onChanged: (rows) {
                        if (rows != null && rows != size) {
                          source.showRowsPerPage(rows);
                        }
                      },
                    ),
                  ),
                ),
                const SizedBox(width: 32.0),
                Text(localizations.pageRowsInfoTitle(
                    math.min(first + 1, total), math.min(first + size, total), total, false)),
                const SizedBox(width: 32.0),
                button(Icons.skip_previous, localizations.firstPageTooltip,
                    hasPrevious, 0),
                button(Icons.chevron_left, localizations.previousPageTooltip,
                    hasPrevious, math.max(first - size, 0)),
                const SizedBox(width: 24.0),
                button(Icons.chevron_right, localizations.nextPageTooltip,
                    hasNext, first + size),
                button(Icons.skip_next, localizations.lastPageTooltip, hasNext,
                    (total - 1) ~/ size * size),
                const SizedBox(width: 14.0),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
