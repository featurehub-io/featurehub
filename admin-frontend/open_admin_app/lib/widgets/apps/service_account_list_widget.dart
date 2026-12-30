import 'dart:math';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_error.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_inline_confirm.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_shape_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/common/fh_undo_message.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:openapi_dart_common/openapi.dart';

import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/portfolio/feature_filter_bloc.dart';
import 'manage_service_accounts_bloc.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

/// Above this many, there is a field to find one.
const _findAbove = 10;

/// A card for each service account: what it can reach, and what can be done to it.
class ServiceAccountsListWidget extends StatefulWidget {
  const ServiceAccountsListWidget({super.key});

  @override
  State<ServiceAccountsListWidget> createState() => _ServiceAccountsListState();
}

class _ServiceAccountsListState extends State<ServiceAccountsListWidget> {
  final _find = TextEditingController();

  /// the one that is being asked about: only one at a time
  String? _askingId;
  _Asking _asking = _Asking.reset;

  @override
  void dispose() {
    _find.dispose();
    super.dispose();
  }

  void _ask(String id, _Asking what) => setState(() {
        final close = _askingId == id && _asking == what;
        _askingId = close ? null : id;
        _asking = what;
      });

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<ManageServiceAccountsBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    return StreamBuilder<List<ServiceAccount>>(
        stream: bloc.serviceAccountsList,
        builder: (context, snapshot) {
          if (snapshot.hasError) return const FHLoadingError();
          final all = snapshot.data;
          if (all == null) return const FHLoadingIndicator();
          final find = all.length > _findAbove ? _find.text.trim().toLowerCase() : '';
          final shown = all
              .where((sa) => [sa.name, sa.description ?? ''].any((text) => text.toLowerCase().contains(find)))
              .toList();
          return StreamBuilder<ReleasedPortfolio?>(
              stream: bloc.mrClient.streamValley.currentPortfolioStream,
              builder: (context, portfolio) => StreamBuilder<Portfolio>(
                  stream: bloc.applicationsList,
                  builder: (context, applications) => Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          if (all.length > _findAbove)
                            Padding(
                              padding: const EdgeInsets.all(FHSpace.small),
                              child: ConstrainedBox(
                                constraints: const BoxConstraints(maxWidth: 360.0),
                                child: FHTestId('sa-find',
                                    child: TextField(
                                      controller: _find,
                                      decoration: InputDecoration(
                                          labelText: l10n.accessFindServiceAccount,
                                          prefixIcon: const Icon(Icons.search)),
                                      onChanged: (_) => setState(() {}),
                                    )),
                              ),
                            ),
                          if (shown.isEmpty && find.isNotEmpty)
                            Padding(
                                padding: const EdgeInsets.all(FHSpace.medium),
                                child: Text(l10n.saNoneFound(_find.text.trim()))),
                          for (final sa in shown)
                            _ServiceAccountCard(
                              key: ValueKey(sa.id),
                              serviceAccount: sa,
                              // just after switching portfolio they are still those of the one before
                              applications: applications.data?.id == bloc.portfolioId
                                  ? applications.data?.applications
                                  : null,
                              canChange: portfolio.data?.currentPortfolioOrSuperAdmin ?? false,
                              asking: _askingId == sa.id ? _asking : null,
                              onAsk: (what) => _ask(sa.id, what),
                              // another may be being asked about by now
                              onDone: () {
                                if (_askingId == sa.id) setState(() => _askingId = null);
                              },
                              bloc: bloc,
                            ),
                        ],
                      )));
        });
  }
}

enum _Asking { reset, delete }

class _ServiceAccountCard extends StatefulWidget {
  final ServiceAccount serviceAccount;

  /// null until they have been read
  final List<Application>? applications;
  final bool canChange;
  final _Asking? asking;
  final void Function(_Asking what) onAsk;
  final VoidCallback onDone;
  final ManageServiceAccountsBloc bloc;

  const _ServiceAccountCard({
    super.key,
    required this.serviceAccount,
    required this.applications,
    required this.canChange,
    required this.asking,
    required this.onAsk,
    required this.onDone,
    required this.bloc,
  });

