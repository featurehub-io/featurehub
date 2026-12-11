package io.featurehub.db.password;

import cd.connect.app.config.ConfigKey;
import cd.connect.app.config.DeclaredConfigResolver;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.math.BigInteger;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Optional;

public class PasswordSalter {
  private static final Logger log = LoggerFactory.getLogger(PasswordSalter.class);
  @ConfigKey("passwordsalt.iterations")
  Integer iterations = 1000;

  public PasswordSalter() {
    DeclaredConfigResolver.resolve(this);
  }

  public Optional<String> saltPassword(String password, String algorithm) {
    return Optional.ofNullable(saltAnyPassword(password, algorithm));
  }

  public String saltAnyPassword(String password, String algorithm) {
    if (password == null || password.trim().length() == 0) {
      return null;
    }

    // the exact characters given: validatePassword checks exactly what is typed. The configured iteration count is
    // stored with the hash, so changing it doesn't affect existing passwords
    char[] chars = password.toCharArray();
    int rounds = (iterations == null || iterations < 1) ? 1000 : iterations;

    try {
      byte[] salt = getSalt();

      PBEKeySpec spec = new PBEKeySpec(chars, salt, rounds, 64 * 8);
      SecretKeyFactory skf = SecretKeyFactory.getInstance(algorithm);
      byte[] hash = skf.generateSecret(spec).getEncoded();
      return rounds + ":" + toHex(salt) + ":" + toHex(hash);
    } catch (Exception e) {
      log.error("Failed to hash password", e);
      return null;
    }
  }

  private byte[] getSalt() throws NoSuchAlgorithmException {
    SecureRandom sr = SecureRandom.getInstance("SHA1PRNG");
    byte[] salt = new byte[16];
    sr.nextBytes(salt);
    return salt;
  }

  private String toHex(byte[] array) throws NoSuchAlgorithmException {
    BigInteger bi = new BigInteger(1, array);
    String hex = bi.toString(16);
    int paddingLength = (array.length * 2) - hex.length();
    if (paddingLength > 0) {
      return String.format("%0" + paddingLength + "d", 0) + hex;
    } else {
      return hex;
    }
  }

  /**
   * Does the password match the stored hash? A person with no password (they sign in with SSO), or a hash that cannot
   * be read, simply doesn't match: it must not fail differently from a wrong password, or it would show which emails
   * belong to SSO accounts.
   */
  public boolean validatePassword(String originalPassword, String storedPassword, String algorithm) {
    return matchingPassword(originalPassword, storedPassword, algorithm) != null;
  }

  /**
   * As validatePassword, but gives the form of the password that matched (null if none did): the password as typed,
   * or with surrounding whitespace removed for a hash made when passwords were trimmed. Anything that hashes the
   * password again must hash this, not what was typed, or a stray space typed at login would become part of it.
   */
  public @Nullable String matchingPassword(String originalPassword, String storedPassword, String algorithm) {
    if (originalPassword == null || storedPassword == null || algorithm == null) {
      return null;
    }

    if (matches(originalPassword, storedPassword, algorithm)) {
      return originalPassword;
    }

    // passwords used to be hashed with surrounding whitespace removed, so those people type it with it removed too
    String trimmed = originalPassword.trim();
    if (!trimmed.equals(originalPassword) && !trimmed.isEmpty() && matches(trimmed, storedPassword, algorithm)) {
      return trimmed;
    }

    return null;
  }

  private boolean matches(String originalPassword, String storedPassword, String algorithm) {
    try {
      String[] parts = storedPassword.split(":");
      if (parts.length != 3) {
        log.warn("Stored password is not in the expected format");
        return false;
      }

      int iterations = Integer.parseInt(parts[0]);
      byte[] salt = fromHex(parts[1]);
      byte[] hash = fromHex(parts[2]);

      if (iterations < 1 || hash.length == 0) {
        log.warn("Stored password is not in the expected format");
        return false;
      }

      PBEKeySpec spec = new PBEKeySpec(originalPassword.toCharArray(), salt, iterations, hash.length * 8);
      SecretKeyFactory skf = SecretKeyFactory.getInstance(algorithm);
      byte[] testHash = skf.generateSecret(spec).getEncoded();
      int diff = hash.length ^ testHash.length;
      for (int i = 0; i < hash.length && i < testHash.length; i++) {
        diff |= hash[i] ^ testHash[i];
      }
      return diff == 0;
    } catch (Exception e) {
      log.error("Failed to validate password", e);
      return false;
    }
  }

  private byte[] fromHex(String hex) throws NoSuchAlgorithmException {
    byte[] bytes = new byte[hex.length() / 2];
    for (int i = 0; i < bytes.length; i++) {
      bytes[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
    }
    return bytes;
  }
}

