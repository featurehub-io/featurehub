package io.featurehub.strategies.matchers;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A range of versions, as node-semver 7's Range with its default options (not loose, pre-releases not
 * included), which is what matchers.SEMANTIC_VERSION.range of the rollout-strategies spec means:
 * comparators (&lt;, &lt;=, &gt;, &gt;=, =) joined by spaces (AND) and || (OR), hyphen ranges
 * (1.2.3 - 2.3.4), x-ranges (1.x, 1.2.*, and partial versions: "1.2" is 1.2.x), tilde (~1.2.3) and caret
 * (^1.2.3). A pre-release version satisfies a range only if a comparator in the same set names a
 * pre-release of the same major.minor.patch.
 * <p>
 * This is a port of node-semver's classes/range.js and internal/re.js (ISC licence): each step, and each
 * regular expression, follows the JavaScript one so that ranges mean exactly what they mean in npm.
 */
public final class SemanticVersionRange {
  /** a range longer than this is not one: it keeps the regular expressions' work bounded */
  static final int MAX_RANGE_LENGTH = 1024;

  // JavaScript's \s is wider than Java's
  private static final String WS_CHARS =
    " \\t\\n\\x0B\\f\\r\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff";
  private static final String WS = "[" + WS_CHARS + "]";

  private static final String NUMERICIDENTIFIER = "0|[1-9]\\d*";
  private static final String NUMERICIDENTIFIERLOOSE = "\\d+";
  private static final String NONNUMERICIDENTIFIER = "\\d*[a-zA-Z-][a-zA-Z0-9-]*";
  private static final String MAINVERSION =
    "(" + NUMERICIDENTIFIER + ")\\.(" + NUMERICIDENTIFIER + ")\\.(" + NUMERICIDENTIFIER + ")";
  private static final String MAINVERSIONLOOSE =
    "(" + NUMERICIDENTIFIERLOOSE + ")\\.(" + NUMERICIDENTIFIERLOOSE + ")\\.(" + NUMERICIDENTIFIERLOOSE + ")";
  private static final String PRERELEASEIDENTIFIER = "(?:" + NONNUMERICIDENTIFIER + "|" + NUMERICIDENTIFIER + ")";
  private static final String PRERELEASEIDENTIFIERLOOSE =
    "(?:" + NONNUMERICIDENTIFIER + "|" + NUMERICIDENTIFIERLOOSE + ")";
  private static final String PRERELEASE =
    "(?:-(" + PRERELEASEIDENTIFIER + "(?:\\." + PRERELEASEIDENTIFIER + ")*))";
  private static final String PRERELEASELOOSE =
    "(?:-?(" + PRERELEASEIDENTIFIERLOOSE + "(?:\\." + PRERELEASEIDENTIFIERLOOSE + ")*))";
  private static final String BUILDIDENTIFIER = "[a-zA-Z0-9-]+";
  private static final String BUILD = "(?:\\+(" + BUILDIDENTIFIER + "(?:\\." + BUILDIDENTIFIER + ")*))";
  static final String FULLPLAIN = "v?" + MAINVERSION + PRERELEASE + "?" + BUILD + "?";
  private static final String LOOSEPLAIN = "[v=" + WS_CHARS + "]*" + MAINVERSIONLOOSE + PRERELEASELOOSE + "?" + BUILD + "?";
  private static final String GTLT = "((?:<|>)?=?)";
  private static final String XRANGEIDENTIFIER = NUMERICIDENTIFIER + "|x|X|\\*";
  private static final String XRANGEPLAIN = "[v=" + WS_CHARS + "]*(" + XRANGEIDENTIFIER + ")" +
    "(?:\\.(" + XRANGEIDENTIFIER + ")" +
    "(?:\\.(" + XRANGEIDENTIFIER + ")" +
    "(?:" + PRERELEASE + ")?" + BUILD + "?" +
    ")?)?";
  private static final String LONETILDE = "(?:~>?)";
  private static final String LONECARET = "(?:\\^)";

