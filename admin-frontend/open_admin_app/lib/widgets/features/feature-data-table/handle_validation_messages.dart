import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_underline_button.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';

class NoEnvironmentMessage extends StatelessWidget {
  const NoEnvironmentMessage({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<PerApplicationFeaturesBloc>(context);

    return Padding(
      padding: const EdgeInsets.only(left: 12.0),
      child: Row(
        children: <Widget>[
          FHSelectableText(
            AppLocalizations.of(context)!.noEnvironmentsForApp,
            style: Theme.of(context).textTheme.bodySmall,
          ),
          StreamBuilder<ReleasedPortfolio?>(
            stream: bloc.mrClient.streamValley.currentPortfolioStream,
            builder: (context, snapshot) {
              if (snapshot.hasData &&
                  snapshot.data!.currentPortfolioOrSuperAdmin) {
                return Padding(
                  padding: const EdgeInsets.only(left: 8.0),
                  child: FHUnderlineButton(
                    title: AppLocalizations.of(context)!
                        .goToEnvironmentsSettings,
                    onPressed: () =>
                        ManagementRepositoryClientBloc.router.navigateTo(
                          '/app-settings',
                          params: {
                            'id': [bloc.applicationId!],
                            'tab': ['environments'],
                          },
                        ),
                  ),
                );
              } else {
                return Container();
              }
            },
          ),
        ],
      ),
    );
  }
}

class NoFeaturesMessage extends StatelessWidget {
  const NoFeaturesMessage({super.key});

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.only(top: 16.0),
      child: Column(
        children: <Widget>[
          FHSelectableText(
            AppLocalizations.of(context)!.noFeaturesForApp,
            style: Theme.of(context).textTheme.bodySmall,
          ),
        ],
      ),
    );
  }
}
