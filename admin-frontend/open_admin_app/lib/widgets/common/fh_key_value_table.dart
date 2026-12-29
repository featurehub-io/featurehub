import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';

/// Names and values typed straight into a table, with something beside each, such as its buttons. A name that is
/// empty, or the same as another but for spaces around it, says so, and the form the table is in isn't valid while
/// there is one.
class FHKeyValueTable extends StatelessWidget {
  static const _leastWidth = 640.0;

  final String nameHeader;
  final String valueHeader;
  final String? trailingHeader;
  final List<FHKeyValueRow> rows;

  const FHKeyValueTable({
    super.key,
    required this.nameHeader,
    required this.valueHeader,
    this.trailingHeader,
    required this.rows,
  });

  String? _nameError(AppLocalizations l10n, FHKeyValueRow row) {
    if (row.name.trim().isEmpty) return l10n.tableNameRequired;
    return rows.any(
          (r) =>
              r.id != row.id &&
              (r.name.trim() == row.name.trim() ||
                  r.savedName.trim() == row.savedName.trim()),
        )
        ? l10n.tableNameRepeated
        : null;
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return FormField<void>(
      // the names themselves show what is wrong with them
      validator: (_) =>
          rows.map((r) => _nameError(l10n, r)).nonNulls.firstOrNull,
      builder: (_) => _table(context, l10n),
    );
  }

  Widget _table(BuildContext context, AppLocalizations l10n) {
    final theme = Theme.of(context);
    Widget padded(Widget child) => Padding(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
      child: child,
    );
    Widget header(String text) => Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 12),
      child: Text(text, style: const TextStyle(fontWeight: FontWeight.bold)),
    );

    return LayoutBuilder(
      builder: (context, constraints) => SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: SizedBox(
          width: constraints.maxWidth < _leastWidth
              ? _leastWidth
              : constraints.maxWidth,
          child: Table(
            columnWidths: const {
              0: FlexColumnWidth(),
              1: FlexColumnWidth(),
              2: IntrinsicColumnWidth(),
            },
            defaultVerticalAlignment: TableCellVerticalAlignment.middle,
            // these lines are the only border its fields have until one is typed in
            border: TableBorder.all(color: theme.colorScheme.outline),
            children: [
              TableRow(
                decoration: BoxDecoration(
                  color: theme.colorScheme.surfaceContainerHighest,
                ),
                children: [
                  header(nameHeader),
                  header(valueHeader),
                  header(trailingHeader ?? ''),
                ],
              ),
              for (final row in rows)
                TableRow(
                  key: ObjectKey(row.id),
                  children: [
                    padded(
                      FHTableTextField(
                        label: nameHeader,
                        text: row.name,
                        error: _nameError(l10n, row),
                        onChanged: row.onNameChanged,
                      ),
                    ),
                    padded(
                      FHTableTextField(
                        label: valueHeader,
                        text: row.value,
                        onChanged: row.onValueChanged,
                      ),
                    ),
                    padded(row.trailing),
                  ],
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class FHKeyValueRow {
  /// the same object for as long as it is the same row, whatever it is called
  final Object id;
  final String name;

  /// what it is saved as, which no other can be either
  final String savedName;
  final String value;

  /// null when it can't be changed
  final ValueChanged<String>? onNameChanged;
  final ValueChanged<String>? onValueChanged;
  final Widget trailing;

  const FHKeyValueRow({
    required this.id,
    required this.name,
    String? savedName,
    required this.value,
    required this.onNameChanged,
    required this.onValueChanged,
    required this.trailing,
  }) : savedName = savedName ?? name;
}

/// A text field that shows [text], also when something other than typing in it changes that.
class FHTableTextField extends StatefulWidget {
  final String label;
  final String text;
  final String? error;
  final ValueChanged<String>? onChanged;

  const FHTableTextField({
    super.key,
    required this.label,
    required this.text,
    this.error,
    required this.onChanged,
  });

  @override
  State<FHTableTextField> createState() => _FHTableTextFieldState();
}

class _FHTableTextFieldState extends State<FHTableTextField> {
  late final _controller = TextEditingController(text: widget.text);

  @override
  void didUpdateWidget(FHTableTextField oldWidget) {
    super.didUpdateWidget(oldWidget);
    // what was typed has already come back as the text, and setting it again would move the cursor
    if (_controller.text != widget.text) _controller.text = widget.text;
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Semantics(
    label: widget.label,
    child: TextField(
      controller: _controller,
      enabled: widget.onChanged != null,
      onChanged: widget.onChanged,
      style: Theme.of(context).textTheme.bodyMedium,
      decoration: InputDecoration(
        isDense: true,
        contentPadding: const EdgeInsets.all(8),
        border: InputBorder.none,
        focusedBorder: const OutlineInputBorder(),
        errorText: widget.error,
      ),
    ),
  );
}
