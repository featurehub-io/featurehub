import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

class NotSetContainer extends StatelessWidget {
  const NotSetContainer({super.key});

  @override
  Widget build(BuildContext context) {
    return Align(
      alignment: Alignment.topCenter,
      child: Container(
          margin: const EdgeInsets.only(top: 8.0),
          padding: const EdgeInsets.symmetric(vertical: 6.0, horizontal: 12.0),
          decoration: BoxDecoration(
            borderRadius: FHRadius.large,
            border: Border.all(
              color: Theme.of(context).disabledColor,
              width: 1,
            ),
          ),
          child: Text(AppLocalizations.of(context)!.notSet)),
    );
  }
}
