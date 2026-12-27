import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/config/route_names.dart';
import 'package:open_admin_app/widgets/common/application_drop_down.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/link_to_applications_page.dart';
import 'package:open_admin_app/widgets/features/edit-feature/create_update_feature_dialog_widget.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/features_data_table.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/features_table_view.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';

class FeatureStatusRoute extends StatefulWidget {
  final bool createFeature;

  /// what the address asks the table to be narrowed to
  final FeaturesTableView view;

  /// the application [view] is of. Null if the address doesn't say, which is then whichever is shown
  final String? applicationId;

  const FeatureStatusRoute(
      {super.key,
      required this.createFeature,
      this.view = const FeaturesTableView(),
      this.applicationId});

  @override
  State<StatefulWidget> createState() => _FeatureStatusState();
}

class _FeatureStatusState extends State<FeatureStatusRoute> {
  late final PerApplicationFeaturesBloc _bloc;
  late final StreamSubscription<CollectedFeatureTableData?> _tables;

  // as this page last put it in the address, or found it there
  late Map<String, List<String>> _addressed;
  CollectedFeatureTableData? _table;

  static final _same = const DeepCollectionEquality().equals;

  static Map<String, List<String>> _addressOf(FeatureStatusRoute page) =>
      page.view.toParams(page.applicationId);

  @override
  void initState() {
    super.initState();
    _bloc = BlocProvider.of<PerApplicationFeaturesBloc>(context);
    _addressed = _addressOf(widget);
    _tables = _bloc.appFeatureValuesStream.listen(_tableShown);
  }

  // someone followed a link to the page they are on, such as the menu's
  @override
  void didUpdateWidget(FeatureStatusRoute oldWidget) {
    super.didUpdateWidget(oldWidget);
    final address = _addressOf(widget);
    if (_same(address, _addressOf(oldWidget)) || _same(address, _addressed)) {
      return;
    }
    _addressed = address;
    if (widget.applicationId == null ||
        widget.applicationId == _bloc.applicationId) {
      _bloc.showView(widget.view);
    } else {
      // it is of another application, so the address goes back to what is shown
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _tableShown(_table);
      });
    }
  }

  // keeps the address up to date with the filters, without filling the browser's history
  void _tableShown(CollectedFeatureTableData? table) {
    _table = table;
    if (table == null) return;
    final applicationId = table.applicationFeatureValues.applicationId;
    FeaturesTableView.shown(applicationId, table.view);
    final address = table.view.toParams(applicationId);
    if (!_same(address, _addressed)) {
      _addressed = address;
      _bloc.mrClient.swapRoutes(RouteChange(routeNameFeatureDashboard,
          params: address, replace: true));
    }
  }

  @override
  void dispose() {
    _tables.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final bloc = _bloc;
    FHAnalytics.sendScreenView("features-dashboard");

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Column(
            mainAxisAlignment: MainAxisAlignment.start,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              FHHeader(
                title: AppLocalizations.of(context)!.featuresConsole,
                children: [
                  FHExternalLinkWidget(
                    tooltipMessage: AppLocalizations.of(context)!.viewDocumentation,
                    link:
                        "https://docs.featurehub.io/featurehub/latest/features.html",
                    icon: const Icon(Icons.arrow_outward_outlined),
                    label: AppLocalizations.of(context)!.featuresDocumentation,
                  )
                ],
              ),
              StreamBuilder<List<Application>?>(
                  stream: bloc.applications,
                  builder: (context, snapshot) {
                    if (snapshot.hasData && snapshot.data!.isNotEmpty) {
                      return Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        mainAxisAlignment: MainAxisAlignment.center,
                        children: [
                          Padding(
                            padding: const EdgeInsets.symmetric(
                                vertical: 16.0, horizontal: 8.0),
                            child: Wrap(
                              crossAxisAlignment: WrapCrossAlignment.center,
                              spacing: 16.0,
                              runSpacing: 16.0,
                              children: [
                                ApplicationDropDown(
                                    applications: snapshot.data!, bloc: bloc),
                                CreateFeatureButton(bloc: bloc)
                              ],
                            ),
                          ),
                          const FHPageDivider(),
                          const SizedBox(height: 16.0),
                          FeaturesDataTable(bloc: bloc)
                        ],
                      );
                    }
                    if (snapshot.hasData && snapshot.data!.isEmpty) {
                      return StreamBuilder<ReleasedPortfolio?>(
                          stream:
                              bloc.mrClient.streamValley.currentPortfolioStream,
                          builder: (context, snapshot) {
                            if (snapshot.hasData &&
                                snapshot.data!.currentPortfolioOrSuperAdmin) {
                              return Row(
                                children: <Widget>[
                                  FHSelectableText(
                                      AppLocalizations.of(context)!.noApplicationsInPortfolio,
                                      style: Theme.of(context)
                                          .textTheme
                                          .bodySmall),
                                  const Padding(
                                    padding: EdgeInsets.only(left: 8.0),
                                    child: LinkToApplicationsPage(),
                                  ),
                                ],
                              );
                            } else {
                              return FHSelectableText(
                                  AppLocalizations.of(context)!.noApplicationsAccessMessage,
                                  style: Theme.of(context).textTheme.bodySmall);
                            }
                          });
                    }
                    return const SizedBox.shrink();
                  }),
            ]),
      ],
    );
  }
}

class CreateFeatureButton extends StatelessWidget {
  final PerApplicationFeaturesBloc bloc;

  const CreateFeatureButton({
    super.key,
    required this.bloc,
  });

  @override
  Widget build(BuildContext context) {
    return StreamBuilder<String?>(
        stream: bloc.mrClient.streamValley.currentAppIdStream,
        builder: (context, snapshot) {
          final canEdit = bloc.mrClient.personState
              .personCanCreateFeaturesForApplication(snapshot.data);
          return !canEdit
              ? const SizedBox.shrink()
              : FilledButton.icon(
                  // keepCase: true,
                  onPressed: () {
                    bloc.mrClient.addOverlay((BuildContext context) => createFeatureDialog(bloc, null)
                    );
                  },
                  icon: const Icon(Icons.add),
                  label: Text(AppLocalizations.of(context)!.createNewFeature));
        });
  }
}
