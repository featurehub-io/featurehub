import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';

class LockUnlockSwitch extends StatefulWidget {
  final EnvironmentFeatureValues environmentFeatureValue;
  final EditingFeatureValueBloc fvBloc;

  const LockUnlockSwitch(
      {super.key, required this.environmentFeatureValue, required this.fvBloc});

  @override
  LockUnlockSwitchState createState() => LockUnlockSwitchState();
}

class LockUnlockSwitchState extends State<LockUnlockSwitch> {
  bool _locked = false;
  bool _initiallyLocked = false;

  @override
  void initState() {
    super.initState();
    // as it is saved: this is also created again when the page changes width, after it may have been unlocked
    _initiallyLocked = widget.fvBloc.featureValue.locked;
    _locked = widget.fvBloc.currentFeatureValue.locked;
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final palette = FeaturesPalette.of(context);
    final disabled =
        (!widget.environmentFeatureValue.roles.contains(RoleType.UNLOCK) &&
                _locked == true) ||
            _locked == false &&
                !widget.environmentFeatureValue.roles.contains(RoleType.LOCK);

    return Row(
      children: [
        IconButton.outlined(
          // no button to lock again what was locked and is being unlocked, as the server refuses a lock on what is
          // already locked
          tooltip: disabled || (_initiallyLocked && !_locked)
              ? null
              : (_locked ? l10n.clickToUnlock : l10n.clickToLock),
          icon: Icon(_locked ? Icons.lock_outline : Icons.lock_open,
              size: 20, color: _locked ? palette.lockedText : palette.onText),
          onPressed: disabled || (_initiallyLocked && !_locked)
              ? null
              : () {
                  setState(() {
                    _locked = !_locked;
                  });
                  widget.fvBloc.updateFeatureValueLockedStatus(_locked);
                },
        ),
        const SizedBox(width: 8.0),
        Flexible(
          child: Text(
            _locked ? l10n.featureIsLocked : l10n.featureIsUnlocked,
            style: Theme.of(context).textTheme.bodySmall?.copyWith(
                color: _locked ? palette.lockedText : palette.onText),
          ),
        ),
      ],
    );
  }
}
