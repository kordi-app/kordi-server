package com.kordi_api.admin;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.global.store.ExpiringStore;
import com.kordi_api.global.store.ExpiringStoreFactory;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.entity.UserRole;
import com.kordi_api.user.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Admin codes and revocable sessions never share storage or tokens with the game login. */
@Service
public class AdminSessions {
  private static final Duration CODE_TTL = Duration.ofMinutes(1);
  private static final Duration SESSION_TTL = Duration.ofMinutes(30);
  private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
  private final SecureRandom random = new SecureRandom();
  private final ExpiringStore<Grant> codes;
  private final ExpiringStore<Long> sessions;
  private final UserRepository users;

  public AdminSessions(ExpiringStoreFactory stores, UserRepository users) {
    this.codes = stores.create("admin-login-code", Grant.class);
    this.sessions = stores.create("admin-session", Long.class);
    this.users = users;
  }

  public String issueCode(User user, String nonce) {
    if (user.getRole() != UserRole.ADMIN || !valid(nonce)) throw forbidden();
    String code = randomToken();
    codes.put(digest(code), new Grant(user.getId(), nonce), CODE_TTL);
    return code;
  }

  public SessionToken exchange(String code, String nonce) {
    if (!valid(code) || !valid(nonce)) throw invalidCode();
    var grant =
        codes
            .take(digest(code))
            .filter(
                candidate ->
                    MessageDigest.isEqual(
                        candidate.nonce().getBytes(StandardCharsets.US_ASCII),
                        nonce.getBytes(StandardCharsets.US_ASCII)))
            .orElseThrow(AdminSessions::invalidCode);
    if (users.findById(grant.userId()).filter(user -> user.getRole() == UserRole.ADMIN).isEmpty()) {
      throw forbidden();
    }
    String token = randomToken();
    sessions.put(digest(token), grant.userId(), SESSION_TTL);
    return new SessionToken(token, SESSION_TTL.toSeconds());
  }

  public Optional<Long> actor(String token) {
    return valid(token) ? sessions.get(digest(token)) : Optional.empty();
  }

  public void revoke(String token) {
    if (valid(token)) sessions.remove(digest(token));
  }

  private String randomToken() {
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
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

  private static CoreException forbidden() {
    return new CoreException(CoreExceptionCode.FORBIDDEN);
  }

  private static CoreException invalidCode() {
    return new CoreException(CoreExceptionCode.INVALID_LOGIN_CODE);
  }

  private record Grant(Long userId, String nonce) {}

  public record SessionToken(String token, long expiresIn) {}
}
