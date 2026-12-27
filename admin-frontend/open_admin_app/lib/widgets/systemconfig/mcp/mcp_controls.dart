import 'package:material_ui/material_ui.dart';

/// More of a section, which opens under [title]: coloured as a link is, with its arrow in front, so it is clear that
/// it opens.
class McpDisclosure extends StatelessWidget {
  final String title;
  final bool initiallyExpanded;

  /// the space on either side of the title and of what it opens
  final double indent;
  final List<Widget> children;

  const McpDisclosure(
      {super.key, required this.title, required this.children, this.initiallyExpanded = false, this.indent = 0.0});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final primary = theme.colorScheme.primary;
    return ListTileTheme.merge(
      horizontalTitleGap: 4.0,
      minLeadingWidth: 24.0,
      child: ExpansionTile(
        shape: const Border(),
        collapsedShape: const Border(),
        controlAffinity: ListTileControlAffinity.leading,
        iconColor: primary,
        collapsedIconColor: primary,
        tilePadding: EdgeInsets.symmetric(horizontal: indent),
        initiallyExpanded: initiallyExpanded,
        title: Text(title, style: theme.textTheme.labelLarge?.copyWith(color: primary)),
        expandedAlignment: Alignment.centerLeft,
        expandedCrossAxisAlignment: CrossAxisAlignment.start,
        // lined up with the title
        childrenPadding: EdgeInsets.fromLTRB(indent + 28.0, 4.0, indent, 12.0),
        children: children,
      ),
    );
  }
}
