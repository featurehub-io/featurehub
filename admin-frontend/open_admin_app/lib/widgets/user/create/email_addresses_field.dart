import 'dart:math';

import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// Collects email addresses: each becomes a chip once a space, comma or line end follows it, so a list of them can be
/// pasted, also one from a mail program (`Name <name@example.com>`).
class EmailAddressesController extends ChangeNotifier {
  final text = TextEditingController();
  final _addresses = <String>{};
  bool _wrong = false;

  /// what was in the field before it last changed
  String _before = '';

  List<String> get addresses => List.unmodifiable(_addresses);

  /// whether what is still in the field isn't an address
  bool get wrong => _wrong;

  /// whether anything has been entered
  bool get isEmpty => _addresses.isEmpty && text.text.trim().isEmpty;

  static final _between = RegExp(r'[\s,;]+');
  static final _named = RegExp(r'(?:"[^"\n]*"|[^",;\n<])*<([^<>]*)>');

  /// a name in quotes, which may have a comma, or as much of one as there is
  static final _quoted = RegExp(r'"[^"\n]*"?');

  void typed(String typed) {
    _wrong = false;
    final ended = _ends.hasMatch(_entered(_before, typed));
    _before = typed;
    // a letter never finishes an address, as "ling@omu.co" may be the start of "ling@omu.com"
    if (ended && typed.contains(_between) && !_typingName(typed)) {
      finish();
    } else {
      notifyListeners();
    }
  }

  /// what finishes an address
  static final _ends = RegExp(r'[\s,;>]');

  /// what was typed or pasted to make [before] into [now], wherever in it that was
  static String _entered(String before, String now) {
    final shortest = min(before.length, now.length);
    var start = 0;
    while (start < shortest && before[start] == now[start]) {
      start++;
    }
    var end = 0;
    while (end < shortest - start && before[before.length - 1 - end] == now[now.length - 1 - end]) {
      end++;
    }
    return now.substring(start, now.length - end);
  }

  /// "Amara Okafor <amara@exam" isn't finished until the bracket is closed, and "Amara " may be the start of that
  static bool _typingName(String typed) {
    if (typed.lastIndexOf('<') > typed.lastIndexOf('>')) return true;
    return !typed.replaceAll(_quoted, '').contains(RegExp(r'[@,;\n]'));
  }

  /// Takes what is in the field. Whether there was nothing wrong with it: what isn't an address stays there.
  bool finish() {
    final left = <String>[];
    final pieces = text.text.replaceAllMapped(_named, (m) => ' ${m[1]} ').split(_between);
    for (final piece in pieces.where((p) => p.isNotEmpty)) {
      if (validateEmail(piece)) {
        // as the server keeps them, so the same one isn't added twice
        _addresses.add(piece.toLowerCase());
      } else {
        left.add(piece);
      }
    }
    _wrong = left.isNotEmpty;
    text.value = TextEditingValue(
        text: left.join(' '), selection: TextSelection.collapsed(offset: left.join(' ').length));
    _before = text.text;
    notifyListeners();
    return !_wrong;
  }

  void remove(String address) {
    _addresses.remove(address);
    notifyListeners();
  }

  void clear() {
    _addresses.clear();
    text.clear();
    _before = '';
    _wrong = false;
    notifyListeners();
  }

  @override
  void dispose() {
    text.dispose();
    super.dispose();
  }
}

class EmailAddressesField extends StatelessWidget {
  final EmailAddressesController controller;
  final bool enabled;

  const EmailAddressesField({super.key, required this.controller, this.enabled = true});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return ListenableBuilder(
      listenable: controller,
      builder: (context, _) => Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: FHSpace.small, children: [
        if (controller.addresses.isNotEmpty)
          Wrap(spacing: FHSpace.small, runSpacing: FHSpace.small, children: [
            for (final address in controller.addresses)
              InputChip(
                label: Text(address),
                deleteButtonTooltipMessage: l10n.membersRemoveNamed(address),
                onDeleted: enabled ? () => controller.remove(address) : null,
              ),
          ]),
        FHTestId('add-people-emails',
            child: TextField(
              controller: controller.text,
              enabled: enabled,
              autofocus: true,
              // more than one line, or the ends of the lines in a pasted list would be lost
              minLines: 1,
              maxLines: 4,
              keyboardType: TextInputType.multiline,
              onChanged: controller.typed,
              decoration: InputDecoration(
                labelText: l10n.addPeopleEmails,
                errorText: controller.wrong ? l10n.addPeopleNotAnEmail : null,
              ),
            )),
      ]),
    );
  }
}
