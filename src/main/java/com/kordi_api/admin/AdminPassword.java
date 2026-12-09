package com.kordi_api.admin;

import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;

final class AdminPassword {
  static final int MIN_LENGTH = 15;
  static final int MAX_LENGTH = 256;
  private static final String SCHEME = "{pbkdf2-sha256-600k}";
  private static final Pattern EMAIL = Pattern.compile("(?U)[^\\s@]+@[^\\s@.]+(?:\\.[^\\s@.]+)+");
  private static final Pattern HASH = Pattern.compile("[a-f0-9]{96}");
  private static final Pbkdf2PasswordEncoder ENCODER =
      new Pbkdf2PasswordEncoder(
          "", 16, 600_000, Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);

  private AdminPassword() {}

  static String email(String value) {
    if (value == null || value.length() > 254) return null;
    String email = value.strip().toLowerCase(Locale.ROOT);
    return email.length() <= 254 && EMAIL.matcher(email).matches() ? email : null;
  }

  static boolean valid(CharSequence value) {
    return value != null && value.length() >= MIN_LENGTH && value.length() <= MAX_LENGTH;
  }

  static String hash(CharSequence value) {
    return SCHEME + ENCODER.encode(value);
  }

  static boolean matches(CharSequence value, String encoded) {
    if (!encoded.startsWith(SCHEME)) return false;
    String hash = encoded.substring(SCHEME.length());
    return HASH.matcher(hash).matches() && ENCODER.matches(value, hash);
  }
}