  private static final Pattern BUILD_RE = Pattern.compile(BUILD);
  private static final Pattern XRANGE = Pattern.compile("^" + GTLT + WS + "*" + XRANGEPLAIN + "$");
  private static final Pattern TILDETRIM = Pattern.compile("(" + WS + "*)" + LONETILDE + WS + "+");
  private static final Pattern TILDE = Pattern.compile("^" + LONETILDE + XRANGEPLAIN + "$");
  private static final Pattern CARETTRIM = Pattern.compile("(" + WS + "*)" + LONECARET + WS + "+");
  private static final Pattern CARET = Pattern.compile("^" + LONECARET + XRANGEPLAIN + "$");
  private static final Pattern COMPARATOR = Pattern.compile("^" + GTLT + WS + "*(" + FULLPLAIN + ")$|^$");
  private static final Pattern COMPARATORTRIM =
    Pattern.compile("(" + WS + "*)" + GTLT + WS + "*(" + LOOSEPLAIN + "|" + XRANGEPLAIN + ")");
  private static final Pattern HYPHENRANGE =
    Pattern.compile("^" + WS + "*(" + XRANGEPLAIN + ")" + WS + "+-" + WS + "+(" + XRANGEPLAIN + ")" + WS + "*$");
  private static final Pattern STAR = Pattern.compile("(<|>)?=?" + WS + "*\\*");
  private static final Pattern GTE0 = Pattern.compile("^" + WS + "*>=" + WS + "*0\\.0\\.0" + WS + "*$");
  private static final Pattern SPACES = Pattern.compile(WS + "+");
  private static final Pattern TRIM = Pattern.compile("^" + WS + "+|" + WS + "+$");

  private static final String NULL_SET = "<0.0.0-0";

  /** a comparator: an operator ("", "<", "<=", ">", ">=") and a version, or ANY (a null version) */
  private static final class Comparator {
    final String operator;
    final SemanticVersion semver;
    final String value;

    Comparator(String comp) {
      comp = String.join(" ", split(trim(comp)));

      Matcher m = COMPARATOR.matcher(comp);
      if (!m.matches()) {
        throw new IllegalArgumentException("Invalid comparator: " + comp);
      }

      String op = m.group(1) == null ? "" : m.group(1);
      operator = "=".equals(op) ? "" : op;

      if (m.group(2) == null || m.group(2).isEmpty()) {
        semver = null;
        value = "";
      } else {
        semver = SemanticVersion.parseStrict(m.group(2));
        if (semver == null) {
          throw new IllegalArgumentException("Invalid version: " + m.group(2));
        }
        value = operator + semver.version;
      }
    }

    boolean test(SemanticVersion version) {
      if (semver == null) {
        return true;
      }

      int c = version.compareTo(semver);

      switch (operator) {
        case "":
          return c == 0;
        case ">":
          return c > 0;
        case ">=":
          return c >= 0;
        case "<":
          return c < 0;
        case "<=":
          return c <= 0;
        default:
          throw new IllegalArgumentException("Invalid operator: " + operator);
      }
    }
  }

  /** OR of ANDs */
  private final List<List<Comparator>> set;

  private SemanticVersionRange(List<List<Comparator>> set) {
    this.set = set;
  }

  /**
   * @return the range, or null if the value is not one (node-semver's validRange is null)
   */
  public static SemanticVersionRange parse(String range) {
    if (range == null || range.length() > MAX_RANGE_LENGTH) {
      return null;
    }

    try {
      String raw = SPACES.matcher(trim(range)).replaceAll(" ");

      List<List<Comparator>> set = Arrays.stream(raw.split("\\|\\|", -1))
        .map(r -> parseRange(trim(r)))
        .filter(c -> !c.isEmpty())
        .collect(Collectors.toList());

      if (set.isEmpty()) {
        return null;
      }

      if (set.size() > 1) {
        List<Comparator> first = set.get(0);
        set = set.stream().filter(c -> !NULL_SET.equals(c.get(0).value)).collect(Collectors.toList());

        if (set.isEmpty()) {
          set = List.of(first);
        } else if (set.size() > 1) {
          for (List<Comparator> c : set) {
            if (c.size() == 1 && c.get(0).value.isEmpty()) {
              set = List.of(c);
              break;
            }
          }
        }
      }

      return new SemanticVersionRange(set);
    } catch (RuntimeException e) {
      return null;
    }
  }

  /**
   * @return true if the version satisfies the range
   */
  public boolean test(SemanticVersion version) {
    return version != null && set.stream().anyMatch(comparators -> testSet(comparators, version));
  }

