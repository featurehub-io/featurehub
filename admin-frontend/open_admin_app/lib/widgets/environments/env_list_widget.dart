import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_delete_thing.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_info_card.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-labels/environment_label_meaning.dart';

class EnvListWidget extends StatefulWidget {
  const EnvListWidget({super.key});

  @override
  EnvListState createState() => EnvListState();
}

class EnvListState extends State<EnvListWidget> {
  List<Environment>? _environments;

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<ManageAppBloc>(context);

    return StreamBuilder<List<Environment>>(
        stream: bloc.environmentsStream,
        builder: (context, snapshot) {
          if (!snapshot.hasData || snapshot.data == null) {
            return Container();
          }
          //_environments = snapshot.data!.reversed.toList();
          _environments = _sortEnvironments(snapshot.data!);

          return SizedBox(
            //height:(snapshot.data!.length*50).toDouble(),
            height: 500.0,
            child: ReorderableListView(
                onReorderItem: (int oldIndex, int newIndex) {
                  _reorderEnvironments(oldIndex, newIndex, bloc,
              AppLocalizations.of(context)!);
                },
                buildDefaultDragHandles: false,
                children: <Widget>[
                  for (Environment env in _environments!)
                    _EnvWidget(
                        env: env,
                        bloc: bloc,
                        key: Key(env.id),
                        index: _environments!.indexOf(env))
                ]),
          );
        });
  }

  List<Environment> _sortEnvironments(List<Environment> originalList,
      {String parentId = '', List<Environment>? passedSortedList}) {
    final sortedList = passedSortedList ?? <Environment>[];
    for (var env in originalList) {
      if (env.priorEnvironmentId == null && parentId == '') {
        sortedList.insert(0, env);
        _sortEnvironments(originalList,
            parentId: env.id, passedSortedList: sortedList);
      } else if (env.priorEnvironmentId == parentId) {
        sortedList.add(env);
        _sortEnvironments(originalList,
            parentId: env.id, passedSortedList: sortedList);
      }
    }
    return sortedList;
  }

  void _reorderEnvironments(
      int oldIndex, int newIndex, ManageAppBloc bloc, AppLocalizations l10n) async {
    final environments = _environments!;

    setState(() {
      // onReorderItem gives newIndex as the item's place once it has been taken out of the list
      final item = environments[oldIndex];
      environments.remove(item);
      environments.insert(newIndex, item);

      // shuffle the previousIds and save the polar bears
      if (newIndex > 0) {
        environments[newIndex].priorEnvironmentId =
            environments[newIndex - 1].id;
      }
      if (newIndex < environments.length - 1) {
        environments[newIndex + 1].priorEnvironmentId = item.id;
      }
      if (oldIndex < environments.length - 1 && oldIndex > 0) {
        environments[oldIndex].priorEnvironmentId =
            environments[oldIndex - 1].id;
      }
      if (newIndex < oldIndex && oldIndex < environments.length - 1) {
        environments[oldIndex + 1].priorEnvironmentId =
            environments[oldIndex].id;
      }
    });
    environments[0].priorEnvironmentId =
        null; // first environment should never have a parent
    await bloc.updateEnvs(bloc.applicationId!, environments);
    bloc.mrClient.addSnackbar(Text(l10n.envOrderUpdated));
  }

  List<Environment> swapPreviousIds(String? oldPid, String? newPid) {
    final updatedEnvs = <Environment>[];
    for (var env in _environments!) {
      if (env.priorEnvironmentId == oldPid) {
        env.priorEnvironmentId = newPid;
        updatedEnvs.add(env);
      }
    }
    return updatedEnvs;
  }
}

class _EnvWidget extends StatelessWidget {
  final Environment env;
  final ManageAppBloc bloc;
  final int index;

  const _EnvWidget({
    super.key,
    required this.env,
    required this.bloc,
    required this.index,
  });

