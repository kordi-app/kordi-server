package com.kordi_api.admin;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.global.ratelimit.TokenBucketRateLimiter;
import com.kordi_api.global.store.ExpiringStoreFactory;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The only issuer of admin sessions. Regular user tokens and identities are not accepted here. */
@Service
public class AdminSessions {
  public static final String ROOT_AUTHORITY = "ADMIN_SESSION";
  static final int LOGIN_BURST = 8;
  static final Duration LOGIN_REFILL = Duration.ofSeconds(20);
  private static final Duration SESSION_TTL = Duration.ofDays(7);
  private static final Duration IDLE_TTL = Duration.ofHours(12);
  private static final String STUDIO_KEY = "studio:";
  private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
  private final SecureRandom random = new SecureRandom();
  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final AdminCredentials credentials;
  private final TokenBucketRateLimiter attempts;
  private final String dummyHash = AdminPassword.hash("not-a-real-admin-password");

  public AdminSessions(
      ExpiringStoreFactory stores, AdminCredentials credentials, Clock clock, JdbcTemplate jdbc) {
    this.jdbc = jdbc;
    this.clock = clock;
    this.credentials = credentials;
    this.attempts =
        new TokenBucketRateLimiter(stores, clock, "admin-login", LOGIN_BURST, LOGIN_REFILL);
  }

  public SessionToken login(String email, String password) {
    // One bounded bucket, not attacker-controlled email strings or proxy addresses.
    if (!attempts.tryAcquire("root")) throw new CoreException(CoreExceptionCode.TOO_MANY_REQUESTS);
    String normalized = AdminPassword.email(email);
    if (normalized == null || !AdminPassword.valid(password)) throw invalidCredentials();
    var account = credentials.findForLogin(normalized).filter(AdminCredentials.Credential::enabled);
    boolean passwordMatches =
        AdminPassword.matches(
            password, account.map(AdminCredentials.Credential::hash).orElse(dummyHash));
    var credential =
        account.filter(candidate -> passwordMatches).orElseThrow(AdminSessions::invalidCredentials);

    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    String key = credential.root() ? credential.key() : STUDIO_KEY + credential.key();
    long now = clock.millis();
    jdbc.update("delete from admin_sessions where idle_until_ms <= ?", now);
    jdbc.update(
        "insert into admin_sessions (token_hash,account_key,expires_ms,idle_until_ms) values (?,?,?,?)",
        digest(token),
        key,
        now + SESSION_TTL.toMillis(),
        now + IDLE_TTL.toMillis());
    return new SessionToken(token, SESSION_TTL.toSeconds(), credential.root() ? "root" : "studio");
  }

  @Transactional
  public Optional<Actor> actor(String token) {
    if (!valid(token)) return Optional.empty();
    var hash = digest(token);
    long now = clock.millis();
    var account =
        jdbc
            .query(
                "select account_key from admin_sessions where token_hash = ? and idle_until_ms > ? and expires_ms > ?",
                (rs, i) -> rs.getString(1),
                hash,
                now,
                now)
            .stream()
            .findFirst();
    if (account.isPresent()) {
      jdbc.update(
          "update admin_sessions set idle_until_ms = least(expires_ms, ?) where token_hash = ? and idle_until_ms > ? and idle_until_ms < least(expires_ms, ?)",
          now + IDLE_TTL.toMillis(),
          hash,
          now,
          now + IDLE_TTL.minusMinutes(1).toMillis());
    }
    return account.flatMap(
        key ->
            key.startsWith(STUDIO_KEY)
                ? credentials.findActor(key.substring(STUDIO_KEY.length()), false)
                : credentials.findActor(key, true));
  }

  public void revoke(String token) {
    if (valid(token)) jdbc.update("delete from admin_sessions where token_hash = ?", digest(token));
  }

  private static boolean valid(String token) {
    return token != null && TOKEN.matcher(token).matches();
  }

  private static String digest(String token) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(token.getBytes(StandardCharsets.US_ASCII)));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static CoreException invalidCredentials() {
    return new CoreException(CoreExceptionCode.INVALID_ADMIN_CREDENTIALS);
  }

  public record SessionToken(String token, long expiresIn, String scope) {}

  public record Actor(long id, boolean root) {}
}
