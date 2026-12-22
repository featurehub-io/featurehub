/// A FeatureHub version: major.minor.patch, optionally a release candidate (-RC, or -RC with a number).
class FeatureHubVersion implements Comparable<FeatureHubVersion> {
  final int major;
  final int minor;
  final int patch;

  /// null for a release; the RC's number for a release candidate, with -RC on its own counting as 0
  final int? releaseCandidate;

  const FeatureHubVersion(this.major, this.minor, this.patch,
      [this.releaseCandidate]);

  static final _pattern =
      RegExp(r'^v?(\d+)\.(\d+)\.(\d+)(?:-RC(\d*))?$', caseSensitive: false);

  /// the version [text] names, or null if it isn't one (such as "main" for a local build)
  static FeatureHubVersion? tryParse(String? text) {
    final match = _pattern.firstMatch(text?.trim() ?? '');
    if (match == null) return null;
    final rc = match.group(4);
    return FeatureHubVersion(
        int.parse(match.group(1)!),
        int.parse(match.group(2)!),
        int.parse(match.group(3)!),
        rc == null ? null : (rc.isEmpty ? 0 : int.parse(rc)));
  }

  /// A release comes after all of its release candidates, and they come after the version before it:
  /// 1.11.0 < 1.12.0-RC < 1.12.0-RC1 < 1.12.0-RC2 < 1.12.0 < 1.12.1-RC
  @override
  int compareTo(FeatureHubVersion other) {
    for (final diff in [
      major - other.major,
      minor - other.minor,
      patch - other.patch
    ]) {
      if (diff != 0) return diff;
    }
    if (releaseCandidate == other.releaseCandidate) return 0;
    if (releaseCandidate == null) return 1;
    if (other.releaseCandidate == null) return -1;
    return releaseCandidate! - other.releaseCandidate!;
  }

  bool operator >(FeatureHubVersion other) => compareTo(other) > 0;

  bool operator <(FeatureHubVersion other) => compareTo(other) < 0;
}

/// Whether [latest] (the newest release) is newer than [running], so there is something to upgrade to. A version
/// that can't be read, such as a local build's "main", is never offered an upgrade.
bool isNewerVersion(String? latest, String running) {
  final latestVersion = FeatureHubVersion.tryParse(latest);
  final runningVersion = FeatureHubVersion.tryParse(running);
  return latestVersion != null &&
      runningVersion != null &&
      latestVersion > runningVersion;
}
