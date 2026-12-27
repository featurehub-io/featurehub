/// an ISO-8601 duration of days, hours, minutes and seconds, as the server reads them (Java's Duration.parse: P1D,
/// PT8H, PT30M, P1DT12H, PT300S). Each number may have a sign, as may the whole of it (+PT30M, PT1H-30M)
final _iso =
    RegExp(r'^([-+]?)P(?:([-+]?\d+)D)?(?:T(?:([-+]?\d+)H)?(?:([-+]?\d+)M)?(?:([-+]?\d+)(?:[.,]\d{0,9})?S)?)?$');

/// what a length of time is given in
enum McpDurationUnit {
  minutes(60),
  hours(3600),
  days(86400);

  final int seconds;

  const McpDurationUnit(this.seconds);
}

/// the length of a stored duration in whole seconds, or null when it isn't one
int? mcpDurationSeconds(Object? stored) {
  final text = stored?.toString().trim().toUpperCase() ?? '';
  final match = _iso.firstMatch(text);
  if (match == null || text.endsWith('P') || text.endsWith('T')) return null;
  int part(int group) => int.parse(match.group(group) ?? '0');
  final seconds = part(2) * 86400 + part(3) * 3600 + part(4) * 60 + part(5);
  return match.group(1) == '-' ? -seconds : seconds;
}

/// A length of time as a person gives it: a number of minutes, hours or days
class McpDurationInput {
  final String amount;
  final McpDurationUnit unit;

  const McpDurationInput(this.amount, this.unit);

  /// [stored] in the largest unit that gives a whole number (P1DT12H is 36 hours). One with odd seconds, which only the
  /// API can have set, is shown to the nearest minute, and stays as it is unless it is changed
  factory McpDurationInput.of(Object? stored) {
    final seconds = mcpDurationSeconds(stored);
    if (seconds == null) return const McpDurationInput('', McpDurationUnit.minutes);
    for (final unit in McpDurationUnit.values.reversed) {
      if (seconds > 0 && seconds % unit.seconds == 0) return McpDurationInput('${seconds ~/ unit.seconds}', unit);
    }
    return McpDurationInput('${(seconds / 60).round()}', McpDurationUnit.minutes);
  }

  int? get seconds {
    final number = int.tryParse(amount.trim());
    return number == null || number <= 0 ? null : number * unit.seconds;
  }

  /// whether it is a length from [shortest] to [longest]
  bool within(Duration shortest, Duration longest) {
    final length = seconds;
    return length != null && length >= shortest.inSeconds && length <= longest.inSeconds;
  }

  /// The value to save: [stored] itself when this is what it is shown as, as a setting only counts as changed (and is
  /// sent) when its value isn't the one it was
  Object? value(Object? stored) {
    final shown = McpDurationInput.of(stored);
    if (seconds == shown.seconds) return stored;
    final number = int.tryParse(amount.trim());
    return switch (unit) {
      McpDurationUnit.days => 'P${number}D',
      McpDurationUnit.hours => 'PT${number}H',
      McpDurationUnit.minutes => 'PT${number}M',
    };
  }
}
