package io.featurehub.strategies.regex;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * rollout-strategies.yaml matchers.regex: a strategy's pattern is JavaScript's, with no flags, and this writes it for
 * Java's engine, which reads many things differently (matchers.regex_vectors). For example [^] is any character and []
 * none; \s and \S are JavaScript's white space; . excludes only \n, \r, U+2028 and U+2029; \b is ASCII; $ is the
 * end of the text only; an escaped letter that means nothing in JavaScript (\Z, \a, \h, \Q, \p) is the letter; a {
 * that starts no quantifier is itself; in a class, a hyphen next to a class escape is itself, and [ and && are
 * themselves; a back reference to a group that took no part in the match matches nothing, where Java's fails. What
 * JavaScript rejects (a possessive quantifier, inline flags, an atomic group, a range out of order, an unclosed group)
 * gives null, and never matches.
 * <p>
 * Known differences that are left:
 * <ul>
 * <li>Java reads an emoji (a surrogate pair) as one character, and JavaScript without flags as two.</li>
 * <li>In a look-behind, Java can run one unlimited repeat of a character, (?&lt;=a+) or (?&lt;=@[a-z]+\.), but not
 * two, nor a repeated group, a lazy repeat, {n,} or a back reference, nor one in a look-behind that also has a | or
 * another repeat of a varying count, as (?&lt;=a|bc+), (?&lt;=@[a-z]+|#) or (?&lt;=a{1,3}b*) have. It refuses some of
 * those, and gives the wrong answer for the rest, so all of them are refused here and never match.</li>
 * <li>JavaScript reads a look-behind from right to left, and Java from left to right, so a group in one can hold
 * different text in each: b in one and a in the other for (?&lt;=(\w){2})c on abc. So a back reference to a group in a
 * look-behind that has a |, a repeat of a varying count or a repeated group is refused, wherever the reference is, as is
 * any back reference written in a look-behind, even in a look-ahead in it. These never match.</li>
 * <li>JavaScript forgets what a group matched at each repetition of what is around it, and when an alternative with it
 * fails; Java can keep it, so a back reference to such a group, as in (?:(a)|b)*\1 or (?=(a)?)\1, can differ.</li>
 * <li>What only the newest JavaScript engines accept never matches: (?i:a), and two groups of the same name.</li>
 * </ul>
 */
public final class JsRegex {
  private JsRegex() {}

  // JavaScript's white space and line terminators, written for use inside a Java class
  static final String SPACES =
    "\\t\\n\\x0B\\f\\r \\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff";
  /** a character Java's identifiers allow and JavaScript's don't */
  private static final int VERTICAL_TILDE = 0x2E2F;
  private static final String WORD = "A-Za-z0-9_";
  private static final String BOUNDARY =
    "(?:(?<=[" + WORD + "])(?![" + WORD + "])|(?<![" + WORD + "])(?=[" + WORD + "]))";
  private static final String NOT_BOUNDARY =
    "(?:(?<=[" + WORD + "])(?=[" + WORD + "])|(?<![" + WORD + "])(?![" + WORD + "]))";
  // an escape in a group's name: a surrogate pair, one character, or a code point in braces
  private static final Pattern NAME_ESCAPE = Pattern.compile(
    "\\\\u([dD][89abAB][0-9a-fA-F]{2})\\\\u([dD][c-fC-F][0-9a-fA-F]{2})|" +
      "\\\\u([0-9a-fA-F]{4})|\\\\u\\{0*([0-9a-fA-F]{1,6})\\}");
  // (?i:, (?-s: and the like, which only the newest engines accept
  private static final Pattern MODIFIERS = Pattern.compile("\\(\\?([ims]*+)(?:-([ims]*+))?(?<!\\(\\?):");
  private static final String ANY_BUT_LINE_END = "[^\\n\\r\\u2028\\u2029]";

  private static final class Invalid extends RuntimeException {
    Invalid() {
      super(null, null, false, false);
    }
  }

  /**
   * The admin app's save check uses this as well as Edge, so that it checks the pattern Edge will run.
   *
   * @return the pattern compiled, or null if JavaScript rejects it or Java can't run it: it then never matches
   */
  public static Pattern compile(String pattern) {
    final String java = toJava(pattern);

    try {
      return java == null ? null : Pattern.compile(java);
    } catch (PatternSyntaxException e) {
      return null;
    }
  }

  /**
   * Whether some JavaScript engine accepts the pattern, so an SDK may run it, even where {@link #compile} gives null
   * because of one of the known differences.
   */
  public static boolean isJavaScript(String pattern) {
    return toJava(pattern, true) != null;
  }

  /**
   * For finding out how long a pattern takes, and not what it matches: a pattern that does about the work JavaScript's
   * engine would for {@code pattern}, including one {@link #compile} refuses because of a known difference. Java limits
   * what it runs in a look-behind, and reads it from left to right, so a look-behind is written as its mirror image in
   * a look-ahead: (?&lt;=ba*) as (?=a*b). On a run of one character that is the work of reading it from right to left.
   *
   * @return the pattern compiled, or null if JavaScript rejects it, or Java can't compile it (a count over its limit)
   */
  public static Pattern compileForTiming(String pattern) {
    final String java = toJava(pattern, true);

    try {
      return java == null ? null : Pattern.compile(java);
    } catch (PatternSyntaxException e) {
      return null;
    }
  }

  /** @return a group's name as written, (?&lt;&#92;u0061&gt;), with its escapes read, a, or null if JavaScript rejects it */
  public static String groupName(String written) {
    try {
      return Translator.name(written);
    } catch (Invalid e) {
      return null;
    }
  }

  /** @return the pattern for Java, or null if JavaScript rejects it or Java can't run it */
  static String toJava(String pattern) {
    return toJava(pattern, false);
  }

  /** @param timing whether it is for {@link #compileForTiming}: then only what JavaScript rejects gives null */
  private static String toJava(String pattern, boolean timing) {
    try {
      return new Translator(pattern, timing).translate();
    } catch (Invalid e) {
      return null;
    }
  }

  private enum Group { PLAIN, LOOKAHEAD, LOOKBEHIND }

  /** a group that is open, with its number in the pattern and in Java's if it is a capturing one, otherwise 0 */
  private static final class Open {
    final Group kind;
    final int number;
    final int javaNumber;
    // a look-behind with an unlimited repeat in it
    boolean unlimited;
    // a look-behind with a | in it, and how many repeats of a varying count it has (?, *, +, {n,m})
    boolean alternation;
    int varying;
    // a look-behind with a repeated group in it, whatever the count
    boolean repeatedGroup;
    // a negative look-ahead or look-behind
    boolean negative;
    // how many capturing groups had been opened before this one
    final int openedBefore;
    // for timing, in a look-behind: where each term of the alternative being written starts, to write them in reverse
    List<Integer> terms;

    Open(Group kind, int number, int javaNumber, int openedBefore) {
      this.openedBefore = openedBefore;
      this.kind = kind;
      this.number = number;
      this.javaNumber = javaNumber;
    }
  }

  private static final class Translator {
    private final String p;
    // see compileForTiming: the known differences are let through
    private final boolean timing;
    private final StringBuilder out = new StringBuilder();
    // how many capturing groups there are, and the number of each named one
    private final int captures;
    private final Map<String, Integer> names = new HashMap<>();
    private final boolean named;
    // whether anything refers back to a group: only then does a group need the marker described at openCapture
    private final boolean backreferences;
    // the number each of the pattern's groups has in the Java pattern, and that of its marker, once it is closed
    private final Map<Integer, Integer> closed = new HashMap<>();
    private final Map<Integer, Integer> markers = new HashMap<>();
    // the groups that can hold different text in Java and JavaScript: see the known differences
    private final Set<Integer> captureDiffers = new HashSet<>();
    // the groups in a negative look-around that is closed: a back reference to one matches nothing
    private final Set<Integer> alwaysEmpty = new HashSet<>();
    private final Deque<Open> groups = new ArrayDeque<>();
    private int opened;
    private int javaGroups;
    private int i;
    // the last thing written can take a quantifier
    private boolean quantifiable;
    // the last thing written was a quantifier, and whether it has been made lazy
    private boolean afterQuantifier;
    private boolean lazy;
    // the last quantifier written has no upper limit
    private boolean unlimited;
    // for timing, a back reference: whether its group is before it is only known when everything is written
    private static final Pattern TIMED_REFERENCE = Pattern.compile("\\(\\?:\\\\k<g(\\d+)>\\|\\(\\?!\\\\k<m\\1>\\)\\)");

    Translator(String p, boolean timing) {
      this.p = p;
      this.timing = timing;
      int count = 0;
      boolean hasEscapedDigit = false;
      boolean inClass = false;

      for (int k = 0; k < p.length(); k++) {
        final char c = p.charAt(k);

        if (c == '\\') {
          k++;
          hasEscapedDigit |= !inClass && k < p.length() && p.charAt(k) >= '1' && p.charAt(k) <= '9';
        } else if (inClass) {
          inClass = c != ']';
        } else if (c == '[') {
          inClass = true;
        } else if (c == '(') {
          if (!p.startsWith("(?", k)) {
            count++;
          } else if (p.startsWith("(?<", k) && !p.startsWith("(?<=", k) && !p.startsWith("(?<!", k)) {
            count++;

            final int close = p.indexOf('>', k + 3);

            if (close < 0) {
              throw new Invalid();
            }

            final String name = name(p.substring(k + 3, close));

            if (names.put(name, count) != null && !(timing && inOtherAlternatives(name, close))) {
              throw new Invalid();
            }
          }
        }
      }

      this.captures = count;
      this.named = !names.isEmpty();
      this.backreferences = named || hasEscapedDigit;
    }

    /**
     * The newest engines accept a name again if every other group with it is in another alternative:
     * (?&lt;a&gt;x)|(?&lt;a&gt;y), but not (?&lt;a&gt;x)(?&lt;a&gt;y).
     *
     * @param end where the name of the group just read ends
     */
    private boolean inOtherAlternatives(String name, int end) {
      // the groups open at each place, outermost first, each with its start and which of its alternatives it is in
      final List<int[]> open = new ArrayList<>();
      final List<List<int[]>> same = new ArrayList<>();
      open.add(new int[] { -1, 0 });
      boolean inClass = false;

      for (int k = 0; k <= end; k++) {
        final char c = p.charAt(k);

        if (c == '\\') {
          k++;
        } else if (inClass) {
          inClass = c != ']';
        } else if (c == '[') {
          inClass = true;
        } else if (c == '|') {
          open.get(open.size() - 1)[1]++;
        } else if (c == ')') {
          if (open.size() == 1) {
            throw new Invalid();
          }
          open.remove(open.size() - 1);
        } else if (c == '(') {
          if (p.startsWith("(?<", k) && !p.startsWith("(?<=", k) && !p.startsWith("(?<!", k)) {
            final int close = p.indexOf('>', k + 3);

            if (name(p.substring(k + 3, close)).equals(name)) {
              final List<int[]> path = new ArrayList<>();
              open.forEach(group -> path.add(group.clone()));
              same.add(path);
            }
          }
          open.add(new int[] { k, 0 });
        }
      }

      final List<int[]> last = same.remove(same.size() - 1);
      return same.stream().allMatch(path -> alternatives(path, last));
    }

    // whether two places are in different alternatives of a group both are in
    private static boolean alternatives(List<int[]> a, List<int[]> b) {
      for (int k = 0; k < Math.min(a.size(), b.size()) && a.get(k)[0] == b.get(k)[0]; k++) {
        if (a.get(k)[1] != b.get(k)[1]) {
          return true;
        }
      }

      return false;
    }

    String translate() {

      while (i < p.length()) {
        final char c = p.charAt(i);

        switch (c) {
          case '*':
          case '+':
          case '?':
            quantifier(String.valueOf(c));
            i++;
            continue;
          case '{': {
            final int end = quantifierEnd();

            if (end > 0) {
              quantifier(p.substring(i, end));
              i = end;
              continue;
            }

            atom("\\{");
            i++;
            continue;
          }
          case '\\':
            escape();
            continue;
          case '[':
            characterClass();
            continue;
          case '(':
            groups.push(openGroup());
            continue;
          case ')':
            if (groups.isEmpty()) {
              throw new Invalid();
            }

            final Open group = groups.pop();
            if (group.kind == Group.LOOKBEHIND && group.unlimited && (group.alternation || group.varying > 1)) {
              knownDifference();
            }
            reverseTerms(group);
            if (group.negative) {
              // JavaScript forgets what matched in a negative look-around, where Java can keep it
              for (int n = group.openedBefore + 1; n <= opened; n++) {
                alwaysEmpty.add(n);
              }
            } else if (group.kind == Group.LOOKBEHIND && (group.alternation || group.varying > 0 || group.repeatedGroup)) {
              for (int n = group.openedBefore + 1; n <= opened; n++) {
                captureDiffers.add(n);
              }
            }
            closeGroup(group);
            i++;
            // a lookahead may take a quantifier (Annex B), a lookbehind may not
            mark(group.kind != Group.LOOKBEHIND);
            continue;
          case '.':
            atom(ANY_BUT_LINE_END);
            i++;
            continue;
          case '$':
            out.append(term() ? "^" : "\\z");
            i++;
            mark(false);
            continue;
          case '|':
            final Open alternative = lookbehind();
            if (alternative != null) {
              alternative.alternation = true;
            }
            reverseTerms(groups.peek());
            out.append(c);
            i++;
            mark(false);
            continue;
          case '^':
            out.append(term() ? "\\z" : "^");
            i++;
            mark(false);
            continue;
          default:
            atom(literal(c));
            i++;
        }
      }

      if (!groups.isEmpty()) {
        throw new Invalid();
      }

      return timing ? timedReferences() : out.toString();
    }

    // a term starts here; returns whether it is one that is written in mirror image
    private boolean term() {
      final Open group = groups.peek();

      if (group == null || group.terms == null) {
        return false;
      }

      group.terms.add(out.length());
      return true;
    }

    // at the end of an alternative: its terms, each with its quantifier, are put in reverse order
    private void reverseTerms(Open group) {
      if (group == null || group.terms == null || group.terms.isEmpty()) {
        return;
      }

      final int start = group.terms.get(0);
      final StringBuilder reversed = new StringBuilder();
      int end = out.length();

      for (int k = group.terms.size() - 1; k >= 0; k--) {
        reversed.append(out, group.terms.get(k), end);
        end = group.terms.get(k);
      }

      out.replace(start, out.length(), reversed.toString());
      group.terms.clear();
    }

    // a reference to a group that isn't closed before it, in the order things are matched, matches nothing
    private String timedReferences() {
      final String java = out.toString();
      return TIMED_REFERENCE.matcher(java).replaceAll(found -> {
        final int marker = java.indexOf("(?<m" + found.group(1) + ">)");
        return Matcher.quoteReplacement(marker >= 0 && marker < found.start() ? found.group() : "(?:)");
      });
    }

    // JavaScript accepts it, but Java can't run it or gets it wrong
    private void knownDifference() {
      if (!timing) {
        throw new Invalid();
      }
    }

    private void mark(boolean canQuantify) {
      quantifiable = canQuantify;
      afterQuantifier = false;
    }

    private void atom(String java) {
      term();
      out.append(java);
      mark(true);
    }

    private void quantifier(String q) {
      if (afterQuantifier) {
        // only one ? after a quantifier, which makes it lazy: a++, a*+, a{2}+ and a+?? are errors in JavaScript
        if (!q.equals("?") || lazy) {
          throw new Invalid();
        }

        if (unlimited && lookbehind() != null) {
          knownDifference();
        }

        out.append('?');
        lazy = true;
        return;
      }

      if (!quantifiable) {
        throw new Invalid(); // nothing to repeat
      }

      unlimited = q.equals("*") || q.equals("+") || q.endsWith(",}");

      if (lookbehind() != null && varies(q)) {
        lookbehind().varying++;
      }

      if (lookbehind() != null && out.charAt(out.length() - 1) == ')') {
        lookbehind().repeatedGroup = true;
      }

      if (unlimited) {
        final Open behind = lookbehind();

        if (behind != null && (q.length() > 1 || out.charAt(out.length() - 1) == ')' || behind.unlimited)) {
          knownDifference();
        }

        if (behind != null) {
          behind.unlimited = true;
        }
      }

      out.append(q);
      quantifiable = false;
      afterQuantifier = true;
      lazy = false;
    }

    // whether quantifier q can repeat what it follows a varying number of times: all but {n} (and {n,n})
    private static boolean varies(String q) {
      if (!q.startsWith("{")) {
        return true;
      }

      final String[] counts = q.substring(1, q.length() - 1).split(",", -1);
      return counts.length == 2 && !counts[0].equals(counts[1]);
    }

    // the look-behind whose length what is written here adds to, or null: a look-ahead inside one adds nothing
    private Open lookbehind() {
      for (Open group : groups) { // the innermost first
        if (group.kind != Group.PLAIN) {
          return group.kind == Group.LOOKBEHIND ? group : null;
        }
      }

      return null;
    }

    // the end of {n}, {n,} or {n,m} starting at i, or -1 if there is none there: then { is itself
    private int quantifierEnd() {
      int k = i + 1;
      final int start = k;

      while (k < p.length() && isDigit(p.charAt(k))) {
        k++;
      }

      if (k == start || k >= p.length()) {
        return -1;
      }

      final String min = p.substring(start, k);
      String max = min;

      if (p.charAt(k) == ',') {
        final int maxStart = ++k;

        while (k < p.length() && isDigit(p.charAt(k))) {
          k++;
        }

        max = k == maxStart ? null : p.substring(maxStart, k);
      }

      if (k >= p.length() || p.charAt(k) != '}') {
        return -1;
      }

      if (max != null && new java.math.BigInteger(min).compareTo(new java.math.BigInteger(max)) > 0) {
        throw new Invalid(); // numbers out of order
      }

      return k + 1;
    }

    private Open openGroup() {
      if (!p.startsWith("(?", i)) {
        i++;
        return openCapture();
      }

      final Matcher modifiers = MODIFIERS.matcher(p).region(i, p.length());

      if (timing && modifiers.lookingAt()) {
        final String on = modifiers.group(1);
        final String off = modifiers.group(2) == null ? "" : modifiers.group(2);

        if ((on + off).isEmpty() || (on + off).chars().distinct().count() < on.length() + off.length()) {
          throw new Invalid(); // (?-:a), or a letter twice
        }

        final Open modified = open(Group.PLAIN, 0, 0);
        out.append(modifiers.group());
        i = modifiers.end();
        mark(false);
        return modified;
      }

      final Group group;
      final int length;

      if (p.startsWith("(?:", i)) {
        group = Group.PLAIN;
        length = 3;
      } else if (p.startsWith("(?=", i) || p.startsWith("(?!", i)) {
        group = Group.LOOKAHEAD;
        length = 3;
      } else if (p.startsWith("(?<=", i) || p.startsWith("(?<!", i)) {
        group = Group.LOOKBEHIND;
        length = 4;
      } else if (p.startsWith("(?<", i)) {
        // the name was checked by the constructor. Java's names can't have a _, a $ or a letter outside ASCII, so the
        // group is written without it
        i = p.indexOf('>', i) + 1;
        return openCapture();
      } else {
        throw new Invalid(); // inline flags, atomic groups and the like
      }

      final Open open = open(group, 0, 0);
      open.negative = p.charAt(i + length - 1) == '!';
      if (timing && group == Group.LOOKBEHIND) {
        out.append(open.negative ? "(?!" : "(?=");
      } else {
        out.append(p, i, i + length);
      }
      i += length;
      mark(false);
      return open;
    }

    private Open open(Group kind, int number, int javaNumber) {
      final boolean mirrored = term();
      final Open open = new Open(kind, number, javaNumber, number > 0 ? opened - 1 : opened);

      if (timing && (kind == Group.LOOKBEHIND || (kind == Group.PLAIN && mirrored))) {
        open.terms = new ArrayList<>();
      }

      return open;
    }

    /**
     * In JavaScript a back reference to a group that took no part in the match matches nothing, and in Java it fails.
     * So where there are back references, a group ends with an empty one that shows whether it took part:
     * (a|b) is written ((?:a|b)()), and \1 is then (?:\1|(?!\2)).
     * For timing the groups have names instead, as their order can change.
     */
    private Open openCapture() {
      final Open open = open(Group.PLAIN, ++opened, ++javaGroups);
      out.append(!backreferences ? "(" : timing ? "(?<g" + open.number + ">(?:" : "((?:");
      mark(false);
      return open;
    }

    private void closeGroup(Open group) {
      if (group.number > 0 && backreferences) {
        out.append(timing ? ")(?<m" + group.number + ">))" : ")())");
        javaGroups++;
        closed.put(group.number, group.javaNumber);
        markers.put(group.number, javaGroups);
      } else {
        out.append(')');
      }
    }

    // a group's name with its escapes read, so that \u0061 and a are the same one
    private static String name(String written) {
      final Matcher escapes = NAME_ESCAPE.matcher(written);
      final StringBuffer name = new StringBuffer();

      while (escapes.find()) {
        final String read;

        if (escapes.group(1) != null) {
          read = new String(new char[] {
            (char) Integer.parseInt(escapes.group(1), 16), (char) Integer.parseInt(escapes.group(2), 16) });
        } else {
          final int c = Integer.parseInt(escapes.group(3) != null ? escapes.group(3) : escapes.group(4), 16);

          // half a surrogate pair is not a character, even when another half is next to it
          if (c > Character.MAX_CODE_POINT || (c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE)) {
            throw new Invalid();
          }

          read = new String(Character.toChars(c));
        }

        escapes.appendReplacement(name, Matcher.quoteReplacement(read));
      }

      escapes.appendTail(name);

      if (!validName(name.toString())) { // any other backslash is refused here
        throw new Invalid();
      }

      return name.toString();
    }

    private static boolean validName(String name) {
      if (name.isEmpty()) {
        return false;
      }

      // Java's identifiers also allow U+2E2F VERTICAL TILDE, which JavaScript's don't (it is Pattern_Syntax)
      final int first = name.codePointAt(0);
      return (first == '$' || first == '_' || (Character.isUnicodeIdentifierStart(first) && first != VERTICAL_TILDE)) &&
        name.codePoints().allMatch(c ->
          c == '$' || c == '\u200c' || c == '\u200d' ||
            (Character.isUnicodeIdentifierPart(c) && !Character.isIdentifierIgnorable(c) && c != VERTICAL_TILDE));
    }

    // an escape outside a class, starting at the backslash
    private void escape() {
      if (i + 1 >= p.length()) {
        throw new Invalid(); // \ at end of pattern
      }

      final char e = p.charAt(i + 1);
      i += 2;

      switch (e) {
        case 'd': case 'D': case 'w': case 'W':
          atom("\\" + e);
          return;
        case 's':
          atom("[" + SPACES + "]");
          return;
        case 'S':
          atom("[^" + SPACES + "]");
          return;
        case 'b':
          term();
          out.append(BOUNDARY);
          mark(false);
          return;
        case 'B':
          term();
          out.append(NOT_BOUNDARY);
          mark(false);
          return;
        case 'k':
          if (named) {
            final int close = p.indexOf('>', i);

            final Integer number = !p.startsWith("<", i) || close < 0 ? null : names.get(name(p.substring(i + 1, close)));

            if (number == null) {
              throw new Invalid();
            }

            reference(number);
            i = close + 1;
          } else {
            atom("k");
          }
          return;
        default:
          if (e >= '1' && e <= '9') {
            numberedReference(e);
            return;
          }

          atom(literal(character(e)));
      }
    }

    // \1 to \9 and on: a backreference if there are that many groups, otherwise an octal escape or the digits
    private void numberedReference(char first) {
      int k = i;

      while (k < p.length() && isDigit(p.charAt(k))) {
        k++;
      }

      final String digits = first + p.substring(i, k);
      final int number = Integer.parseInt(digits.length() > 9 ? digits.substring(0, 9) : digits);

      if (number <= captures) {
        i = k;
        reference(number);
        return;
      }

      i--;
      atom(literal(character(p.charAt(i++))));
    }

    private void reference(int number) {
      if ((captureDiffers.contains(number) && !alwaysEmpty.contains(number)) || groups.stream().anyMatch(g -> g.kind == Group.LOOKBEHIND)) {
        knownDifference();
      }

      if (timing) {
        atom(alwaysEmpty.contains(number) ? "(?:)" : "(?:\\k<g" + number + ">|(?!\\k<m" + number + ">))");
        return;
      }

      // a group that is still open, or comes later, has matched nothing yet
      atom(closed.containsKey(number) && !alwaysEmpty.contains(number)
        ? "(?:\\" + closed.get(number) + "|(?!\\" + markers.get(number) + "))"
        : "(?:)");
    }

    /**
     * The character an escape (whose letter is at i - 1) stands for, reading what follows it from i. Used in and out of
     * classes, for every escape that is one character.
     */
    private char character(char e) {
      switch (e) {
        case 'n': return '\n';
        case 'r': return '\r';
        case 't': return '\t';
        case 'f': return '\f';
        case 'v': return '\u000b';
        case '0':
          if (i < p.length() && isOctal(p.charAt(i))) {
            return octal('0');
          }
          return '\0';
        case 'c':
          if (i < p.length() && Character.isLetter(p.charAt(i)) && p.charAt(i) < 128) {
            return (char) (p.charAt(i++) % 32);
          }
          // \c without a letter is a backslash and a c: the c is read next
          i--;
          return '\\';
        case 'x':
          if (hex(2)) {
            final char x = (char) Integer.parseInt(p.substring(i, i + 2), 16);
            i += 2;
            return x;
          }
          return 'x';
        case 'u':
          if (hex(4)) {
            final char u = (char) Integer.parseInt(p.substring(i, i + 4), 16);
            i += 4;
            return u;
          }
          return 'u';
        default:
          if (isOctal(e)) {
            return octal(e);
          }
          // an identity escape: \Z, \a, \h, \_, \. and the like are the character itself
          return e;
      }
    }

    // JavaScript's digits, not Unicode's
    private boolean isDigit(char c) {
      return c >= '0' && c <= '9';
    }

    private boolean isOctal(char c) {
      return c >= '0' && c <= '7';
    }

    // a legacy octal escape (Annex B): up to three digits, at most \377
    private char octal(char first) {
      int value = first - '0';
      int read = 1;

      while (i < p.length() && read < 3 && isOctal(p.charAt(i)) && value * 8 + (p.charAt(i) - '0') <= 0377) {
        value = value * 8 + (p.charAt(i++) - '0');
        read++;
      }

      return (char) value;
    }

    private boolean hex(int count) {
      if (i + count > p.length()) {
        return false;
      }

      for (int k = i; k < i + count; k++) {
        if (p.charAt(k) > 127 || Character.digit(p.charAt(k), 16) < 0) {
          return false;
        }
      }

      return true;
    }

    // one character, outside a class
    private String literal(char c) {
      if (Character.isLetterOrDigit(c) && c < 128) {
        return String.valueOf(c);
      }

      return String.format("\\u%04x", (int) c);
    }

    // a class item: a character, a range or a class escape
    private final class Item {
      final char from;
      final char to;
      final char classEscape; // d, D, w, W, s or S; 0 otherwise

      Item(char from, char to, char classEscape) {
        this.from = from;
        this.to = to;
        this.classEscape = classEscape;
      }
    }

    private Item classAtom() {
      if (i >= p.length()) {
        throw new Invalid(); // unterminated class
      }

      final char c = p.charAt(i++);

      if (c != '\\') {
        return new Item(c, c, (char) 0);
      }

      if (i >= p.length()) {
        throw new Invalid();
      }

      final char e = p.charAt(i++);

      switch (e) {
        case 'd': case 'D': case 'w': case 'W': case 's': case 'S':
          return new Item((char) 0, (char) 0, e);
        case 'b':
          return new Item('\b', '\b', (char) 0);
        case 'k':
          if (named) {
            throw new Invalid();
          }
          return new Item('k', 'k', (char) 0);
        case 'c':
          // in a class, a control escape may also be a digit or _ (Annex B)
          if (i < p.length() && (isDigit(p.charAt(i)) || p.charAt(i) == '_')) {
            final char control = (char) (p.charAt(i++) % 32);
            return new Item(control, control, (char) 0);
          }
          // falls through
        default: {
          final char ch = character(e);
          return new Item(ch, ch, (char) 0);
        }
      }
    }

    private void characterClass() {
      i++;
      final boolean negated = i < p.length() && p.charAt(i) == '^';

      if (negated) {
        i++;
      }

      final List<Item> items = new ArrayList<>();

      while (true) {
        if (i >= p.length()) {
          throw new Invalid();
        }

        if (p.charAt(i) == ']') {
          i++;
          break;
        }

        final Item first = classAtom();

        if (i + 1 < p.length() && p.charAt(i) == '-' && p.charAt(i + 1) != ']') {
          i++;
          final Item second = classAtom();

          if (first.classEscape != 0 || second.classEscape != 0) {
            // a hyphen next to a class escape is itself (Annex B), and makes no range
            items.add(first);
            items.add(new Item('-', '-', (char) 0));
            items.add(second);
          } else if (first.from > second.from) {
            throw new Invalid(); // range out of order
          } else {
            items.add(new Item(first.from, second.from, (char) 0));
          }
        } else {
          items.add(first);
        }
      }

      if (items.isEmpty()) {
        // [] is no character, [^] any
        atom(negated ? "[\\s\\S]" : "(?!)");
        return;
      }

      final StringBuilder plain = new StringBuilder();
      final List<String> complements = new ArrayList<>();

      for (Item item : items) {
        switch (item.classEscape) {
          case 'd': plain.append("0-9"); break;
          case 'w': plain.append(WORD); break;
          case 's': plain.append(SPACES); break;
          case 'D': complements.add("0-9"); break;
          case 'W': complements.add(WORD); break;
          case 'S': complements.add(SPACES); break;
          default:
            plain.append(classChar(item.from));

            if (item.to != item.from) {
              plain.append('-').append(classChar(item.to));
            }
        }
      }

      final StringBuilder java = new StringBuilder("[");

      if (!negated) {
        // the characters, and everything outside each complement: a union of nested classes
        java.append(plain);
        complements.forEach(c -> java.append("[^").append(c).append(']'));
      } else if (complements.isEmpty()) {
        java.append('^').append(plain);
      } else {
        // not (plain or not c1 or not c2) = c1 and c2 and not plain: Java negates a nested class unreliably, so this
        // is written as an intersection
        java.append(complements.get(0));

        for (int k = 1; k < complements.size(); k++) {
          java.append("&&[").append(complements.get(k)).append(']');
        }

        if (plain.length() > 0) {
          java.append("&&[^").append(plain).append(']');
        }
      }

      atom(java.append(']').toString());
    }

    private String classChar(char c) {
      if (Character.isLetterOrDigit(c) && c < 128) {
        return String.valueOf(c);
      }

      return String.format("\\u%04x", (int) c);
    }
  }
}
