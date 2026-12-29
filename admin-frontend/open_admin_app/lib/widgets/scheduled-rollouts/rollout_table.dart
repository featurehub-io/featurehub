import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

class RolloutPanel extends StatelessWidget {
  final Widget child;

  const RolloutPanel({super.key, required this.child});

  @override
  Widget build(BuildContext context) => Container(
    width: double.infinity,
    padding: const EdgeInsets.all(16.0),
    decoration: BoxDecoration(
      border: Border.all(color: Theme.of(context).colorScheme.outlineVariant),
      borderRadius: FHRadius.small,
    ),
    child: child,
  );
}

class RolloutCell extends StatelessWidget {
  final Widget child;

  const RolloutCell(this.child, {super.key});

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.symmetric(horizontal: 8.0, vertical: 12.0),
    child: child,
  );
}

/// A table about a scheduled rollout. It scrolls sideways where there isn't room for it.
class RolloutTable extends StatelessWidget {
  static const _narrowest = 900.0;

  final List<String> headings;

  /// how wide each column is beside the others
  final List<double> widths;
  final List<TableRow> rows;

  const RolloutTable({
    super.key,
    required this.headings,
    required this.widths,
    required this.rows,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return LayoutBuilder(
      builder: (context, constraints) => SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: SizedBox(
          width: constraints.maxWidth < _narrowest
              ? _narrowest
              : constraints.maxWidth,
          child: Table(
            columnWidths: {
              for (final (i, w) in widths.indexed) i: FlexColumnWidth(w),
            },
            border: TableBorder(
              horizontalInside: BorderSide(
                color: theme.colorScheme.outlineVariant,
              ),
            ),
            defaultVerticalAlignment: TableCellVerticalAlignment.middle,
            children: [
              TableRow(
                children: [
                  for (final h in headings)
                    RolloutCell(Text(h, style: theme.textTheme.bodySmall)),
                ],
              ),
              ...rows,
            ],
          ),
        ),
      ),
    );
  }
}