  @override
  Widget build(BuildContext context) {
    return ReorderableDragStartListener(
      index: index,
      child: Card(
        child: InkWell(
          mouseCursor: SystemMouseCursors.grab,
          child: Padding(
            padding: const EdgeInsets.all(8.0),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: <Widget>[
                // the name and labels take what the buttons leave, and wrap in it
                Flexible(
                  child: Row(
                    children: [
                      Container(
                          padding: const EdgeInsets.only(right: 30),
                          child: const Icon(
                            Icons.drag_handle,
                            size: 24.0,
                          )),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Row(
                              children: <Widget>[
                                Flexible(child: FHSelectableText(env.name)),
                                Padding(
                                    padding: const EdgeInsets.only(left: 8.0),
                                    child: isProductionEnvironment(env)
                                        ? _ProductionEnvironmentIndicatorWidget()
                                        : Container()),
                              ],
                            ),
                            _EnvironmentLabelsSummary(env: env),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
                bloc.mrClient.isPortfolioOrSuperAdmin(bloc.portfolio?.id)
                    ? _adminFunctions(context)
                    : Container()
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _adminFunctions(BuildContext context) {
    return Row(children: [
      FHIconButton(
          tooltip: AppLocalizations.of(context)!.editNamed(env.name),
          icon: const Icon(Icons.edit),
          onPressed: () => bloc.mrClient.addOverlay((BuildContext context) =>
              EnvUpdateDialogWidget(bloc: bloc, env: env))),
      FHIconButton(
          tooltip: AppLocalizations.of(context)!.deleteNamed(env.name),
          icon: const Icon(Icons.delete),
          onPressed: () => bloc.mrClient.addOverlay((BuildContext context) {
                return EnvDeleteDialogWidget(
                  env: env,
                  bloc: bloc,
                );
              })),
    ]);
  }
}

/// The environment's labels, and what they mean for a new feature's value there.
class _EnvironmentLabelsSummary extends StatelessWidget {
  final Environment env;

  const _EnvironmentLabelsSummary({required this.env});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final labels = env.labels ?? [];
    return Padding(
      padding: const EdgeInsets.only(top: 4.0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (labels.isNotEmpty)
            Wrap(
              spacing: 4.0,
              runSpacing: 4.0,
              children: [
                // only shown, so not a Chip, which screen readers are told is a control
                for (final label in labels)
                  Container(
                    padding: const EdgeInsets.symmetric(horizontal: 8.0, vertical: 2.0),
                    decoration: BoxDecoration(
                      border: Border.all(color: Theme.of(context).colorScheme.outlineVariant),
                      borderRadius: FHRadius.small,
                    ),
                    child: Text(label.name, style: Theme.of(context).textTheme.labelMedium),
                  ),
              ],
            ),
          Text(describeEnvironmentLabels(labels, l10n),
              style: Theme.of(context).textTheme.bodySmall),
        ],
      ),
    );
  }
}

class _ProductionEnvironmentIndicatorWidget extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    final error = Theme.of(context).colorScheme.error;
    final bs = BorderSide(color: error);
    return Tooltip(
      message: AppLocalizations.of(context)!.productionEnvironment,
      child: Container(
        width: 24.0,
        height: 24.0,
        decoration: BoxDecoration(
            color: Colors.transparent,
            shape: BoxShape.circle,
            border: Border(bottom: bs, left: bs, right: bs, top: bs)),
        child: Center(
          child: Padding(
              padding: const EdgeInsets.only(left: 2.0),
              child: Text('P',
                  style: TextStyle(color: error, fontSize: 16.0))),
        ),
      ),
    );
  }
}

class EnvDeleteDialogWidget extends StatelessWidget {
  final Environment env;
  final ManageAppBloc bloc;

  const EnvDeleteDialogWidget({super.key, required this.bloc, required this.env});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final production = isProductionEnvironment(env);
    // is there only one environment or are we the last one in the chain (no other has us as a prior environment)
    return FHDeleteThingWarningWidget(
      bloc: bloc.mrClient,
      extraWarning: production,
      wholeWarning: production
          ? l10n.deleteProductionEnvWarning(env.name)
          : null,
      thing: production ? null : "environment '${env.name}'",
      deleteSelected: () async {
        final success = await bloc.deleteEnv(env.id);
        if (success) {
          bloc.mrClient.addSnackbar(Text(l10n.envDeleted(env.name)));
        } else {
          bloc.mrClient.customError(
              messageTitle: l10n.envDeleteError(env.name));
        }
        return success;
      },
    );
  }
}

class EnvUpdateDialogWidget extends StatefulWidget {
  final Environment? env;
  final ManageAppBloc bloc;

  const EnvUpdateDialogWidget({
    super.key,
    required this.bloc,
    this.env,
  });

  @override
  State<StatefulWidget> createState() {
    return _EnvUpdateDialogWidgetState();
  }
}

class _EnvUpdateDialogWidgetState extends State<EnvUpdateDialogWidget> {
  final GlobalKey<FormState> _formKey = GlobalKey<FormState>();
  final TextEditingController _envName = TextEditingController();
  bool isUpdate = false;

  /// the ids of the labels the environment is to have
  final Set<String> _labelIds = {};

  /// the portfolio's labels, once read
  List<EnvironmentLabel>? _portfolioLabels;

  /// whether reading them failed: nothing is saved until they are read
  bool _labelsFailed = false;

  /// whether the labels picked have been changed here
  bool _labelsChanged = false;
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    if (widget.env != null) {
      _envName.text = widget.env!.name;
      isUpdate = true;
      _labelIds.addAll((widget.env!.labels ?? []).map((l) => l.id));
    }
    _loadLabels();
  }

  Future<void> _loadLabels() async {
    if (_labelsFailed) setState(() => _labelsFailed = false);
    try {
      final labels = await widget.bloc.portfolioEnvironmentLabels();
      if (!mounted) return;
      setState(() {
        _portfolioLabels = labels;
        // the portfolio's labels were read after the environment, so one it has that they lack was removed meanwhile,
        // and saving it would be refused
        final readIds = labels.map((l) => l.id).toSet();
        _labelIds.retainWhere(readIds.contains);
        // an older server marked it as production and it hasn't been given the production label yet: it is shown, and
        // saved, with it, so it stays a production one
        final env = widget.env;
        final production = labels.firstWhereOrNull((l) => l.builtInProduction);
        if (!_labelsChanged && env != null && production != null && isProductionWithoutLabel(env)) {
          _labelIds.add(production.id);
        }
      });
    } catch (e, s) {
      if (mounted) setState(() => _labelsFailed = true);
      await widget.bloc.mrClient.dialogError(e, s);
    }
  }

  List<EnvironmentLabel> get _choices => _portfolioLabels ?? [];

  /// A save is refused when a label chosen for it was removed after the labels were read: they are read again, so the
  /// removed ones are no longer offered or chosen. Returns the chosen labels that were removed, none if the labels
  /// couldn't be read again (the refusal is then shown as it is).
  Future<List<EnvironmentLabel>> _dropRemovedLabels() async {
    final List<EnvironmentLabel> labels;
    try {
      labels = await widget.bloc.portfolioEnvironmentLabels();
    } catch (_) {
      return const [];
    }
    final readIds = labels.map((l) => l.id).toSet();
    final removed = _choices.where((l) => _labelIds.contains(l.id) && !readIds.contains(l.id)).toList();
    if (mounted) {
      setState(() {
        _portfolioLabels = labels;
        _labelIds.retainWhere(readIds.contains);
      });
    }
    return removed;
  }

  Widget _labelPicker(AppLocalizations l10n) {
    if (_labelsFailed) {
      return Padding(
        padding: const EdgeInsets.only(top: 16.0),
        child: Wrap(
          crossAxisAlignment: WrapCrossAlignment.center,
          spacing: 8.0,
          children: [
            Text(l10n.envLabelsLoadFailed),
            FHTestId('environment-labels-retry',
                child: TextButton(onPressed: _loadLabels, child: Text(l10n.retry))),
          ],
        ),
      );
    }

    if (_portfolioLabels == null) {
      return const Padding(
        padding: EdgeInsets.all(8.0),
        child: LinearProgressIndicator(),
      );
    }

    final choices = _choices;
    final chosen = choices.where((l) => _labelIds.contains(l.id)).toList();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        Padding(
          padding: const EdgeInsets.only(top: 16.0, bottom: 4.0),
          child: Text(l10n.envLabelsPickerTitle, style: Theme.of(context).textTheme.titleSmall),
        ),
        if (choices.isEmpty)
          Text(l10n.envLabelsPickerNone, style: Theme.of(context).textTheme.bodySmall),
        for (final label in choices)
          FHTestId('environment-label-choice-${label.name}',
              child: CheckboxListTile(
                contentPadding: EdgeInsets.zero,
                dense: true,
                title: Text(label.shownAsProduction
                    ? l10n.envLabelPickerProductionName(label.name)
                    : label.name),
                subtitle: Text(describeLabel(label, l10n)),
                value: _labelIds.contains(label.id),
                onChanged: (val) => setState(() {
                  _labelsChanged = true;
                  if (val == true) {
                    _labelIds.add(label.id);
                  } else {
                    _labelIds.remove(label.id);
                  }
                }),
              )),
        if (choices.isNotEmpty)
          Padding(
            padding: const EdgeInsets.only(top: 8.0),
            child: Text(
                chosen.any((l) => l.shownAsProduction)
                    ? '${l10n.envLabelsPickerIsProduction} ${describeEnvironmentLabels(chosen, l10n)}'
                    : describeEnvironmentLabels(chosen, l10n),
                style: Theme.of(context).textTheme.bodySmall),
          ),
      ],
    );
  }

  Future<void> _save(AppLocalizations l10n) async {
    if (!_formKey.currentState!.validate() || _saving || _portfolioLabels == null) return;
    final env = widget.env;
    // an environment an older server marked as production, with no production label to give it and its labels left as
    // they were, is saved without labels, so it stays a production one
    final List<String>? labelIds = env != null && !_labelsChanged && isProductionWithoutLabel(env) &&
            !_choices.any((l) => l.builtInProduction)
        ? null
        : _choices.where((l) => _labelIds.contains(l.id)).map((l) => l.id).toList();

    setState(() => _saving = true);
    try {
      if (isUpdate) {
        await widget.bloc.updateEnv(widget.env!, name: _envName.text, labelIds: labelIds);
        // only this dialog: it may have been closed, and another opened, while it saved
        if (mounted) widget.bloc.mrClient.removeOverlay();
        widget.bloc.mrClient.addSnackbar(Text(l10n.envUpdated(_envName.text)));
      } else {
        await widget.bloc.createEnv(_envName.text, labelIds ?? []);
        // only this dialog: it may have been closed, and another opened, while it saved
        if (mounted) widget.bloc.mrClient.removeOverlay();
        widget.bloc.mrClient.addSnackbar(Text(l10n.envCreated(_envName.text)));
      }
    } catch (e, s) {
      final List<EnvironmentLabel> removed =
          e is ApiException && e.code == 400 ? await _dropRemovedLabels() : const [];
      if (e is ApiException && e.code == 409 && !isUpdate) {
        widget.bloc.mrClient.customError(messageTitle: l10n.envAlreadyExists(_envName.text));
      } else if (removed.isNotEmpty) {
        widget.bloc.mrClient
            .customError(messageTitle: l10n.envLabelsRemovedMeanwhile(removed.map((l) => l.name).join(', ')));
      } else {
        await widget.bloc.mrClient.dialogError(e, s);
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Form(
      key: _formKey,
      child: FHAlertDialog(
        title: Text(
            widget.env == null ? l10n.createNewEnvironment : l10n.editEnvironment),
        content: SizedBox(
          width: 500,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              TextFormField(
                  controller: _envName,
                  autofocus: true,
                  decoration:
                      InputDecoration(labelText: l10n.environmentName),
                  validator: ((v) {
                    if (v == null || v.isEmpty) {
                      return l10n.envNameRequired;
                    }
                    if (v.length < 2) {
                      return l10n.envNameTooShort;
                    }
                    return null;
                  })),
              _labelPicker(l10n),
            ],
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
}

Widget addEnvWidget(BuildContext context, ManageAppBloc bloc) {
  final l10n = AppLocalizations.of(context)!;
  return Column(children: <Widget>[
    Row(
      mainAxisAlignment: MainAxisAlignment.start,
      children: <Widget>[
        if (bloc.mrClient.isPortfolioOrSuperAdmin(bloc.portfolio?.id))
          Padding(
            padding: const EdgeInsets.all(8.0),
            child: FilledButton.icon(
              icon: const Icon(Icons.add),
              label: Text(l10n.createNewEnvironment),
              onPressed: () => bloc.mrClient.addOverlay((BuildContext context) {
                return EnvUpdateDialogWidget(
                  bloc: bloc,
                );
              }),
            ),
          ),
        FHInfoCardWidget(
          message: l10n.environmentsInfoMessage,
        ),
        const SizedBox(
          width: 32,
        ),
        FHExternalLinkWidget(
          tooltipMessage: l10n.viewDocumentation,
          link:
              "https://docs.featurehub.io/featurehub/latest/environments.html",
          icon: const Icon(Icons.arrow_outward_outlined),
          label: l10n.environmentsDocumentation,
        ),
      ],
    )
  ]);
}