  private static boolean testSet(List<Comparator> comparators, SemanticVersion version) {
    for (Comparator c : comparators) {
      if (!c.test(version)) {
        return false;
      }
    }

    if (version.isPrerelease()) {
      // a pre-release only satisfies a set that names a pre-release of its own major.minor.patch
      for (Comparator c : comparators) {
        if (c.semver != null && c.semver.isPrerelease() &&
          c.semver.major == version.major && c.semver.minor == version.minor && c.semver.patch == version.patch) {
          return true;
        }
      }

      return false;
    }

    return true;
  }

  private static List<Comparator> parseRange(String range) {
    range = BUILD_RE.matcher(range).replaceAll("");
    range = replace(HYPHENRANGE, range, SemanticVersionRange::hyphenReplace);
    range = COMPARATORTRIM.matcher(range).replaceAll("$1$2$3");
    range = TILDETRIM.matcher(range).replaceAll("$1~");
    range = CARETTRIM.matcher(range).replaceAll("$1^");

    String comps = Arrays.stream(range.split(" ", -1))
      .map(SemanticVersionRange::parseComparator)
      .collect(Collectors.joining(" "));

    Map<String, Comparator> rangeMap = new LinkedHashMap<>();

    for (String comp : split(comps)) {
      Comparator c = new Comparator(GTE0.matcher(trim(comp)).replaceFirst(""));

      if (NULL_SET.equals(c.value)) {
        return List.of(c);
      }

      rangeMap.put(c.value, c);
    }

    if (rangeMap.size() > 1) {
      rangeMap.remove("");
    }

    return new ArrayList<>(rangeMap.values());
  }

  private static String parseComparator(String comp) {
    comp = BUILD_RE.matcher(comp).replaceFirst("");
    comp = eachOf(trim(comp), c -> replace(CARET, c, SemanticVersionRange::caretReplace));
    comp = eachOf(trim(comp), c -> replace(TILDE, c, SemanticVersionRange::tildeReplace));
    comp = eachOf(comp, c -> replace(XRANGE, trim(c), m -> xRangeReplace(m, trim(c))));
    return STAR.matcher(trim(comp)).replaceFirst("");
  }

  private static String tildeReplace(Matcher r) {
    String M = r.group(1), m = r.group(2), p = r.group(3), pr = r.group(4);

    if (isX(M)) {
      return "";
    } else if (isX(m)) {
      return ">=" + M + ".0.0 <" + inc(M) + ".0.0-0";
    } else if (isX(p)) {
      return ">=" + M + "." + m + ".0 <" + M + "." + inc(m) + ".0-0";
    } else if (pr != null && !pr.isEmpty()) {
      return ">=" + M + "." + m + "." + p + "-" + pr + " <" + M + "." + inc(m) + ".0-0";
    } else {
      return ">=" + M + "." + m + "." + p + " <" + M + "." + inc(m) + ".0-0";
    }
  }

  private static String caretReplace(Matcher r) {
    String M = r.group(1), m = r.group(2), p = r.group(3), pr = r.group(4);

    if (isX(M)) {
      return "";
    } else if (isX(m)) {
      return ">=" + M + ".0.0 <" + inc(M) + ".0.0-0";
    } else if (isX(p)) {
      if ("0".equals(M)) {
        return ">=" + M + "." + m + ".0 <" + M + "." + inc(m) + ".0-0";
      }
      return ">=" + M + "." + m + ".0 <" + inc(M) + ".0.0-0";
    } else if (pr != null && !pr.isEmpty()) {
      if ("0".equals(M)) {
        if ("0".equals(m)) {
          return ">=" + M + "." + m + "." + p + "-" + pr + " <" + M + "." + m + "." + inc(p) + "-0";
        }
        return ">=" + M + "." + m + "." + p + "-" + pr + " <" + M + "." + inc(m) + ".0-0";
      }
      return ">=" + M + "." + m + "." + p + "-" + pr + " <" + inc(M) + ".0.0-0";
    } else {
      if ("0".equals(M)) {
        if ("0".equals(m)) {
          return ">=" + M + "." + m + "." + p + " <" + M + "." + m + "." + inc(p) + "-0";
        }
        return ">=" + M + "." + m + "." + p + " <" + M + "." + inc(m) + ".0-0";
      }
      return ">=" + M + "." + m + "." + p + " <" + inc(M) + ".0.0-0";
    }
  }

