import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// Above this many groups, there is a field to find one.
const _findAbove = 12;

/// The groups of each of [portfolios], under its name, to pick from.
class GroupPicker extends StatefulWidget {
  final List<Portfolio> portfolios;

  /// the ids of the groups that are picked
  final Set<String> picked;

  /// called with a group that is to be picked, or no longer picked. Null while it can't be changed
  final void Function(Group group, bool picked)? onPicked;

  const GroupPicker({super.key, required this.portfolios, this.picked = const {}, required this.onPicked});

  @override
  State<GroupPicker> createState() => _GroupPickerState();
}

class _GroupPickerState extends State<GroupPicker> {
  String _find = '';

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final canFind = widget.portfolios.fold(0, (sum, p) => sum + p.groups.length) > _findAbove;
    final find = canFind ? _find.trim().toLowerCase() : '';
    final shown = [
      for (final portfolio in widget.portfolios)
        (
          portfolio,
          portfolio.name.toLowerCase().contains(find)
              ? portfolio.groups
              : portfolio.groups.where((g) => g.name.toLowerCase().contains(find)).toList()
        )
    ].where((p) => p.$2.isNotEmpty);
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      if (canFind)
        Padding(
          padding: const EdgeInsets.only(bottom: FHSpace.small),
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 360.0),
            child: FHTestId('group-picker-find',
                child: TextField(
                  decoration: InputDecoration(labelText: l10n.peopleFindGroup, prefixIcon: const Icon(Icons.search)),
                  onChanged: (text) => setState(() => _find = text),
                )),
          ),
        ),
      if (shown.isEmpty)
        Padding(
            padding: const EdgeInsets.symmetric(vertical: FHSpace.small),
            child: Text(find.isEmpty ? l10n.peopleNoGroupsToPick : l10n.peopleNoGroupFound(_find.trim()))),
      for (final (portfolio, groups) in shown) ...[
        Padding(
          padding: const EdgeInsets.only(top: FHSpace.small, bottom: FHSpace.extraSmall),
          child: Text(portfolio.name, style: theme.textTheme.labelLarge),
        ),
        Wrap(spacing: FHSpace.small, runSpacing: FHSpace.small, children: [
          for (final group in groups)
            FHTestId('group-picker-${portfolio.name}-${group.name}',
                child: FilterChip(
                  label: Text(group.name),
                  selected: widget.picked.contains(group.id),
                  onSelected: widget.onPicked == null ? null : (picked) => widget.onPicked!(group, picked),
                )),
        ]),
      ],
    ]);
  }
}
