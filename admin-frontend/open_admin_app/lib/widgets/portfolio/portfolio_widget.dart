import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_delete_thing.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

import '../common/fh_loading_indicator.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

class PortfolioListWidget extends StatelessWidget {
  const PortfolioListWidget({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<PortfolioBloc>(context);
    final mrBloc = BlocProvider.of<ManagementRepositoryClientBloc>(context);

    return StreamBuilder<List<Portfolio>>(
        stream: bloc.portfolioSearch,
        builder: (context, snapshot) {
          if (snapshot.connectionState == ConnectionState.waiting) {
            return const FHLoadingIndicator();
          } else if (snapshot.connectionState == ConnectionState.active ||
              snapshot.connectionState == ConnectionState.done) {
            if (snapshot.hasError) {
              return const FHLoadingError();
            } else if (snapshot.hasData) {
              return ListView.builder(
                  shrinkWrap: true,
                  itemCount: snapshot.data!.length,
                  itemBuilder: (context, index) {
                    final portfolio = snapshot.data![index];
                    return _PortfolioWidget(
                      portfolio: portfolio,
                      mr: mrBloc,
                      bloc: bloc,
                    );
                  });
            }
          }
          return const SizedBox.shrink();
        });
  }
}

class _PortfolioWidget extends StatelessWidget {
  final Portfolio portfolio;
  final ManagementRepositoryClientBloc mr;
  final PortfolioBloc bloc;

  const _PortfolioWidget(
      {required this.portfolio, required this.mr, required this.bloc});

  @override
  Widget build(BuildContext context) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(8.0),
        child: Row(
          children: <Widget>[
            Expanded(
                child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(portfolio.name),
                Text(
                  portfolio.description ?? '',
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ],
            )),
            mr.userIsSuperAdmin
                ? Row(
                    children: <Widget>[
                      FHIconButton(
                          tooltip: AppLocalizations.of(context)!.editNamed(portfolio.name),
                          icon: const Icon(Icons.edit),
                          onPressed: () =>
                              bloc.mrClient.addOverlay((BuildContext context) {
                                return PortfolioUpdateDialogWidget(
                                    bloc: bloc, portfolio: portfolio);
                              })),
                      if (mr.userIsSuperAdmin)
                        FHIconButton(
                            tooltip: AppLocalizations.of(context)!.deleteNamed(portfolio.name),
                            icon: const Icon(Icons.delete),
                            onPressed: () => bloc.mrClient
                                    .addOverlay((BuildContext context) {
                                  return PortfolioDeleteDialogWidget(
                                    portfolio: portfolio,
                                    bloc: bloc,
                                  );
                                }))
                    ],
                  )
                : Container(),
          ],
        ),
      ),
    );
  }
}

class PortfolioDeleteDialogWidget extends StatelessWidget {
  final Portfolio portfolio;
  final PortfolioBloc bloc;

  const PortfolioDeleteDialogWidget(
      {super.key, required this.portfolio, required this.bloc});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return FHDeleteThingWarningWidget(
      bloc: bloc.mrClient,
      content: l10n.portfolioDeleteContent,
      thing: l10n.portfolioThingLabel(portfolio.name),
      deleteSelected: () async {
        try {
          await bloc.deletePortfolio(portfolio.id, true, true);
          bloc.triggerSearch('');
          bloc.mrClient
              .addSnackbar(Text(l10n.portfolioDeleted(portfolio.name)));
          return true;
        } catch (e, s) {
          await bloc.mrClient.dialogError(e, s);
          return false;
        }
      },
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
          widget.bloc.triggerSearch('');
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