  private static String xRangeReplace(Matcher r, String comp) {
    String ret = r.group(0);
    String gtlt = r.group(1) == null ? "" : r.group(1);
    String M = r.group(2), m = r.group(3), p = r.group(4);

    if ((isX(M) && !isX(m)) || (isX(m) && p != null && !p.isEmpty() && !isX(p))) {
      return comp; // an x before a number (x.1, 1.x.2) is not an x-range
    }

    boolean xM = isX(M);
    boolean xm = xM || isX(m);
    boolean xp = xm || isX(p);

    if ("=".equals(gtlt) && xp) {
      gtlt = "";
    }

    String pr = "";

    if (xM) {
      return (">".equals(gtlt) || "<".equals(gtlt)) ? NULL_SET : "*";
    } else if (!gtlt.isEmpty() && xp) {
      if (xm) {
        m = "0";
      }
      p = "0";

      if (">".equals(gtlt)) {
        gtlt = ">=";
        if (xm) {
          M = inc(M);
          m = "0";
        } else {
          m = inc(m);
        }
        p = "0";
      } else if ("<=".equals(gtlt)) {
        gtlt = "<";
        if (xm) {
          M = inc(M);
        } else {
          m = inc(m);
        }
      }

      if ("<".equals(gtlt)) {
        pr = "-0";
      }

      return gtlt + M + "." + m + "." + p + pr;
    } else if (xm) {
      return ">=" + M + ".0.0 <" + inc(M) + ".0.0-0";
    } else if (xp) {
      return ">=" + M + "." + m + ".0 <" + M + "." + inc(m) + ".0-0";
    }

    return ret;
  }

  private static String hyphenReplace(Matcher r) {
    String from = r.group(1), fM = r.group(2), fm = r.group(3), fp = r.group(4), fpr = r.group(5);
    String to = r.group(7), tM = r.group(8), tm = r.group(9), tp = r.group(10), tpr = r.group(11);

    if (isX(fM)) {
      from = "";
    } else if (isX(fm)) {
      from = ">=" + fM + ".0.0";
    } else if (isX(fp)) {
      from = ">=" + fM + "." + fm + ".0";
    } else {
      from = ">=" + from;
    }

    if (isX(tM)) {
      to = "";
    } else if (isX(tm)) {
      to = "<" + inc(tM) + ".0.0-0";
    } else if (isX(tp)) {
      to = "<" + tM + "." + inc(tm) + ".0-0";
    } else if (tpr != null && !tpr.isEmpty()) {
      to = "<=" + tM + "." + tm + "." + tp + "-" + tpr;
    } else {
      to = "<=" + to;
    }

    return trim(from + " " + to);
  }

  private static boolean isX(String id) {
    return id == null || id.isEmpty() || id.equalsIgnoreCase("x") || id.equals("*");
  }

  /** JavaScript's +n + 1 */
  private static String inc(String n) {
    BigInteger next = new BigInteger(n).add(BigInteger.ONE);
    // past 2^53 JavaScript's number is not exact, and the version it makes is not a valid one anyway
    if (next.compareTo(BigInteger.valueOf(SemanticVersion.MAX_SAFE_INTEGER)) > 0) {
      throw new IllegalArgumentException("version number too large");
    }
    return next.toString();
  }

  /** JavaScript's string.replace(re, fn) for a regular expression that matches the whole string or not at all */
  private static String replace(Pattern pattern, String s, Function<Matcher, String> fn) {
    Matcher m = pattern.matcher(s);
    return m.matches() ? fn.apply(m) : s;
  }

  /** split on whitespace, map each, join with a space */
  private static String eachOf(String s, Function<String, String> fn) {
    return split(s).stream().map(fn).collect(Collectors.joining(" "));
  }

  /** JavaScript's s.split(/\s+/) */
  private static List<String> split(String s) {
    return Arrays.asList(SPACES.split(s, -1));
  }

  /** JavaScript's s.trim() */
  static String trim(String s) {
    return TRIM.matcher(s).replaceAll("");
  }
}
