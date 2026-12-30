import 'dart:async';
import 'dart:math';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_inline_confirm.dart';
import 'package:open_admin_app/widgets/common/fh_shape_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/navigation/global_search_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

import '../common/fh_loading_indicator.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

/// Above this many, there is a field to find one.
const _findAbove = 10;

/// A card for each portfolio, with what is in it. Deleting one is asked about in its card.
class PortfolioListWidget extends StatefulWidget {
  const PortfolioListWidget({super.key});

  @override
  State<PortfolioListWidget> createState() => _PortfolioListState();
}

class _PortfolioListState extends State<PortfolioListWidget> {
  late final TextEditingController _find;

  /// the one that is being asked about: only one at a time
  String? _askingId;

  /// the one that is being deleted: its question stays, with its name typed, in case it is refused
  String? _deletingId;

  @override
  void initState() {
    super.initState();
    _find = TextEditingController(text: BlocProvider.of<PortfolioBloc>(context).search);
  }

  @override
  void dispose() {
    _find.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<PortfolioBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    return StreamBuilder<List<Portfolio>>(
        stream: bloc.portfolioSearch,
        builder: (context, snapshot) {
          if (snapshot.hasError) return const FHLoadingError();
          final all = snapshot.data;
          if (all == null) return const FHLoadingIndicator();
          final canFind = all.length > _findAbove;
          final find = canFind ? _find.text.trim().toLowerCase() : '';
          final shown = all
              .where((p) => [p.name, p.description ?? ''].any((text) => text.toLowerCase().contains(find)))
              .toList();
          return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            if (canFind)
              Padding(
                padding: const EdgeInsets.only(bottom: FHSpace.medium),
                child: ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 360.0),
                  child: FHTestId('portfolio-find',
                      child: TextField(
                        controller: _find,
                        decoration:
                            InputDecoration(labelText: l10n.searchPortfolios, prefixIcon: const Icon(Icons.search)),
                        onChanged: (_) => setState(() {}),
                      )),
                ),
              ),
            if (shown.isEmpty && find.isNotEmpty) Text(l10n.portfolioNoneFound(_find.text.trim())),
            LayoutBuilder(builder: (context, box) {
              final columns = max(1, (box.maxWidth + FHSpace.medium) ~/ (330.0 + FHSpace.medium));
              final width = (box.maxWidth - FHSpace.medium * (columns - 1)) / columns;
              return Wrap(spacing: FHSpace.medium, runSpacing: FHSpace.medium, children: [
                for (final portfolio in shown)
                  SizedBox(
                    key: ValueKey(portfolio.id),
                    width: width,
                    child: _PortfolioCard(
                      portfolio: portfolio,
                      bloc: bloc,
                      asking: _askingId == portfolio.id,
                      onAsk: () {
                        if (_deletingId != null) return;
                        setState(() => _askingId = _askingId == portfolio.id ? null : portfolio.id);
                      },
                      onDeleting: (deleting) => _deletingId = deleting ? portfolio.id : null,
                      onKeep: () => setState(() => _askingId = null),
                    ),
                  ),
              ]);
            }),
          ]);
        });
  }
}

class _PortfolioCard extends StatefulWidget {
  final Portfolio portfolio;
  final PortfolioBloc bloc;
  final bool asking;
  final VoidCallback onAsk;
  final VoidCallback onKeep;

  /// it is being deleted, or that has finished
  final void Function(bool deleting) onDeleting;

  const _PortfolioCard({
    required this.portfolio,
    required this.bloc,
    required this.asking,
    required this.onAsk,
    required this.onKeep,
    required this.onDeleting,
  });

  @override
  State<_PortfolioCard> createState() => _PortfolioCardState();
}

class _PortfolioCardState extends State<_PortfolioCard> {
  final _typed = TextEditingController();
  bool _busy = false;
  bool _hovered = false;

  Portfolio get _portfolio => widget.portfolio;

  @override
  void didUpdateWidget(_PortfolioCard old) {
    super.didUpdateWidget(old);
    // asked again, it has to be typed again
    if (!widget.asking && old.asking) _typed.clear();
  }

  @override
  void dispose() {
    _typed.dispose();
    super.dispose();
  }

  bool get _isNamed => _typed.text.trim() == _portfolio.name.trim();

  Future<void> _delete() async {
    if (_busy || !_isNamed) return;
    final l10n = AppLocalizations.of(context)!;
    final client = widget.bloc.mrClient;
    // read now, as the card goes when the list is read again
    final onDeleting = widget.onDeleting;
    onDeleting(true);
    setState(() => _busy = true);
    try {
      await widget.bloc.deletePortfolio(_portfolio.id, true, true);
      client.addSnackbar(Text(l10n.portfolioDeleted(_portfolio.name)));
      await widget.bloc.refresh();
    } catch (e, s) {
      await client.dialogError(e, s);
    } finally {
      onDeleting(false);
      if (mounted) setState(() => _busy = false);
    }
  }

