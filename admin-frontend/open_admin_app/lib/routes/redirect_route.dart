import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/widgets.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';

/// For the page [from] when there is nothing to show there: goes to [to] instead, showing [child] on the way.
class RedirectRoute extends StatefulWidget {
  final String from;
  final String to;
  final Widget child;

  const RedirectRoute({super.key, required this.from, required this.to, required this.child});

  @override
  State<RedirectRoute> createState() => _RedirectRouteState();
}

class _RedirectRouteState extends State<RedirectRoute> {
  @override
  void initState() {
    super.initState();
    // not while the page is being built, which going elsewhere builds again
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        BlocProvider.of<ManagementRepositoryClientBloc>(context)
            .swapRoutes(RouteChange.redirect(widget.from, widget.to));
      }
    });
  }

  @override
  Widget build(BuildContext context) => widget.child;
}
