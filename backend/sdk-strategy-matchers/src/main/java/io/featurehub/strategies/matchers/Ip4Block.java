package io.featurehub.strategies.matchers;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An IPv4 block as the rollout-strategies spec reads one (matchers.IP_ADDRESS), which is the netmask npm
 * package 2.0.2 that the specification was written from (MIT licence): a block in CIDR (10.0.0.0/8) or
 * dotted-mask (172.16.0.0/255.240.0.0) form, or a single address (a /32). An address is a dotted quad or
 * the short long / class A / class B forms, each part decimal, octal (leading 0) or hex (leading 0x).
 * IPv6 is not an address. No name is ever looked up.
 * <p>
 * Anything invalid throws {@link IllegalArgumentException}: the matcher then does not match.
 */
final class Ip4Block {
  private static final long ALL = 0xFFFFFFFFL;
  private static final Pattern PARSE_INT = Pattern.compile(
    "^[ \\t\\n\\x0B\\f\\r\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]*([+-]?)(\\d+)");

  private final long netLong;
  private final long maskLong;
  /** the block's first and last addresses */
  private final long first;
  private final long last;

  Ip4Block(String block) {
    // net.split('/', 2): anything after a second / is dropped
    String[] parts = block.split("/", -1);
    String net = parts[0];
    String mask = parts.length > 1 ? parts[1] : "";

    long bitmask;

    if (mask.isEmpty()) {
      bitmask = 32;
      maskLong = ALL;
    } else if (mask.indexOf('.') > -1) {
      long m;
      try {
        m = ip2long(mask);
      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException("Invalid mask: " + mask);
      }

      long found = -1;
      for (int i = 32; i >= 0; i--) {
        if (m == ((ALL << (32 - i)) & ALL)) {
          found = i;
          break;
        }
      }

      if (found < 0) {
        throw new IllegalArgumentException("Invalid mask: " + mask);
      }

      bitmask = found;
      maskLong = m;
    } else {
      bitmask = parseInt(mask);
      // JavaScript shifts by the count modulo 32; a bitmask above 32 is rejected below anyway
      maskLong = bitmask > 0 ? ((ALL << ((32 - bitmask) & 31)) & ALL) : 0;
    }

    netLong = ip2long(net) & maskLong;

    if (bitmask > 32) {
      throw new IllegalArgumentException("Invalid mask for ip4: " + mask);
    }

    first = netLong;
    // the size is 2^(32 - bitmask); modulo 2^32 it is 0 for a bitmask of 0 or below
    long size = bitmask > 0 ? 1L << (32 - bitmask) : 0;
    last = (netLong + size - 1) & ALL;
  }

  /**
   * @return true if the address, or every address of the block, is in this block
   */
  boolean contains(String ip) {
    if (ip.indexOf('/') > 0 || ip.split("\\.", -1).length != 4) {
      Ip4Block other = new Ip4Block(ip);
      return contains(other.first) && contains(other.last);
    }

    return contains(ip2long(ip));
  }

  private boolean contains(long ip) {
    return (ip & maskLong) == (netLong & maskLong);
  }

  /** JavaScript's parseInt(s, 10), for a mask: NaN (no digits) is not a mask */
  private static long parseInt(String s) {
    Matcher m = PARSE_INT.matcher(s);

    if (!m.find()) {
      throw new IllegalArgumentException("Invalid mask: " + s);
    }

    String digits = m.group(2).replaceFirst("^0+(?=\\d)", "");

    if (digits.length() > 3) {
      // far above 32, and a bitmask far below 0 is the same as 0
      return "-".equals(m.group(1)) ? -1000 : 1000;
    }

    long n = Long.parseLong(digits);
    return "-".equals(m.group(1)) ? -n : n;
  }

  static long ip2long(String ip) {
    long[] b = new long[4];
    int count = 0;

    for (int i = 0; i < 4; i++) {
      if (ip.isEmpty()) {
        break;
      }

      if (i > 0) {
        if (ip.charAt(0) != '.') {
          throw new IllegalArgumentException("Invalid IP");
        }
        ip = ip.substring(1);
      }

      long[] nc = atob(ip);
      ip = ip.substring((int) nc[1]);
      b[count++] = nc[0];
    }

    if (!ip.isEmpty()) {
      throw new IllegalArgumentException("Invalid IP");
    }

    switch (count) {
      case 1: // long
        return b[0];
      case 2: // class A
        if (b[0] > 0xFF || b[1] > 0xFFFFFF) {
          throw new IllegalArgumentException("Invalid IP");
        }
        return (b[0] << 24 | b[1]) & ALL;
      case 3: // class B
        if (b[0] > 0xFF || b[1] > 0xFF || b[2] > 0xFFFF) {
          throw new IllegalArgumentException("Invalid IP");
        }
        return (b[0] << 24 | b[1] << 16 | b[2]) & ALL;
      case 4: // dotted quad
        if (b[0] > 0xFF || b[1] > 0xFF || b[2] > 0xFF || b[3] > 0xFF) {
          throw new IllegalArgumentException("Invalid IP");
        }
        return (b[0] << 24 | b[1] << 16 | b[2] << 8 | b[3]) & ALL;
      default:
        throw new IllegalArgumentException("Invalid IP");
    }
  }

  /**
   * @return the number at the start of s (decimal, octal after a 0, hex after 0x; modulo 2^32, as
   * netmask's arithmetic is) and how many characters it took
   */
  private static long[] atob(String s) {
    long n = 0;
    int base = 10;
    char dmax = '9';
    int i = 0;

    if (s.length() > 1 && s.charAt(0) == '0') {
      char next = s.charAt(1);
      if (next == 'x' || next == 'X') {
        i += 2;
        base = 16;
      } else if (next >= '0' && next <= '9') {
        i++;
        base = 8;
        dmax = '7';
      }
    }

    int start = i;

    while (i < s.length()) {
      char c = s.charAt(i);
      int digit;

      if (c >= '0' && c <= dmax) {
        digit = c - '0';
      } else if (base == 16 && c >= 'a' && c <= 'f') {
        digit = 10 + c - 'a';
      } else if (base == 16 && c >= 'A' && c <= 'F') {
        digit = 10 + c - 'A';
      } else {
        break;
      }

      n = (n * base + digit) & ALL;
      i++;
    }

    if (i == start) {
      throw new IllegalArgumentException("empty octet");
    }

    return new long[] {n, i};
  }
}