  /// Switches to the portfolio, then goes to the page of it that [route] is.
  Future<void> _open(String route) async {
    final l10n = AppLocalizations.of(context)!;
    final client = widget.bloc.mrClient;
    try {
      await switchTo(client, _portfolio.id, null);
      ManagementRepositoryClientBloc.router.navigateTo(route);
    } on PortfolioUnavailable {
      client.customError(messageTitle: l10n.searchCannotOpenTitle, messageBody: l10n.searchCannotOpen);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final motion = FHMotion.fast(context);
    final applications = l10n.portfolioApplicationCount(_portfolio.applicationCount ?? 0);
    final groups = l10n.portfolioGroupCount(_portfolio.groupCount ?? 0);
    return MouseRegion(
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: AnimatedSlide(
        duration: motion.duration,
        curve: motion.curve,
        offset: Offset(0.0, _hovered && !widget.asking ? -0.015 : 0.0),
        child: Card(
          margin: EdgeInsets.zero,
          color: widget.asking ? theme.colorScheme.surfaceContainerHigh : null,
          shape: RoundedRectangleBorder(borderRadius: widget.asking ? FHRadius.extraLarge : FHRadius.large),
          child: Padding(
            padding: const EdgeInsets.all(FHSpace.medium),
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
                FHShapeAvatar.place(_portfolio.name, size: 48.0),
                const Spacer(),
                if (widget.bloc.mrClient.userIsSuperAdmin) ...[
                  FHTestId('portfolio-edit-${_portfolio.name}',
                      child: FHIconButton(
                          tooltip: l10n.editNamed(_portfolio.name),
                          icon: const Icon(Icons.edit),
                          onPressed: () => widget.bloc.mrClient.addOverlay((BuildContext context) =>
                              PortfolioUpdateDialogWidget(bloc: widget.bloc, portfolio: _portfolio)))),
                  FHTestId('portfolio-delete-${_portfolio.name}',
                      child: FHIconButton(
                          tooltip: l10n.deleteNamed(_portfolio.name),
                          icon: const Icon(Icons.delete),
                          onPressed: () {
                            if (!_busy) widget.onAsk();
                          })),
                ],
              ]),
              const SizedBox(height: FHSpace.medium),
              SelectionArea(
                child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                  Text(_portfolio.name, style: theme.textTheme.titleLarge),
                  if (_portfolio.description?.isNotEmpty == true)
                    Text(_portfolio.description!, style: theme.textTheme.bodyMedium),
                ]),
              ),
              const SizedBox(height: FHSpace.medium),
              Wrap(spacing: FHSpace.small, runSpacing: FHSpace.small, children: [
                FHTestId('portfolio-applications-${_portfolio.name}',
                    child: ActionChip(
                        avatar: const Icon(Icons.apps),
                        label: Text(applications),
                        onPressed: () => _open('/applications'))),
                FHTestId('portfolio-groups-${_portfolio.name}',
                    child: ActionChip(
                        avatar: const Icon(Icons.people_outline),
                        label: Text(groups),
                        onPressed: () => _open('/groups'))),
              ]),
              FHInlineConfirm(
                open: widget.asking,
                title: l10n.portfolioDeleteQuestion,
                detail: l10n.portfolioDeleteDetail(applications, groups),
                busy: _busy,
                actions: [
                  FHConfirmAction(
                      testId: 'portfolio-confirm-delete',
                      label: l10n.portfolioDeleteForGood,
                      onPressed: _isNamed ? _delete : null)
                ],
                keep: l10n.portfolioKeepIt,
                onKeep: widget.onKeep,
                child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                  ExcludeSemantics(
                      child: Text(l10n.portfolioTypeName,
                          style: theme.textTheme.labelLarge?.copyWith(color: theme.colorScheme.onErrorContainer))),
                  const SizedBox(height: FHSpace.small),
                  FHTestId('portfolio-confirm-name',
                      child: Semantics(
                        label: l10n.portfolioTypeName,
                        child: TextField(
                          controller: _typed,
                          autofocus: true,
                          enabled: !_busy,
                          decoration: InputDecoration(filled: true, fillColor: theme.colorScheme.surface),
                          onChanged: (_) => setState(() {}),
                          onSubmitted: (_) => _delete(),
                        ),
                      )),
                ]),
              ),
            ]),
          ),
        ),
      ),
    );
  }
}

