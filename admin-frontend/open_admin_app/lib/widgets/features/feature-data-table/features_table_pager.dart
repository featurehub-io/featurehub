import 'dart:math';

import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';

/// Moves between the pages of the features table, and chooses how many rows a page has.
class FeaturesTablePager extends StatelessWidget {
  static const rowsPerPageChoices = [5, 10, 15, 20];
  static const _numbersShown = 5;

  /// counted from 0
  final int page;
  final int pageCount;
  final int rowsPerPage;
  final ValueChanged<int> onPage;
  final ValueChanged<int> onRowsPerPage;

  const FeaturesTablePager({
    super.key,
    required this.page,
    required this.pageCount,
    required this.rowsPerPage,
    required this.onPage,
    required this.onRowsPerPage,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = MaterialLocalizations.of(context);
    final palette = FeaturesPalette.of(context);
    final last = pageCount - 1;
    final firstNumber = max(
      0,
      min(page - _numbersShown ~/ 2, pageCount - _numbersShown),
    );

    Widget arrow(IconData icon, String tooltip, int to, bool enabled) =>
        IconButton(
          tooltip: tooltip,
          icon: Icon(icon, size: 20),
          visualDensity: VisualDensity.compact,
          onPressed: enabled ? () => onPage(to) : null,
        );

    return Wrap(
      spacing: 16,
      runSpacing: 8,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(
              l10n.rowsPerPageTitle,
              style: Theme.of(context).textTheme.bodySmall?.copyWith(color: palette.muted),
            ),
            const SizedBox(width: 8),
            FHDropdownButton<int>(
              bordered: false,
              value: rowsPerPage,
              items: [
                // one remembered from when others were offered still shows
                for (final rows in {
                  ...rowsPerPageChoices,
                  rowsPerPage,
                }.toList()..sort())
                  DropdownMenuItem(value: rows, child: Text('$rows')),
              ],
              onChanged: (rows) {
                if (rows != null && rows != rowsPerPage) onRowsPerPage(rows);
              },
            ),
          ],
        ),
        Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            arrow(Icons.first_page, l10n.firstPageTooltip, 0, page > 0),
            arrow(
              Icons.keyboard_arrow_left,
              l10n.previousPageTooltip,
              page - 1,
              page > 0,
            ),
            for (
              var i = firstNumber;
              i < min(firstNumber + _numbersShown, pageCount);
              i++
            )
              _PageNumber(
                number: i + 1,
                current: i == page,
                onTap: () => onPage(i),
              ),
            arrow(
              Icons.keyboard_arrow_right,
              l10n.nextPageTooltip,
              page + 1,
              page < last,
            ),
            arrow(Icons.last_page, l10n.lastPageTooltip, last, page < last),
          ],
        ),
      ],
    );
  }
}

class _PageNumber extends StatelessWidget {
  final int number;
  final bool current;
  final VoidCallback onTap;

  const _PageNumber({
    required this.number,
    required this.current,
    required this.onTap,
  });

  @override
  Widget build(BuildContext context) {
    final palette = FeaturesPalette.of(context);
    return Semantics(
      button: true,
      selected: current,
      child: Material(
        color: current ? palette.accent : Colors.transparent,
        borderRadius: FHRadius.small,
        child: InkWell(
          borderRadius: FHRadius.small,
          onTap: current ? null : onTap,
          child: Container(
            constraints: const BoxConstraints(minWidth: 34, minHeight: 34),
            padding: const EdgeInsets.symmetric(horizontal: 6),
            alignment: Alignment.center,
            child: Text(
              '$number',
              style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                fontWeight: current ? FontWeight.bold : null,
                color: current ? palette.onAccent : null,
              ),
            ),
          ),
        ),
      ),
    );
  }
}
