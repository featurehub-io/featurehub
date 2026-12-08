package io.featurehub.strategies.matchers;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A SemVer 2.0.0 version (https://semver.org), ordered by its precedence (section 11): major, minor and
 * patch numerically, a pre-release lower than its release, pre-release identifiers one by one (numeric
 * ones numerically and lower than alphanumeric ones), build metadata ignored.
 * <p>
 * It is node-semver 7's SemVer class with its default options, which the rollout-strategies spec's ranges
 * (and its golden fixture) are defined by; {@link SemanticVersionRange} is its Range.
 */
public final class SemanticVersion implements Comparable<SemanticVersion> {
  static final long MAX_SAFE_INTEGER = 9007199254740991L;
  static final int MAX_LENGTH = 256;

  /**
   * matchers.SEMANTIC_VERSION.version of the spec: SemVer with an optional leading "v" and an optional
   * minor and patch ("2" and "2.0" are 2.0.0); a pre-release or build needs all three.
   */
  private static final Pattern FEATUREHUB_VERSION = Pattern.compile(
    "^v?(0|[1-9]\\d*)(?:\\.(0|[1-9]\\d*)(?:\\.(0|[1-9]\\d*)(-[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*+)?" +
      "(\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*+)?)?)?$");

  private static final Pattern FULL = Pattern.compile("^" + SemanticVersionRange.FULLPLAIN + "$");
  private static final Pattern NUMERIC = Pattern.compile("^[0-9]+$");

  final long major;
  final long minor;
  final long patch;
  /** each identifier a Long if it is a number below MAX_SAFE_INTEGER, else a String */
  final List<Object> prerelease;
  /** major.minor.patch[-prerelease]: two versions with the same one have the same precedence */
  final String version;

  private SemanticVersion(long major, long minor, long patch, List<Object> prerelease) {
    this.major = major;
    this.minor = minor;
    this.patch = patch;
    this.prerelease = prerelease;

    String v = major + "." + minor + "." + patch;
    if (!prerelease.isEmpty()) {
      v += "-" + prerelease.stream().map(Object::toString).collect(Collectors.joining("."));
    }
    this.version = v;
  }

  /**
   * A version as the rollout-strategies spec reads one (matchers.SEMANTIC_VERSION.version).
   *
   * @return the version, or null if the value is not one ("1.2.3.4", "01.2.3", " 1.2.3", "1.2.x", "")
   */
  public static SemanticVersion parse(String value) {
    // the supplied value comes from the client: check its length before the regex, whose repeated groups
    // would otherwise recurse once per pre-release identifier (node-semver checks it first too)
    if (value == null || value.length() > MAX_LENGTH) {
      return null;
    }

    Matcher m = FEATUREHUB_VERSION.matcher(value);

    if (!m.matches()) {
      return null;
    }

    return parseStrict(m.group(1) + "." + orZero(m.group(2)) + "." + orZero(m.group(3)) +
      orEmpty(m.group(4)) + orEmpty(m.group(5)));
  }

  private static String orZero(String s) {
    return s == null ? "0" : s;
  }

  private static String orEmpty(String s) {
    return s == null ? "" : s;
  }

  /**
   * node-semver's strict SemVer parse: MAJOR.MINOR.PATCH[-PRERELEASE][+BUILD], an optional "v", trimmed.
   *
   * @return the version, or null if it is not one
   */
  static SemanticVersion parseStrict(String value) {
    if (value == null || value.length() > MAX_LENGTH) {
      return null;
    }

    Matcher m = FULL.matcher(SemanticVersionRange.trim(value));

    if (!m.matches()) {
      return null;
    }

    Long major = safe(m.group(1));
    Long minor = safe(m.group(2));
    Long patch = safe(m.group(3));

    if (major == null || minor == null || patch == null) {
      return null;
    }

    List<Object> prerelease = new ArrayList<>();

    if (m.group(4) != null) {
      for (String id : m.group(4).split("\\.")) {
        Long n = NUMERIC.matcher(id).matches() ? safe(id) : null;
        prerelease.add(n != null && n < MAX_SAFE_INTEGER ? (Object) n : id);
      }
    }

    return new SemanticVersion(major, minor, patch, Collections.unmodifiableList(prerelease));
  }

  /** @return the number, or null if it is above MAX_SAFE_INTEGER (node-semver throws) */
  private static Long safe(String digits) {
    BigInteger n = new BigInteger(digits);
    return n.compareTo(BigInteger.valueOf(MAX_SAFE_INTEGER)) > 0 ? null : n.longValue();
  }

  boolean isPrerelease() {
    return !prerelease.isEmpty();
  }

  @Override
  public int compareTo(SemanticVersion other) {
    if (version.equals(other.version)) {
      return 0;
    }

    int main = Long.compare(major, other.major);
    if (main == 0) {
      main = Long.compare(minor, other.minor);
    }
    if (main == 0) {
      main = Long.compare(patch, other.patch);
    }

    return main != 0 ? main : comparePrerelease(other);
  }

  private int comparePrerelease(SemanticVersion other) {
    if (isPrerelease() && !other.isPrerelease()) {
      return -1;
    }
    if (!isPrerelease() && other.isPrerelease()) {
      return 1;
    }

    for (int i = 0; ; i++) {
      Object a = i < prerelease.size() ? prerelease.get(i) : null;
      Object b = i < other.prerelease.size() ? other.prerelease.get(i) : null;

      if (a == null && b == null) {
        return 0;
      }
      if (b == null) {
        return 1;
      }
      if (a == null) {
        return -1;
      }
      if (!a.equals(b)) {
        return compareIdentifiers(a, b);
      }
    }
  }

  private static int compareIdentifiers(Object a, Object b) {
    if (a instanceof Long && b instanceof Long) {
      return Long.compare((Long) a, (Long) b);
    }

    String as = a.toString();
    String bs = b.toString();
    boolean anum = NUMERIC.matcher(as).matches();
    boolean bnum = NUMERIC.matcher(bs).matches();

    if (anum && bnum) {
      return new BigInteger(as).compareTo(new BigInteger(bs));
    }
    if (anum) {
      return -1;
    }
    if (bnum) {
      return 1;
    }

    return Integer.signum(as.compareTo(bs));
  }

  @Override
  public boolean equals(Object o) {
    return o instanceof SemanticVersion && version.equals(((SemanticVersion) o).version);
  }

  @Override
  public int hashCode() {
    return version.hashCode();
  }

  @Override
  public String toString() {
    return version;
  }
}