  @override
  State<_ServiceAccountCard> createState() => _ServiceAccountCardState();
}

class _ServiceAccountCardState extends State<_ServiceAccountCard> {
  bool _busy = false;

  ServiceAccount get _account => widget.serviceAccount;

  List<Environment> _reached(Application application) {
    final ids = {
      for (final p in _account.permissions)
        if (p.permissions.isNotEmpty) p.environmentId
    };
    return application.environments.where((e) => ids.contains(e.id)).toList();
  }

  Future<void> _do(Future<void> Function() action) async {
    setState(() => _busy = true);
    try {
      await action();
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _reset(ResetApiKeyType type) async {
    final l10n = AppLocalizations.of(context)!;
    final client = widget.bloc.mrClient;
    // on failing, the question is still there to be tried again
    if (!await widget.bloc.resetApiKey(_account.id, type)) {
      client.addSnackbar(Text(l10n.unableToResetApiKey));
      return;
    }
    if (mounted) widget.onDone();
    client.addSnackbar(FHActionMessage(
      type == ResetApiKeyType.clientEvalOnly ? l10n.saNewClientKeys(_account.name) : l10n.saNewServerKeys(_account.name),
      testId: 'sa-see-keys',
      label: l10n.saSeeKeys,
      onPressed: () => ManagementRepositoryClientBloc.router.navigateTo('/api-keys'),
    ));
  }

  Future<void> _delete() async {
    final l10n = AppLocalizations.of(context)!;
    final client = widget.bloc.mrClient;
    try {
      if (!await widget.bloc.deleteServiceAccount(_account.id)) {
        client.customError(messageTitle: l10n.saDeleteError(_account.name));
        return;
      }
    } catch (e, s) {
      await client.dialogError(e, s, messageTitle: l10n.saDeleteError(_account.name));
      return;
    }
    if (mounted) widget.onDone();
    client.addSnackbar(Text(l10n.saDeleted(_account.name)));
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final applications = widget.applications;
    return Card(
      margin: const EdgeInsets.all(FHSpace.small),
      child: Padding(
        padding: const EdgeInsets.all(FHSpace.medium),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          SizedBox(
            width: double.infinity,
            child: Wrap(
              spacing: FHSpace.medium,
              runSpacing: FHSpace.small,
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Row(mainAxisSize: MainAxisSize.min, children: [
                  FHShapeAvatar(_account.name, machine: true, size: 48.0),
                  const SizedBox(width: FHSpace.medium),
                  Flexible(
                    child: SelectionArea(
                      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                        Text(_account.name, style: theme.textTheme.titleMedium),
                        if (_account.description?.isNotEmpty == true)
                          Text(_account.description!, style: theme.textTheme.bodySmall),
                      ]),
                    ),
                  ),
                ]),
                if (widget.canChange) _actions(l10n),
              ],
            ),
          ),
          if (applications != null && applications.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(top: FHSpace.medium),
              child: _tiles(applications),
            ),
          if (widget.canChange) _question(l10n),
        ]),
      ),
    );
  }

  Widget _actions(AppLocalizations l10n) => Wrap(crossAxisAlignment: WrapCrossAlignment.center, children: [
        FHTestId('sa-reset-${_account.name}',
            child: FilledButton.tonalIcon(
              icon: const Icon(Icons.restart_alt),
              label: Text(l10n.saResetKeys),
              onPressed: _busy ? null : () => widget.onAsk(_Asking.reset),
            )),
        const SizedBox(width: FHSpace.small),
        FHTestId('sa-edit-${_account.name}',
            child: FHIconButton(
                tooltip: l10n.editNamed(_account.name),
                icon: const Icon(Icons.edit),
                onPressed: () => widget.bloc.mrClient
                    .addOverlay((BuildContext context) => updateServiceAccountDialog(widget.bloc, _account)))),
        FHTestId('sa-delete-${_account.name}',
            child: FHIconButton(
                tooltip: l10n.deleteNamed(_account.name),
                icon: const Icon(Icons.delete),
                onPressed: () {
                  if (!_busy) widget.onAsk(_Asking.delete);
                })),
      ]);

  Widget _tiles(List<Application> applications) => LayoutBuilder(builder: (context, box) {
        final columns = max(1, min(applications.length, box.maxWidth ~/ 300.0));
        final width = (box.maxWidth - FHSpace.small * (columns - 1)) / columns;
        return Wrap(spacing: FHSpace.small, runSpacing: FHSpace.small, children: [
          for (final application in applications)
            SizedBox(
                width: width,
                child: _ApplicationTile(
                    serviceAccount: _account, application: application, environments: _reached(application))),
        ]);
      });

  Widget _question(AppLocalizations l10n) {
    final reached = [
      for (final application in widget.applications ?? const <Application>[])
        if (_reached(application) case final environments when environments.isNotEmpty)
          l10n.saReaches(application.name, environments.map((e) => e.name).join(', '))
    ];
    // the applications may not have been read, which isn't the same as it reaching nothing
    final affects = widget.applications == null
        ? null
        : reached.isEmpty
            ? l10n.saAffectsNothing
            : l10n.saAffects(reached.join('; '));
    final delete = widget.asking == _Asking.delete;
    return FHInlineConfirm(
      open: widget.asking != null,
      title: delete ? l10n.saDeleteQuestion : l10n.saResetQuestion,
      detail: affects,
      busy: _busy,
      actions: delete
          ? [FHConfirmAction(testId: 'sa-confirm-delete', label: l10n.saDeleteForGood, onPressed: () => _do(_delete))]
          : [
              FHConfirmAction(
                  testId: 'sa-confirm-reset-client',
                  label: l10n.saResetClientKeys,
                  onPressed: () => _do(() => _reset(ResetApiKeyType.clientEvalOnly))),
              FHConfirmAction(
                  testId: 'sa-confirm-reset-server',
                  label: l10n.saResetServerKeys,
                  onPressed: () => _do(() => _reset(ResetApiKeyType.serverEvalOnly))),
            ],
      keep: delete ? l10n.saKeepIt : l10n.saKeepKeys,
      onKeep: widget.onDone,
    );
  }
}

