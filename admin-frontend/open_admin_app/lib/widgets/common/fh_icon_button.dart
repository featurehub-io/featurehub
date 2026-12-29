import 'package:material_ui/material_ui.dart';

class FHIconButton extends StatelessWidget {
  final Icon icon;
  final VoidCallback onPressed;
  final String? tooltip;

  const FHIconButton({
    super.key,
    required this.icon,
    this.tooltip,
    required this.onPressed,
  });

  @override
  Widget build(BuildContext context) {
    return IconButton(
      icon: icon,
      color: Theme.of(context).colorScheme.primary,
      tooltip: tooltip,
      iconSize: 20,
      onPressed: onPressed,
    );
  }
}

/// One that has something to wait for before it can show what it does, such as asking the server what to say. It says
/// that it is busy, and another press meanwhile does nothing.
class FHBusyIconButton extends StatefulWidget {
  final Icon icon;
  final Future<void> Function() onPressed;
  final String? tooltip;

  const FHBusyIconButton({
    super.key,
    required this.icon,
    this.tooltip,
    required this.onPressed,
  });

  @override
  State<FHBusyIconButton> createState() => _FHBusyIconButtonState();
}

class _FHBusyIconButtonState extends State<FHBusyIconButton> {
  bool _busy = false;

  // it isn't disabled meanwhile, as that would lose the keyboard's place
  Future<void> _press() async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await widget.onPressed();
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return IconButton(
      icon: _busy ? const FHBusyIcon() : widget.icon,
      color: Theme.of(context).colorScheme.primary,
      tooltip: widget.tooltip,
      iconSize: 20,
      onPressed: _press,
    );
  }
}

/// In place of a button's icon while what it does is being waited for.
class FHBusyIcon extends StatelessWidget {
  const FHBusyIcon({super.key});

  @override
  Widget build(BuildContext context) => const SizedBox.square(
    dimension: 20.0,
    child: Padding(
      padding: EdgeInsets.all(2.0),
      child: CircularProgressIndicator(strokeWidth: 2.0),
    ),
  );
}
