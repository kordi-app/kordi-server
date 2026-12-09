package com.kordi_api.global.security.oauth2;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public class AdminOAuth {
  static final String REGISTRATION = "admin-google";
  static final String ADMIN_NONCE = AdminOAuth.class.getName() + ".nonce";
  static final String DENIED = "admin_access_denied";
  private static final Pattern NONCE = Pattern.compile("[A-Za-z0-9_-]{43}");
  private final String callback;

  public AdminOAuth(
      @Value("${app.admin.web-origin:}") String origin,
      @Value("${app.oauth2.redirect-url}") String gameCallback,
      @Value("${app.oauth2.allowed-redirect-origins}") List<String> gameOrigins) {
    if (origin.isBlank()) {
      callback = null;
      return;
    }
    var uri = URI.create(origin.strip());
    boolean local = "http".equals(uri.getScheme()) && isLoopback(uri.getHost());
    if (uri.getHost() == null
        || uri.getRawUserInfo() != null
        || uri.getRawQuery() != null
        || uri.getRawFragment() != null
        || !(uri.getPath().isEmpty() || "/".equals(uri.getPath()))
        || !(local || "https".equals(uri.getScheme()))) {
      throw new IllegalArgumentException(
          "ADMIN_WEB_ORIGIN must be an HTTPS origin (HTTP localhost allowed)");
    }
    var games =
        java.util.stream.Stream.concat(
            gameOrigins.stream(), java.util.stream.Stream.of(gameCallback));
    if (games
        .map(String::strip)
        .map(URI::create)
        .anyMatch(
            game ->
                local ? sameOrigin(uri, game) : uri.getHost().equalsIgnoreCase(game.getHost()))) {
      throw new IllegalArgumentException(
          "ADMIN_WEB_ORIGIN must be separate from the game web origin");
    }
    callback = uri.resolve("/api/auth/callback").toString();
  }

  private static boolean isLoopback(String host) {
    return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
  }

  private static boolean sameOrigin(URI a, URI b) {
    return a.getScheme().equalsIgnoreCase(b.getScheme())
        && a.getHost().equalsIgnoreCase(b.getHost())
        && port(a) == port(b);
  }

  private static int port(URI uri) {
    if (uri.getPort() >= 0) return uri.getPort();
    return "https".equals(uri.getScheme()) ? 443 : 80;
  }

  static boolean validNonce(String nonce) {
    return nonce != null && NONCE.matcher(nonce).matches();
  }

  static String verifiedNonce(HttpServletRequest request) {
    return (String) request.getAttribute(ADMIN_NONCE);
  }

  boolean enabled() {
    return callback != null;
  }

  String callback(String key, String value) {
    return UriComponentsBuilder.fromUriString(callback)
        .queryParam(key, value)
        .build()
        .toUriString();
  }
}
