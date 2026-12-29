package io.featurehub.strategies.matchers;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a DATE or DATETIME value as the rollout-strategies spec says (matchers.iso_date_time): ISO-8601 in
 * this form only, case-insensitively, after trimming. A date alone is midnight UTC; a date-time with Z or an
 * offset is that instant; a date-time without one is UTC, never the server's local time.
 */
public final class SuppliedDateTime {
  private SuppliedDateTime() {}

  private static final Pattern ISO = Pattern.compile(
    "^(\\d{4})-(\\d{2})-(\\d{2})(?:T(\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d+))?)?(Z|[+-]\\d{2}:?\\d{2})?)?$",
    Pattern.CASE_INSENSITIVE);

  private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
    .withZone(ZoneOffset.UTC);

  /**
   * @return the instant, or null if the value is not an ISO-8601 date or date-time
   */
  public static Instant parse(String value) {
    if (value == null) {
      return null;
    }

    Matcher m = ISO.matcher(value.trim());

    if (!m.matches()) {
      return null;
    }

    try {
      LocalDate date = LocalDate.of(num(m, 1), num(m, 2), num(m, 3));

      if (m.group(4) == null) {
        return date.atStartOfDay(ZoneOffset.UTC).toInstant();
      }

      LocalTime time = LocalTime.of(num(m, 4), num(m, 5), m.group(6) == null ? 0 : num(m, 6));

      if (m.group(7) != null) {
        // fractional seconds: to the nanosecond at most
        String fraction = (m.group(7) + "000000000").substring(0, 9);
        time = time.withNano(Integer.parseInt(fraction));
      }

      final Instant utc = date.atTime(time).toInstant(ZoneOffset.UTC);
      String zone = m.group(8);

      if (zone == null || zone.equalsIgnoreCase("Z")) {
        return utc;
      }

      // matchers.iso_date_time.real: an offset of at most 23:59, with minutes 00 to 59. java.time's ZoneOffset stops
      // at 18 hours, so it is applied here
      final String digits = zone.substring(1).replace(":", "");
      final int hours = Integer.parseInt(digits.substring(0, 2));
      final int minutes = Integer.parseInt(digits.substring(2));

      if (hours > 23 || minutes > 59) {
        return null;
      }

      final long seconds = hours * 3600L + minutes * 60L;
      return zone.charAt(0) == '-' ? utc.plusSeconds(seconds) : utc.minusSeconds(seconds);
    } catch (Exception e) {
      return null; // a month 13, a day the month doesn't have, an hour 24 ...
    }
  }

  private static int num(Matcher m, int group) {
    return Integer.parseInt(m.group(group));
  }

  /**
   * @return the UTC date of the value, or null if it is not an ISO-8601 date or date-time
   */
  public static LocalDate parseDate(String value) {
    Instant instant = parse(value);
    return instant == null ? null : LocalDate.ofInstant(instant, ZoneOffset.UTC);
  }

  /**
   * @return "YYYY-MM-DD" in UTC, or null for null
   */
  static String formatDate(Instant instant) {
    return instant == null ? null : DateTimeFormatter.ISO_LOCAL_DATE.format(LocalDate.ofInstant(instant, ZoneOffset.UTC));
  }

  /**
   * @return "YYYY-MM-DDTHH:MM:SSZ" in UTC, fractional seconds dropped, or null for null
   */
  static String formatDateTime(Instant instant) {
    return instant == null ? null : DATE_TIME.format(instant.truncatedTo(ChronoUnit.SECONDS));
  }
}
