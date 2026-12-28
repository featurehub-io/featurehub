import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_card.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/setup/setup_bloc.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

class SetupPage2Widget extends StatefulWidget {
  final SetupBloc bloc;

  const SetupPage2Widget({super.key, required this.bloc});

  @override
  State<StatefulWidget> createState() {
    // TODO: implement createState
    return _SetupPage2State();
  }
}

class _SetupPage2State extends State<SetupPage2Widget> {
  final _org = TextEditingController();
  final _portfolio = TextEditingController();
  final _formKey = GlobalKey<FormState>();

  @override
  Widget build(BuildContext context) {
    return _dataEntry(context);
  }

  @override
  void initState() {
    super.initState();
    copyIn();
  }

  Widget _dataEntry(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Form(
      key: _formKey,
      child: FHCardWidget(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisAlignment: MainAxisAlignment.start,
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Padding(
              padding: const EdgeInsets.only(bottom: 26.0),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: <Widget>[
                  Image.asset('assets/logo/FeatureHub-icon.png',
                      width: 40, height: 40),
                ],
              ),
            ),
            Text(
              l10n.setupOrganizationTitle,
              style: Theme.of(context).textTheme.titleLarge,
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(0, 10, 0, 10),
              child: Text(
                  l10n.setupOrganizationMessage,
                  style: Theme.of(context).textTheme.bodyLarge),
            ),
            TextFormField(
              controller: _org,
              autofocus: true,
              onFieldSubmitted: (_) => _handleSubmitted(),
              textInputAction: TextInputAction.next,
              decoration: InputDecoration(
                  hintText: l10n.setupOrganizationNameHint,
                  hintStyle: Theme.of(context).textTheme.bodySmall,
                  labelText: l10n.setupOrganizationNameLabel),
              validator: (v) => v == null || v.isEmpty
                  ? l10n.setupOrganizationNameRequired
                  : null,
            ),
            const SizedBox(height: FHSpace.medium),
            TextFormField(
              controller: _portfolio,
//              onFieldSubmitted: (_) => _handleSubmitted(),
              decoration: InputDecoration(
                  hintText: l10n.setupPortfolioHint,
                  hintStyle: Theme.of(context).textTheme.bodySmall,
                  labelText: l10n.portfolioLabel),
              textInputAction: TextInputAction.done,
              validator: (v) => v == null || v.isEmpty
                  ? l10n.setupPortfolioRequired
                  : null,
            ),
            Row(
              mainAxisAlignment: MainAxisAlignment.end,
              children: <Widget>[
                if (widget.bloc.canGoToPage1)
                  Padding(
                    padding: const EdgeInsets.all(8.0),
                    child: FHFlatButtonTransparent(
                      onPressed: () {
                        copyState();
                        widget.bloc.priorPage();
                      },
                      title: l10n.back,
                      keepCase: true,
                    ),
                  ),
                FHFlatButton(
                  onPressed: () => _handleSubmitted(),
                  title: l10n.submit,
                )
              ],
            )
          ],
        ),
      ),
    );
  }

  void _handleSubmitted() {
    if (_formKey.currentState!.validate()) {
      copyState();
      widget.bloc.nextPage();
    }
  }

  @override
  void dispose() {
    _org.dispose();
    _portfolio.dispose();
    super.dispose();
  }

  void copyIn() {
    _org.text = widget.bloc.orgName ?? '';
    _portfolio.text = widget.bloc.portfolio ?? '';
  }

  void copyState() {
    widget.bloc.orgName = _org.text;
    widget.bloc.portfolio = _portfolio.text;
  }
}
