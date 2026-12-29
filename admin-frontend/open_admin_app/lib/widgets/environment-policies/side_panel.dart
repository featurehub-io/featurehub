import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// A list with the panel that edits what is picked in it beside it, or under it when there isn't the width. The two
/// scroll together.
class ListAndPanel extends StatelessWidget {
  final Widget list;

  /// null when nothing is being edited: the list then has all the width
  final Widget? panel;

  const ListAndPanel({super.key, required this.list, required this.panel});

  @override
  Widget build(BuildContext context) => LayoutBuilder(
        builder: (context, constraints) {
          final beside = panel != null && constraints.maxWidth >= FHWindow.expanded;
          // the same widgets whichever way it is laid out, so what is typed isn't lost when the window changes size
          return Flex(
            direction: beside ? Axis.horizontal : Axis.vertical,
            crossAxisAlignment: beside ? CrossAxisAlignment.start : CrossAxisAlignment.stretch,
            mainAxisSize: beside ? MainAxisSize.max : MainAxisSize.min,
            spacing: FHSpace.large,
            children: [
              Flexible(flex: beside ? 5 : 0, fit: beside ? FlexFit.tight : FlexFit.loose, child: list),
              if (panel != null)
                Flexible(flex: beside ? 4 : 0, fit: beside ? FlexFit.tight : FlexFit.loose, child: panel!),
            ],
          );
        },
      );
}

/// Scrolls to the panel with this key once it is drawn, if its top isn't on the screen. At once, not animated: while a
/// page is animated, a click on it does nothing.
void showPanel(GlobalKey panel) => WidgetsBinding.instance.addPostFrameCallback((_) {
      final context = panel.currentContext;
      if (context == null) return;
      final box = context.findRenderObject() as RenderBox;
      final top = box.localToGlobal(Offset.zero).dy;
      if (top < 0 || top > MediaQuery.sizeOf(context).height * 0.7) {
        Scrollable.ensureVisible(context);
      }
    });

/// Scrolls just far enough to show all of [child] when it first appears. At once, as [showPanel] does, so a click on it
/// isn't lost.
class ScrolledTo extends StatefulWidget {
  final Widget child;

  const ScrolledTo({super.key, required this.child});

  @override
  State<ScrolledTo> createState() => _ScrolledToState();
}

class _ScrolledToState extends State<ScrolledTo> {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || Scrollable.maybeOf(context) == null) return;
      Scrollable.ensureVisible(context, alignmentPolicy: ScrollPositionAlignmentPolicy.keepVisibleAtEnd);
    });
  }

  @override
  Widget build(BuildContext context) => widget.child;
}

class SidePanel extends StatelessWidget {
  final Widget child;

  const SidePanel({super.key, required this.child});

  @override
  Widget build(BuildContext context) => Card(
        margin: EdgeInsets.zero,
        child: Padding(padding: const EdgeInsets.all(20.0), child: child),
      );
}

/// Asks, within a panel, whether to delete what it shows.
class DeleteConfirmation extends StatelessWidget {
  final String title;
  final Widget? child;

  /// drawn as an error
  final bool strong;
  final String deleteLabel;
  final VoidCallback? onDelete;
  final VoidCallback onKeep;

  const DeleteConfirmation({
    super.key,
    required this.title,
    this.child,
    required this.strong,
    required this.deleteLabel,
    required this.onDelete,
    required this.onKeep,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final text = strong ? scheme.onErrorContainer : scheme.onSurface;
    return ScrolledTo(
        child: Semantics(
      liveRegion: true,
      container: true,
      explicitChildNodes: true,
      child: Container(
        padding: const EdgeInsets.all(14.0),
        decoration: BoxDecoration(
            color: strong ? scheme.errorContainer : scheme.surfaceContainerHighest, borderRadius: FHRadius.small),
        child: DefaultTextStyle.merge(
          style: TextStyle(color: text),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: 12.0,
            children: [
              Row(
                spacing: FHSpace.small,
                children: [
                  if (strong) Icon(Icons.warning_amber_outlined, color: text),
                  Expanded(child: Text(title, style: theme.textTheme.titleSmall?.copyWith(color: text))),
                ],
              ),
              ?child,
              SelectionContainer.disabled(
                child: Wrap(
                  spacing: FHSpace.small,
                  runSpacing: FHSpace.small,
                  children: [
                    FHTestId(
                      'confirm-delete',
                      child: FilledButton(
                        style: FilledButton.styleFrom(backgroundColor: scheme.error, foregroundColor: scheme.onError),
                        onPressed: onDelete,
                        child: Text(deleteLabel),
                      ),
                    ),
                    TextButton(
                      style: TextButton.styleFrom(foregroundColor: text),
                      onPressed: onKeep,
                      child: Text(l10n.envPolicyKeep),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    ));
  }
}

/// Shown in place of the portfolio's policies when they couldn't be read.
class PoliciesFailed extends StatelessWidget {
  final VoidCallback onRetry;

  const PoliciesFailed({super.key, required this.onRetry});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Padding(
      padding: const EdgeInsets.all(FHSpace.medium),
      child: Wrap(
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: FHSpace.medium,
        children: [
          Text(l10n.envPoliciesLoadFailed),
          SelectionContainer.disabled(
            child: FHTestId(
              'environment-policies-retry',
              child: TextButton(onPressed: onRetry, child: Text(l10n.retry)),
            ),
          ),
        ],
      ),
    );
  }
}