class PortfolioUpdateDialogWidget extends StatefulWidget {
  final Portfolio? portfolio;
  final PortfolioBloc bloc;

  const PortfolioUpdateDialogWidget(
      {super.key, required this.bloc, this.portfolio});

  /// what the server can store
  static const maxDescription = 255;

  @override
  State<StatefulWidget> createState() {
    return _PortfolioUpdateDialogWidgetState();
  }
}

class _PortfolioUpdateDialogWidgetState
    extends State<PortfolioUpdateDialogWidget>
    with SubmitsOnce {
  final GlobalKey<FormState> _formKey = GlobalKey<FormState>();
  final TextEditingController _portfolioName = TextEditingController();
  final TextEditingController _portfolioDescription = TextEditingController();

  @override
  void initState() {
    super.initState();
    _portfolioName.text = widget.portfolio?.name ?? '';
    _portfolioDescription.text = widget.portfolio?.description ?? '';
  }

  @override
  void dispose() {
    _portfolioName.dispose();
    _portfolioDescription.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Form(
        key: _formKey,
        child: FHAlertDialog(
            title: Text(widget.portfolio == null
                ? l10n.createNewPortfolio
                : l10n.editPortfolio),
            content: SizedBox(
              width: 500,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  TextFormField(
                      controller: _portfolioName,
                      onEditingComplete: _save,
                      decoration:
                          InputDecoration(labelText: l10n.portfolioNameLabel),
                      autofocus: true,
                      validator: ((v) {
                        if (v == null || v.isEmpty) {
                          return l10n.portfolioNameRequired;
                        }
                        if (v.length < 4) {
                          return l10n.portfolioNameTooShort;
                        }
                        return null;
                      })),
                  const SizedBox(height: FHSpace.medium),
                  TextFormField(
                      controller: _portfolioDescription,
                      onEditingComplete: _save,
                      maxLength: PortfolioUpdateDialogWidget.maxDescription,
                      buildCounter: _descriptionCount,
                      decoration: InputDecoration(
                          labelText: l10n.portfolioDescriptionLabel),
                      validator: ((v) {
                        if (v == null || v.isEmpty) {
                          return l10n.portfolioDescriptionRequired;
                        }
                        if (v.length < 4) {
                          return l10n.portfolioDescriptionTooShort;
                        }
                        // maxLength counts an emoji as one character, and the server as two
                        if (v.trim().length >
                            PortfolioUpdateDialogWidget.maxDescription) {
                          return l10n.portfolioDescriptionTooLong(
                              PortfolioUpdateDialogWidget.maxDescription);
                        }
                        return null;
                      })),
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
                  title: widget.portfolio == null ? l10n.create : l10n.update,
                  onPressed: _save)
            ]));
  }

  /// How much of the description's limit is used, counted as the server does. The field's own count takes an emoji as
  /// one character, so it could look short enough when it isn't, and has the spaces at the ends, which aren't saved.
  Widget _descriptionCount(BuildContext context,
      {required int currentLength, required int? maxLength, required bool isFocused}) {
    final length = _portfolioDescription.text.trim().length;
    final left = maxLength! - length;
    final theme = Theme.of(context);
    return Text('$length/$maxLength',
        semanticsLabel: left < 0
            ? null
            : MaterialLocalizations.of(context).remainingTextFieldCharacterCount(left),
        style: theme.textTheme.bodySmall?.copyWith(
            color: left < 0 ? theme.colorScheme.error : theme.colorScheme.onSurfaceVariant));
  }

  Future<void> _save() => submitOnce(() async {
        if (!_formKey.currentState!.validate()) return;
        // read now, as the dialog may have been closed by the time it has saved
        final l10n = AppLocalizations.of(context)!;
        final portfolio = widget.portfolio;
        final name = _portfolioName.text.trim();
        final description = _portfolioDescription.text.trim();
        try {
          if (portfolio == null) {
            await widget.bloc.createPortfolio(name, description);
          } else {
            await widget.bloc.updatePortfolio(portfolio, name, description);
          }
          await widget.bloc.refreshPortfolios();
          // only this dialog: it may have been closed, and another opened, while it saved
          if (mounted) widget.bloc.mrClient.removeOverlay();
          // force list update
          unawaited(widget.bloc.refresh());
          widget.bloc.mrClient.addSnackbar(Text(portfolio == null
              ? l10n.portfolioCreated(name)
              : l10n.portfolioUpdated(name)));
        } catch (e, s) {
          if (e is ApiException && e.code == 409) {
            widget.bloc.mrClient.customError(messageTitle: l10n.portfolioAlreadyExists(name));
          } else {
            await widget.bloc.mrClient.dialogError(e, s);
          }
        }
      });
}
