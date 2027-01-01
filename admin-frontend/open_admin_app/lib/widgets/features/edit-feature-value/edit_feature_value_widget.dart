import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/api/admin_ui_level.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_info_card.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/lock_unlock_switch.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/retire_feature_value_checkbox_widget.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/strategies_card.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/features/feature-value-page/feature_value_page_bloc.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/utils/environment_permissions.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_impact.dart';

/// Edits the value of a feature in an environment: the body of the page [FeatureValueRoute].
class EditFeatureValueWidget extends StatefulWidget {
  final EditingFeatureValueBloc bloc;

  /// who changed it last, when that is known
  final FeatureValueUpdate? updated;

  /// scrolls with the rest
  final Widget? header;

  /// shown in place of the values, when it is what they are looking at
  final Widget? history;

  /// keeps how far it is scrolled when this is made again for what is saved
  final PageStorageKey<Object>? scrollKey;

  /// puts back what is saved
  final VoidCallback onDiscard;

  /// it has started to save, which says whether it was saved once it is known
  final ValueChanged<Future<bool>>? onSaving;
  final VoidCallback onSaved;

  const EditFeatureValueWidget(
      {super.key,
      required this.bloc,
      this.updated,
      this.header,
      this.history,
      this.scrollKey,
      required this.onDiscard,
      this.onSaving,
      required this.onSaved});

  @override
  State<EditFeatureValueWidget> createState() => _EditFeatureValueWidgetState();
}

// what is wide enough to have the locked and retired status beside the values
const _twoColumnWidth = 900.0;
const _sideColumnWidth = 320.0;

class _EditFeatureValueWidgetState extends State<EditFeatureValueWidget> {
  bool _saving = false;

  // these keep what is being typed when the page changes between one column and two
  final _valuesKey = GlobalKey();
  final _statusKey = GlobalKey();

