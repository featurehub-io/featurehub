import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

class PortfolioSelectorWidget extends StatefulWidget {
  const PortfolioSelectorWidget({super.key});

  @override
  PortfolioSelectorWidgetState createState() => PortfolioSelectorWidgetState();
}

class PortfolioSelectorWidgetState extends State<PortfolioSelectorWidget> {
  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    return StreamBuilder<List<Portfolio>>(
        stream: bloc.streamValley.portfolioListStream,
        builder: (context, snapshot) {
          if (!snapshot.hasData || snapshot.data!.isEmpty) {
            return const SizedBox.shrink();
          }

          return StreamBuilder<ReleasedPortfolio>(
              stream: bloc.streamValley.currentPortfolioStream,
              builder: (context, currentPortfolioSnap) {
                return Flexible(
                  fit: FlexFit.loose,
                  child: Padding(
                    padding: const EdgeInsets.only(
                        left: 16.0, right: 32.0, top: 24.0),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(l10n.yourCurrentPortfolio,
                            style: Theme.of(context).textTheme.bodySmall),
                        const SizedBox(height: 4.0),
                        InkWell(
                          mouseCursor: SystemMouseCursors.click,
                          child: OutlinedButton(
                            onPressed: () => {},
                            child: FHTestId('portfolio-selector', child: DropdownButton(
                              underline: const SizedBox.shrink(),
                              icon: const Padding(
                                padding: EdgeInsets.only(left: 8.0),
                                child: Icon(
                                  Icons.keyboard_arrow_down,
                                  size: 18,
                                ),
                              ),
                              style: Theme.of(context).textTheme.bodyLarge,
                              isDense: true,
                              isExpanded: true,
                              items: snapshot.data!.map((Portfolio portfolio) {
                                return DropdownMenuItem<String>(
                                    value: portfolio.id,
                                    child: Text(
                                      portfolio.name,
                                      overflow: TextOverflow.ellipsis,
                                    ));
                              }).toList(),
                              hint: Text(l10n.selectPortfolio,
                                  style:
                                      Theme.of(context).textTheme.bodyMedium),
                              onChanged: (String? value) {
                                setState(() {
                                  bloc.setCurrentPid(value);
                                  bloc.setCurrentAid(null);
                                });
                              },
                              value: determinePortfolio(currentPortfolioSnap),
                            )),
                          ),
                        ),
                      ],
                    ),
                  ),
                );
              });
        });
  }

  String? determinePortfolio(AsyncSnapshot<ReleasedPortfolio> curSnap) {
    if (curSnap.hasData) {
      return curSnap.data!.isNull() ? null : curSnap.data?.portfolio.id;
    }

    return null;
  }
}