/// The environments of an application that a service account reaches. Pressing it goes to where that is changed.
class _ApplicationTile extends StatelessWidget {
  final ServiceAccount serviceAccount;
  final Application application;
  final List<Environment> environments;

  const _ApplicationTile({required this.serviceAccount, required this.application, required this.environments});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    return FHTestId('sa-application-${serviceAccount.name}-${application.name}',
        child: Material(
          color: theme.colorScheme.surface,
          borderRadius: FHRadius.medium,
          clipBehavior: Clip.antiAlias,
          child: InkWell(
            onTap: () {
              BlocProvider.of<ManagementRepositoryClientBloc>(context).currentAid = application.id;
              ManagementRepositoryClientBloc.router.navigateTo('/app-settings', params: {
                'service-account': [serviceAccount.id],
                'tab': ['service-accounts']
              });
            },
            child: Padding(
              padding: const EdgeInsets.all(FHSpace.medium),
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                Row(children: [
                  Expanded(child: Text(application.name, style: theme.textTheme.titleSmall)),
                  Icon(Icons.chevron_right, color: theme.colorScheme.primary),
                ]),
                const SizedBox(height: FHSpace.small),
                if (environments.isEmpty)
                  Text(l10n.saNoAccessYet, style: theme.textTheme.bodyMedium)
                else
                  Wrap(spacing: FHSpace.medium, runSpacing: FHSpace.small, children: [
                    for (final e in environments) EnvironmentName(name: e.name, policy: e.policy),
                  ]),
              ]),
            ),
          ),
        ));
  }
}

