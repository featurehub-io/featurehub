import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';

class FHHeader extends StatelessWidget {
  final String title;
  final List<Widget> children;

  const FHHeader({
    super.key,
    required this.title,
    this.children = const [],
  });

  @override
  Widget build(BuildContext context) {
    var titleChildren = <Widget>[];

    titleChildren.add(
      Container(
        padding: const EdgeInsets.only(right: 24),
        child: FHSelectableText(title, style: Theme.of(context).textTheme.headlineSmall
            // .copyWith(color: Theme.of(context).primaryColor
            ),
      ),
    );

    titleChildren = List.from(titleChildren)..addAll(children);

    return FittedBox(
      child: Container(
        padding: const EdgeInsets.fromLTRB(10, 0, 25, 0),
        child: Row(
          children: titleChildren,
        ),
      ),
    );
  }
}


