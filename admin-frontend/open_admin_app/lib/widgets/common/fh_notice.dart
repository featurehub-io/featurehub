import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

/// What a [FHNotice] is about, which gives it its colour and icon.
enum FHNoticeKind { info, success, warning, error }

/// A message in a box of the colour it is about. One with a [title] has an icon as well, so that its colour isn't all
/// that says what kind it is, and is read out when it appears.
class FHNotice extends StatelessWidget {
  final FHNoticeKind kind;
  final String? title;
  final Widget? child;

  const FHNotice({
    super.key,
    this.kind = FHNoticeKind.warning,
    this.title,
    this.child,
  });

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final colours = FHColors.of(context);
    final (container, text, icon) = switch (kind) {
      FHNoticeKind.info => (
        scheme.surfaceContainerHighest,
        scheme.onSurface,
        Icons.info_outline,
      ),
      FHNoticeKind.success => (
        colours.successContainer,
        colours.onSuccessContainer,
        Icons.check_circle,
      ),
      FHNoticeKind.warning => (
        colours.warningContainer,
        colours.onWarningContainer,
        Icons.warning,
      ),
      FHNoticeKind.error => (
        scheme.errorContainer,
        scheme.onErrorContainer,
        Icons.warning,
      ),
    };
    final title = this.title;
    final content = title == null
        ? child
        : Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            spacing: 12.0,
            children: [
              Icon(icon, size: 20.0),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: FHSpace.extraSmall,
                  children: [
                    Text(
                      title,
                      style: const TextStyle(fontWeight: FontWeight.bold),
                    ),
                    ?child,
                  ],
                ),
              ),
            ],
          );
    final box = Container(
      width: double.infinity,
      padding: const EdgeInsets.all(12.0),
      decoration: BoxDecoration(
        color: container,
        borderRadius: FHRadius.small,
      ),
      child: DefaultTextStyle.merge(
        style: TextStyle(color: text),
        child: IconTheme.merge(
          data: IconThemeData(color: text),
          child: content ?? const SizedBox(),
        ),
      ),
    );
    return title == null
        ? box
        : Semantics(container: true, liveRegion: true, child: box);
  }
}