Widget updateServiceAccountDialog(
    ManageServiceAccountsBloc bloc, ServiceAccount? serviceAccount) {
  return BlocProvider<FeatureFilterBloc>.builder(
      creator: (c, b) => FeatureFilterBloc(bloc.mrClient),
      builder: (c, b) {
        if (serviceAccount == null) {
          return ServiceAccountUpdateDialogWidget(bloc: bloc);
        }

        return FutureBuilder<ServiceAccount>(
            future: bloc.loadFreshServiceAccount(serviceAccount.id),
            builder: (context, asyncSnapshot) {
              if (asyncSnapshot.hasError) {
                return FHErrorWidget(
                    error:
                        FHError(AppLocalizations.of(context)!.errorNotFound));
              }

              if (asyncSnapshot.hasData) {
                return ServiceAccountUpdateDialogWidget(
                    bloc: bloc, serviceAccount: asyncSnapshot.data);
              }

              return FHLoadingIndicator();
            });
      });
}

class ServiceAccountUpdateDialogWidget extends StatefulWidget {
  final ServiceAccount? serviceAccount;
  final ManageServiceAccountsBloc bloc;

  const ServiceAccountUpdateDialogWidget({
    super.key,
    required this.bloc,
    this.serviceAccount,
  });

  @override
  State<StatefulWidget> createState() {
    return _ServiceAccountUpdateDialogWidgetState();
  }
}

