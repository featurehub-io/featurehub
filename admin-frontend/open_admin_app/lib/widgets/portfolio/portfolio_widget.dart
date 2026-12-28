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
    return FHDeleteThingWarningWidget(
      bloc: bloc.mrClient,
      content:
          'All Groups, Features, Environments and Applications belonging to this portfolio will be deleted \n\nThis cannot be undone!',
      thing: "portfolio '${portfolio.name}'",
      deleteSelected: () async {
        try {
          await bloc.deletePortfolio(portfolio.id, true, true);
          bloc.triggerSearch('');
          bloc.mrClient
              .addSnackbar(Text("Portfolio '${portfolio.name}' deleted!"));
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
    return Form(
        key: _formKey,
        child: FHAlertDialog(
            title: Text(widget.portfolio == null
                ? 'Create new portfolio'
                : 'Edit portfolio'),
            content: SizedBox(
              width: 500,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  TextFormField(
                      controller: _portfolioName,
                      onEditingComplete: _save,
                      decoration:
                          const InputDecoration(labelText: 'Portfolio name'),
                      autofocus: true,
                      validator: ((v) {
                        if (v == null || v.isEmpty) {
                          return 'Please enter a portfolio name';
                        }
                        if (v.length < 4) {
                          return 'Portfolio name needs to be at least 4 characters long';
                        }
                        return null;
                      })),
                  const SizedBox(height: FHSpace.medium),
                  TextFormField(
                      controller: _portfolioDescription,
                      onEditingComplete: _save,
                      maxLength: PortfolioUpdateDialogWidget.maxDescription,
                      buildCounter: _descriptionCount,
                      decoration: const InputDecoration(
                          labelText: 'Portfolio description'),
                      validator: ((v) {
                        if (v == null || v.isEmpty) {
                          return 'Please enter a portfolio description';
                        }
                        if (v.length < 4) {
                          return 'Portfolio description needs to be at least 4 characters long';
                        }
                        // maxLength counts an emoji as one character, and the server as two
                        if (v.trim().length >
                            PortfolioUpdateDialogWidget.maxDescription) {
                          return "Portfolio description can't be longer than ${PortfolioUpdateDialogWidget.maxDescription} characters";
                        }
                        return null;
                      })),
                ],
              ),
            ),
            actions: <Widget>[
              FHFlatButtonTransparent(
                title: 'Cancel',
                keepCase: true,
                onPressed: () {
                  widget.bloc.mrClient.removeOverlay();
                },
              ),
              FHFlatButton(
                  title: widget.portfolio == null ? 'Create' : 'Update',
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
          widget.bloc.mrClient.addSnackbar(
              Text("Portfolio '$name' ${portfolio == null ? 'created' : 'updated'}!"));
        } catch (e, s) {
          if (e is ApiException && e.code == 409) {
            widget.bloc.mrClient.customError(messageTitle: "Portfolio '$name' already exists");
          } else {
            await widget.bloc.mrClient.dialogError(e, s);
          }
        }
      });
}
