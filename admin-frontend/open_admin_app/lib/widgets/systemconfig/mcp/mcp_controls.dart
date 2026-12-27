import 'package:material_ui/material_ui.dart';

/// The Admin app has Roboto in regular and bold only: the medium weight of titleMedium, titleSmall and labelMedium is
/// drawn as regular, so the headings on this page have to ask for bold to stand out from what is under them.
TextStyle? mcpBold(TextStyle? style) => style?.copyWith(fontWeight: FontWeight.bold);

/// A dropdown with a border around it, as the text fields beside it have.
class McpOutlinedDropdown extends StatelessWidget {
  /// a DropdownButton
  final Widget child;

  const McpOutlinedDropdown({super.key, required this.child});

  @override
  Widget build(BuildContext context) => DecoratedBox(
        decoration: BoxDecoration(
            border: Border.all(color: Theme.of(context).colorScheme.outline), borderRadius: BorderRadius.circular(4.0)),
        child: Padding(
            padding: const EdgeInsets.only(left: 12.0, right: 8.0), child: DropdownButtonHideUnderline(child: child)),
      );
}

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
        title: Text(title, style: mcpBold(theme.textTheme.bodyMedium)?.copyWith(color: primary)),
        expandedAlignment: Alignment.centerLeft,
        expandedCrossAxisAlignment: CrossAxisAlignment.start,
        // lined up with the title
        childrenPadding: EdgeInsets.fromLTRB(indent + 28.0, 4.0, indent, 12.0),
        children: children,
      ),
    );
  }
}