class _ServiceAccountUpdateDialogWidgetState
    extends State<ServiceAccountUpdateDialogWidget>
    with SubmitsOnce {
  final GlobalKey<FormState> _formKey = GlobalKey<FormState>();
  final TextEditingController _name = TextEditingController();
  final TextEditingController _description = TextEditingController();
  bool isUpdate = false;
  final List<SearchFeatureFilterItem> _selectedFilters = [];
  late FeatureFilterBloc _filterBloc;

  @override
  void initState() {
    super.initState();
    _filterBloc = BlocProvider.of<FeatureFilterBloc>(context);
    if (widget.serviceAccount != null) {
      _name.text = widget.serviceAccount!.name;
      _description.text = widget.serviceAccount!.description ?? '';
      isUpdate = true;

      // Initialize filters
      if (widget.serviceAccount!.featureFilters != null &&
          widget.serviceAccount!.featureFilters!.isNotEmpty) {
        _filterBloc.filterResultStream.take(1).listen((result) {
          if (result != null) {
            setState(() {
              _selectedFilters.addAll(result.filters.where((f) =>
                  widget.serviceAccount!.featureFilters!.contains(f.id)));
              _updateMatching();
            });
          }
        });
      }
    }
  }

  void _updateMatching() {
    _filterBloc.findMatchingResults(
      _selectedFilters.map((f) => f.id).toList(),
      MatchTypeEnum.applications,
    );
  }

  Future<void> _save(AppLocalizations l10n) => submitOnce(() async {
        if (_formKey.currentState!.validate()) {
          try {
            final filterIds =
                _selectedFilters.map((f) => f.id).toList();
            if (isUpdate) {
              await widget.bloc.updateServiceAccount(
                  widget.serviceAccount!, _name.text, _description.text,
                  featureFilterIds: filterIds);
              // only this dialog: it may have been closed, and another opened, while it saved
              if (mounted) widget.bloc.mrClient.removeOverlay();
              widget.bloc.mrClient
                  .addSnackbar(Text(l10n.saUpdated(_name.text)));
            } else {
              await widget.bloc.createServiceAccount(
                  _name.text, _description.text,
                  featureFilterIds: filterIds);
              // only this dialog: it may have been closed, and another opened, while it saved
              if (mounted) widget.bloc.mrClient.removeOverlay();
              widget.bloc.mrClient
                  .addSnackbar(Text(l10n.saCreated(_name.text)));
            }
          } catch (e, s) {
            if (e is ApiException && e.code == 409 && context.mounted) {
              widget.bloc.mrClient.customError(
                  messageTitle: l10n.saAlreadyExists(_name.text));
            } else {
              await widget.bloc.mrClient.dialogError(e, s);
            }
          }
        }
      });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Form(
      key: _formKey,
      child: FHAlertDialog(
        title: Text(widget.serviceAccount == null
            ? l10n.createNewServiceAccount
            : l10n.editServiceAccount),
        content: SizedBox(
          width: 500,
          child: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                TextFormField(
                    controller: _name,
                    onEditingComplete: () => _save(l10n),
                    autofocus: true,
                    decoration: InputDecoration(labelText: l10n.saNameLabel),
                    validator: ((v) {
                      if (v == null || v.isEmpty) {
                        return l10n.saNameRequired;
                      }
                      if (v.length < 4) {
                        return l10n.saNameTooShort;
                      }
                      return null;
                    })),
                const SizedBox(height: FHSpace.medium),
                TextFormField(
                    controller: _description,
                    onEditingComplete: () => _save(l10n),
                    decoration:
                        InputDecoration(labelText: l10n.saDescriptionLabel),
                    validator: ((v) {
                      if (v == null || v.isEmpty) {
                        return l10n.saDescriptionRequired;
                      }
                      if (v.length < 4) {
                        return l10n.saDescriptionTooShort;
                      }
                      return null;
                    })),
                const SizedBox(height: 24),
                _filtersChips(l10n),
                const SizedBox(height: 16),
                _buildMatchingPreview(l10n),
              ],
            ),
          ),
        ),
        actions: <Widget>[
          FHFlatButtonTransparent(
            title: l10n.cancel,
            keepCase: true,
            onPressed: () {
              widget.bloc.mrClient.removeOverlay();
            },
          ),
          FHFlatButton(
              title: isUpdate ? l10n.update : l10n.create,
              onPressed: () => _save(l10n))
        ],
      ),
    );
  }

  Widget _filtersChips(AppLocalizations l10n) {
    return StreamBuilder<SearchFeatureFilterResult?>(
      stream: _filterBloc.filterResultStream,
      builder: (context, snapshot) {
        if (!snapshot.hasData) return const SizedBox.shrink();

        final allFilters = snapshot.data!.filters;

        if (allFilters.isEmpty) {
          return Text(
            l10n.noFeatureFiltersFound,
            style: Theme.of(context)
                .textTheme
                .bodySmall!
                .copyWith(color: Theme.of(context).disabledColor),
          );
        }

        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(l10n.selectFiltersToApply,
                style: Theme.of(context).textTheme.bodySmall),
            const SizedBox(height: 8),
            Wrap(
              spacing: 8,
              runSpacing: 4,
              children: allFilters.map((filter) {
                final isSelected =
                    _selectedFilters.any((s) => s.id == filter.id);
                return FilterChip(
                  label: Text(filter.name),
                  selected: isSelected,
                  selectedColor: Theme.of(context).colorScheme.primaryContainer,
                  checkmarkColor:
                      Theme.of(context).colorScheme.onPrimaryContainer,
                  labelStyle: TextStyle(
                    color: isSelected
                        ? Theme.of(context).colorScheme.onPrimaryContainer
                        : Theme.of(context).colorScheme.onSurface,
                  ),
                  onSelected: (selected) {
                    setState(() {
                      if (selected) {
                        _selectedFilters.add(filter);
                      } else {
                        _selectedFilters.removeWhere((s) => s.id == filter.id);
                      }
                      _updateMatching();
                    });
                  },
                );
              }).toList(),
            ),
          ],
        );
      },
    );
  }

  Widget _buildMatchingPreview(AppLocalizations l10n) {
    return StreamBuilder<MatchingFilterResults?>(
      stream: _filterBloc.matchingResultsStream,
      builder: (context, snapshot) {
        if (!snapshot.hasData || snapshot.data!.matchingResults.isEmpty) {
          return const SizedBox.shrink();
        }

        final res = snapshot.data!;
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(l10n.matchingFeatures,
                style: Theme.of(context).textTheme.bodySmall),
            Wrap(
              spacing: 8,
              children: res.matchingResults
                  .map((m) => Chip(label: Text(m.name)))
                  .toList(),
            ),
            const SizedBox(height: 8),
          ],
        );
      },
    );
  }
}
