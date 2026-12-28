import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

/// Rows in a box, with a line between each. A long list shows its first few until all of it is asked for, so that what
/// is under it isn't pushed out of sight.
class FHBoxedList extends StatefulWidget {
  /// how many are shown at first
  static const first = 5;

  final List<Widget> rows;

  /// of the box and the lines, if not the usual one
  final Color? colour;

  const FHBoxedList({super.key, required this.rows, this.colour});

  @override
  State<FHBoxedList> createState() => _FHBoxedListState();
}

class _FHBoxedListState extends State<FHBoxedList> {
  bool _all = false;

  @override
  Widget build(BuildContext context) {
    final rows = widget.rows;
    final colour =
        widget.colour ?? Theme.of(context).colorScheme.outlineVariant;
    final short = !_all && rows.length > FHBoxedList.first;
    final shown = [
      ...rows.take(short ? FHBoxedList.first : rows.length),
      if (short)
        TextButton(
          style: TextButton.styleFrom(
            foregroundColor: widget.colour,
            alignment: AlignmentDirectional.centerStart,
            shape: const RoundedRectangleBorder(),
          ),
          onPressed: () => setState(() => _all = true),
          child: Text(AppLocalizations.of(context)!.showAllCount(rows.length)),
        ),
    ];
    return Material(
      type: MaterialType.transparency,
      child: Container(
        width: double.infinity,
        foregroundDecoration: BoxDecoration(
          border: Border.all(color: colour),
          borderRadius: FHRadius.small,
        ),
        child: ClipRRect(
          borderRadius: FHRadius.small,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (final (i, row) in shown.indexed) ...[
                if (i > 0) Divider(height: 1.0, color: colour),
                row,
              ],
            ],
          ),
        ),
      ),
    );
  }
}
