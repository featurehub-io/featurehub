import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/mr_client_aware.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

class ApplicationDropDown extends StatefulWidget {
  final List<Application> applications;
  final ManagementRepositoryAwareBloc bloc;

  /// whether another can be chosen now
  final bool enabled;

  const ApplicationDropDown(
      {super.key, required this.applications, required this.bloc, this.enabled = true});

  @override
  ApplicationDropDownState createState() => ApplicationDropDownState();
}

class ApplicationDropDownState extends State<ApplicationDropDown> {
  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Container(
        constraints: const BoxConstraints(maxWidth: 250),
        child: StreamBuilder<String?>(
            stream: widget.bloc.mrClient.streamValley.currentAppIdStream,
            builder: (context, snapshot) {
              return FHTestId('application-selector', child: FHDropdownButton(
                  isExpanded: true,
                  items: widget.applications.isNotEmpty
                      ? widget.applications.map((Application application) {
                          return DropdownMenuItem<String>(
                              value: application.id,
                              child: Text(
                                application.name,
                                style: Theme.of(context).textTheme.bodyMedium,
                                overflow: TextOverflow.ellipsis,
                              ));
                        }).toList()
                      : null,
                  hint: Text(l10n.selectApplication),
                  onChanged: !widget.enabled ? null : (String? value) {
                    if (value != null) {
                      setState(() {
                        widget.bloc.mrClient.setCurrentAid(value);
                      });
                    }
                  },
                  value: widget.applications
                      .firstWhereOrNull((a) => a.id == snapshot.data)
                      ?.id));
            }),
      );
  }
}