  Future<void> _save(AppLocalizations l10n) async {
    final bloc = widget.bloc;
    final mrClient = bloc.mrClient;

    setState(() => _saving = true);
    final goAhead =
        await confirmRolloutImpact(mrClient, await bloc.rolloutImpact());
    // the page may have been left meanwhile, with what was changed on it given up
    if (!mounted) return;
    if (!goAhead) return setState(() => _saving = false);

    final saved = Completer<bool>();
    widget.onSaving?.call(saved.future);
    try {
      await bloc.saveFeatureValueUpdates();
    } catch (e, s) {
      saved.complete(false);
      // what was changed stays on the page. If it was refused as this page is too old, a message asks for a reload
      if (mrClient.adminUiLevelCheck.current == AdminUiReload.notNeeded) {
        await mrClient.dialogError(e, s);
      }
      if (mounted) setState(() => _saving = false);
      return;
    }

    saved.complete(true);
    mrClient.addSnackbar(Text(l10n.featureValueUpdated(
        bloc.feature.name.toUpperCase(),
        bloc.environmentFeatureValue.environmentName.toUpperCase())));
    if (mounted) widget.onSaved();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;

    return StreamBuilder<FeatureValue>(
        stream: widget.bloc.currentFv,
        initialData: widget.bloc.currentFv.valueOrNull,
        builder: (context, featureValueLatest) {
          if (!featureValueLatest.hasData) return const SizedBox.shrink();
          final roles = widget.bloc.environmentFeatureValue.roles;
          final canChangeValue = roles.canSetValue;
          final locked = featureValueLatest.data!.locked;
          final editable = !locked && canChangeValue;

          return Column(
            children: [
              Expanded(
                child: LayoutBuilder(builder: (context, constraints) {
                  final values = Column(
                    key: _valuesKey,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      if (locked) _lockedBanner(l10n),
                      StrategiesCard(
                          bloc: widget.bloc,
                          updated: widget.updated,
                          editable: editable),
                    ],
                  );
                  final status = Column(
                    key: _statusKey,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      _lockedCard(l10n),
                      _retiredCard(l10n, !locked && roles.canRetire),
                    ],
                  );
                  return SingleChildScrollView(
                      key: widget.scrollKey,
                      child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                        if (widget.header != null) widget.header!,
                        ?widget.history,
                        // kept as it is behind the history, with what is being typed
                        Offstage(
                          offstage: widget.history != null,
                          child: ExcludeFocus(
                            excluding: widget.history != null || _saving,
                            // what is changed after it was sent would be lost
                            child: AbsorbPointer(
                              absorbing: _saving,
                              child: constraints.maxWidth >= _twoColumnWidth
                                ? Row(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: [
                                      Expanded(child: values),
                                      SizedBox(
                                          width: _sideColumnWidth,
                                          child: status),
                                    ],
                                  )
                                : Column(children: [status, values]),
                            ),
                          ),
                        ),
                        const SizedBox(height: 24.0),
                      ]));
                }),
              ),
              _unsavedBar(l10n),
            ],
          );
        });
  }

  Widget _unsavedBar(AppLocalizations l10n) {
    final roles = widget.bloc.environmentFeatureValue.roles;
    final canSave = roles.canSetValue ||
        roles.canRetire ||
        roles.contains(RoleType.LOCK) ||
        roles.contains(RoleType.UNLOCK);

    return StreamBuilder<bool>(
        stream: widget.bloc.isFeatureValueUpdatedStream,
        builder: (context, snapshot) {
          if (snapshot.data != true || !canSave) return const SizedBox.shrink();
          final palette = FeaturesPalette.of(context);
          return Container(
            decoration: BoxDecoration(
                color: palette.lockedBack,
                border: Border(top: BorderSide(color: palette.border))),
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
            child: Row(children: [
              Expanded(
                  child: Text(l10n.unsavedChanges,
                      style: TextStyle(
                          color: palette.lockedText,
                          fontWeight: FontWeight.bold))),
              const SizedBox(width: 8),
              FHTestId('feature-value-cancel',
                  child: TextButton(
                      onPressed: _saving ? null : widget.onDiscard,
                      child: Text(l10n.discardChanges))),
              const SizedBox(width: 8),
              FHTestId('feature-value-save',
                  child: FilledButton(
                      onPressed: _saving || !widget.bloc.isValid
                          ? null
                          : () => _save(l10n),
                      child: Text(l10n.save))),
            ]),
          );
        });
  }

  Widget _card(Widget child) => Card(
        elevation: 0,
        color: FeaturesPalette.of(context).card,
        shape: RoundedRectangleBorder(
            side: BorderSide(color: FeaturesPalette.of(context).border),
            borderRadius: FHRadius.medium),
        child: Padding(padding: const EdgeInsets.all(16.0), child: child),
      );

  Widget _heading(String text, {String? info}) => Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(child: Text(text, style: _headingStyle)),
          if (info != null) ...[
            const SizedBox(width: 4.0),
            FHInfoCardWidget(message: info),
          ],
        ],
      );

  TextStyle get _headingStyle => Theme.of(context)
      .textTheme
      .titleSmall!;

  Widget _lockedBanner(AppLocalizations l10n) {
    final palette = FeaturesPalette.of(context);
    return Container(
      margin: const EdgeInsets.fromLTRB(4, 4, 4, 4),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
          color: palette.lockedBack, borderRadius: FHRadius.medium),
      child: Row(children: [
        Icon(Icons.lock_outline, size: 18, color: palette.lockedText),
        const SizedBox(width: 8),
        Expanded(
            child: Text(l10n.lockedValueBanner,
                style: TextStyle(color: palette.lockedText))),
      ]),
    );
  }

  Widget _lockedCard(AppLocalizations l10n) => _card(Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _heading(l10n.lockedStatus, info: l10n.lockedStatusInfo),
          const SizedBox(height: 8.0),
          LockUnlockSwitch(
            environmentFeatureValue: widget.bloc.environmentFeatureValue,
            fvBloc: widget.bloc,
          ),
        ],
      ));

  Widget _retiredCard(AppLocalizations l10n, bool editable) => _card(Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _heading(l10n.retiredStatus, info: l10n.retiredStatusInfo),
          RetireFeatureValueCheckboxWidget(
              environmentFeatureValue: widget.bloc.environmentFeatureValue,
              fvBloc: widget.bloc,
              editable: editable,
              retired: widget.bloc.currentFeatureValue.retired == true),
        ],
      ));
}
