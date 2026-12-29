import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/utils/custom_scroll_behavior.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_outline_button.dart';
import 'package:open_admin_app/widgets/common/input_fields_validators/input_field_number_formatter.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/individual_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/rollout_strategies_widget.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_utils.dart';

class StrategyEditingWidget extends StatefulWidget {
  final bool editable;
  final StrategyEditorBloc bloc;
  final String? returnToRoute;

  const StrategyEditingWidget({
    super.key,
    required this.editable,
    required this.bloc,
    this.returnToRoute,
  });

  @override
  State<StatefulWidget> createState() {
    return _StrategyEditingWidgetState();
  }
}

class _StrategyEditingWidgetState extends State<StrategyEditingWidget>
    with SubmitsOnce {
  final GlobalKey<FormState> _formKey = GlobalKey<FormState>();
  final TextEditingController _strategyName = TextEditingController();
  final TextEditingController _strategyPercentage = TextEditingController();

  bool isTotalPercentageError = false;
  bool showPercentageField = false;
  String? errorText;

  /// a strategy that was saved before but no longer passes validation (a rule
  /// whose condition can never match its type, say): it can't be updated
  /// until it is fixed
  bool savedStrategyInvalid = false;

  @override
  void initState() {
    super.initState();

    _strategyName.text = widget.bloc.rolloutStrategy.name ?? '';

    if (widget.bloc.rolloutStrategy.percentage != null) {
      _strategyPercentage.text = widget.bloc.rolloutStrategy.percentageText;
    }

    if (widget.bloc.rolloutStrategy.saved) {
      WidgetsBinding.instance
          .addPostFrameCallback((_) => _checkSavedStrategy());
    }
  }

  /// Validates a strategy that was saved before, as soon as it is shown, so the
  /// user learns why it can't be updated before they try to.
  Future<void> _checkSavedStrategy() async {
    final strategy = widget.bloc.rolloutStrategy;
    final localViolations = strategy.violations();

    if (localViolations.isNotEmpty) {
      if (mounted) {
        setState(() => savedStrategyInvalid = true);
        widget.bloc.updateLocalViolations(localViolations);
      }
      return;
    }

    try {
      final validationCheck =
          await widget.bloc.strategyEditorProvider.validateStrategy(strategy);
      if (validationCheck != null &&
          !isValidationOk(validationCheck, strategy) &&
          mounted) {
        setState(() => savedStrategyInvalid = true);
        layoutValidationFailures(validationCheck, strategy);
      }
    } catch (e) {
      // only advisory: saving validates the strategy again
    }
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    isTotalPercentageError = false;
    errorText = null;
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final ScrollController controller = ScrollController();

    return ScrollConfiguration(
      behavior: CustomScrollBehavior(),
      child: SingleChildScrollView(
        controller: controller,
        child: SizedBox(
          width: 1000,
          child: Form(
            key: _formKey,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                if (savedStrategyInvalid)
                  Card(
                    color: Theme.of(context).colorScheme.errorContainer,
                    child: Padding(
                      padding: const EdgeInsets.all(12.0),
                      child: Row(children: [
                        Icon(Icons.error_outline,
                            color:
                                Theme.of(context).colorScheme.onErrorContainer),
                        const SizedBox(width: 8.0),
                        Expanded(
                          child: Text(l10n.strategySavedInvalid,
                              style: Theme.of(context)
                                  .textTheme
                                  .bodyMedium!
                                  .copyWith(
                                      color: Theme.of(context)
                                          .colorScheme
                                          .onErrorContainer)),
                        ),
                      ]),
                    ),
                  ),
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(8.0),
                    child: TextFormField(
                        controller: _strategyName,
                        decoration: InputDecoration(
                            labelText: l10n.splitStrategyName,
                            helperText: l10n.splitStrategyNameExample),
                        readOnly: !widget.editable,
                        autofocus: true,
                        onEditingComplete:
                            widget.editable ? _validationAction : null,
                        validator: ((v) {
                          if (v == null || v.isEmpty) {
                            return l10n.strategyNameRequired;
                          }
                          return null;
                        })),
                  ),
                ),
                const SizedBox(height: 16),
                const RolloutStrategiesWidget(),
                const SizedBox(height: 16.0),
                const FHPageDivider(),
                const SizedBox(height: 16.0),
                Card(
                  child: Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 8.0),
                    child: Column(children: [
                      if ((widget.bloc.rolloutStrategy.percentage != null) ||
                          showPercentageField)
                        Row(
                          children: [
                            Flexible(
                              // its own element for a screen reader: the card would otherwise give the field its
                              // whole width, over the button that removes the percentage
                              child: Semantics(
                                container: true,
                                child: TextFormField(
                                  controller: _strategyPercentage,
                                  decoration: InputDecoration(
                                      labelText: l10n.percentageValue,
                                      helperText: l10n.percentageValueHelperText),
                                  readOnly: !widget.editable,
                                  autofocus: true,
                                  // never on to the next field: that is "delete", which the same Enter would then
                                  // press, deleting the percentage
                                  onEditingComplete: widget.editable
                                      ? _validationAction
                                      : null,
                                  inputFormatters: [
                                    DecimalTextInputFormatter(
                                        decimalRange: 4,
                                        activatedNegativeValues: false)
                                  ],
                                  validator: ((v) {
                                    if (v == null || v.isEmpty) {
                                      return l10n.percentageValueRequired;
                                    }
                                    return null;
                                  }),
                                ),
                              ),
                            ),
                            Flexible(
                              child: Material(
                                  type: MaterialType.transparency,
                                  shape: const CircleBorder(),
                                  child: IconButton(
                                      tooltip: l10n.removePercentage,
                                      icon: Icon(
                                        Icons.delete_forever_sharp,
                                        color: Theme.of(context).colorScheme.error,
                                        size: 20.0,
                                      ),
                                      hoverColor: Theme.of(context)
                                          .colorScheme
                                          .secondaryContainer,
                                      splashRadius: 20,
                                      onPressed: () {
                                        setState(() {
                                          _strategyPercentage.text = '';
                                          widget.bloc.rolloutStrategy
                                              .percentage = null;
                                          showPercentageField = false;
                                        });
                                      })),
                            )
                          ],
                        ),
                    ]),
                  ),
                ),
                const SizedBox(height: 8.0),
                Row(
                  children: [
                    Text(l10n.addPercentageRolloutRule,
                        style: Theme.of(context).textTheme.bodySmall),
                    Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 8.0),
                      child: FHOutlineButton(
                          onPressed: () {
                            setState(() {
                              showPercentageField = true;
                            });
                          },
                          title: l10n.addPercentage),
                    ),
                  ],
                ),
                if (isTotalPercentageError)
                  Text(l10n.percentageTotalOver100Error,
                      style: Theme.of(context).textTheme.bodyMedium!.copyWith(
                          color: Theme.of(context).colorScheme.error)),
                _NaughtyDataEntryWidget(bloc: widget.bloc),
                const SizedBox(height: 8.0),
                Align(
                  alignment: Alignment.bottomRight,
                  child: OverflowBar(
                    children: [
                      FHFlatButtonTransparent(
                        title: l10n.cancel,
                        keepCase: true,
                        onPressed: () {
                          widget.returnToRoute != null
                              ? ManagementRepositoryClientBloc.router
                                  .navigateTo(widget.returnToRoute!)
                              : Navigator.pop(context);
                        },
                      ),
                      if (widget.editable)
                        FHFlatButton(
                            title: widget.bloc.rolloutStrategy.saved
                                ? l10n.update
                                : l10n.add,
                            onPressed: () => _validationAction()),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Future<void> _validationAction() => submitOnce(() async {
        widget.bloc.settleKeys();
        if (_formKey.currentState!.validate()) {
          await _processUpdate();
        }
      });

  /// this updates the existing strategy we were provided and checks it for validation.
  /// if it passes we pass up the chain to update the strategy and pop the context, closing
  /// this window.
  Future<void> _processUpdate() async {
    final updatedStrategy = widget.bloc.rolloutStrategy.copy(
        name: _strategyName.text, attributes: widget.bloc.currentAttributes)
      ..percentageFromText = _strategyPercentage.text;

    await checkForViolationsAndPop(updatedStrategy,
        () => widget.bloc.strategyEditorProvider.updateStrategy(updatedStrategy));
  }

  /// closes the editor once [save] says the strategy was saved
  Future<void> checkForViolationsAndPop(
      EditingRolloutStrategy updatedStrategy, Future<bool> Function() save) async {
    final localValidationCheck = updatedStrategy.violations();

    if (localValidationCheck.isNotEmpty) {
      widget.bloc.updateLocalViolations(localValidationCheck);
    } else {
      final validationCheck = await widget.bloc.strategyEditorProvider
          .validateStrategy(updatedStrategy);

      if (validationCheck != null) {
        if (isValidationOk(validationCheck, updatedStrategy)) {
          if (!await save()) return;
          if (widget.returnToRoute != null) {
            if (mounted) {
              ManagementRepositoryClientBloc.router
                  .navigateTo(widget.returnToRoute!);
            }
          } else {
            if (mounted) {
              Navigator.pop(context);
            }
          }
        } else {
          layoutValidationFailures(validationCheck, updatedStrategy);
        }
      }
    }
  }

  bool isValidationOk(RolloutStrategyValidationResponse validationCheck,
          EditingRolloutStrategy strategy) =>
      validationResultAllows(validationCheck, strategy.id);

  void layoutValidationFailures(
      RolloutStrategyValidationResponse validationCheck,
      EditingRolloutStrategy strategy) {
    widget.bloc.updateStrategyViolations(validationCheck);

    setState(() {
      if (validationCheck.violations.contains(
          RolloutStrategyCollectionViolationType
              .percentageAddsOver100Percent)) {
        isTotalPercentageError = true;
      }
    });
  }
}

class _NaughtyDataEntryWidget extends StatelessWidget {
  final StrategyEditorBloc bloc;

  const _NaughtyDataEntryWidget({required this.bloc});

  @override
  Widget build(BuildContext context) {
    return StreamBuilder<List<RolloutStrategyViolation>>(
        stream: bloc.violationStream,
        builder: (context, snapshot) {
          if (!snapshot.hasData ||
              snapshot.data!.isEmpty ||
              snapshot.data!.where((element) => element.id == null).isEmpty) {
            return const SizedBox.shrink();
          }

          final l10n = AppLocalizations.of(context)!;
          final globalErrors = snapshot.data!
              .where((vio) => vio.id == null)
              .map((e) => Text(e.violation.toDescription(l10n)))
              .toList();

          return Column(children: globalErrors);
        });
  }
}

/// Whether a validation result lets the strategy with [strategyId] be saved.
///
/// The validation is sent every strategy on the feature value, but the endpoint can't see what was saved, so an
/// older strategy that was saved with a rule that is no longer valid (one the server keeps when it is saved
/// unchanged) is reported too. Only the edited strategy's own violations and those of the whole collection (such as
/// the percentages adding up to more than 100%) stop it being saved; the server still checks everything on save.
bool validationResultAllows(
    RolloutStrategyValidationResponse validationCheck, String? strategyId) {
  return validationCheck.violations.isEmpty &&
      !validationCheck.customStategyViolations.any(
          (cs) => cs.strategy.id == strategyId && cs.violations.isNotEmpty);
}
