package com.kordi_api.global.security.oauth2;

import com.kordi_api.global.ratelimit.IpRateLimitKey;
import com.kordi_api.global.ratelimit.TokenBucketRateLimiter;
import com.kordi_api.global.store.ExpiringStoreFactory;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class OAuth2RedirectUriCookieFilter extends OncePerRequestFilter {

  public static final String REDIRECT_URI_COOKIE_NAME = "oauth2_redirect_uri";
  public static final String REDIRECT_URI_PARAM = "redirect_uri";
  public static final String LOGIN_NONCE_COOKIE_NAME = "oauth2_login_nonce";
  public static final String LOGIN_NONCE_PARAM = "login_nonce";

  /** 프론트가 만든 nonce: base64url 문자만, 충분히 길게 */
  private static final java.util.regex.Pattern NONCE_FORM =
      java.util.regex.Pattern.compile("[A-Za-z0-9_-]{32,128}");

  private static final PathPatternRequestMatcher LOGIN_START =
      PathPatternRequestMatcher.withDefaults().matcher("/oauth2/authorization/{registrationId}");
  private static final PathPatternRequestMatcher ADMIN_START =
      PathPatternRequestMatcher.withDefaults()
          .matcher("/oauth2/authorization/" + AdminOAuth.REGISTRATION);
  private static final int COOKIE_MAX_AGE_SECONDS = 180;

  // A classroom may start several logins behind one public IP.
  static final int LOGIN_BURST = 50;
  static final Duration LOGIN_REFILL_EVERY = Duration.ofSeconds(2);

  private final OAuth2RedirectUriValidator redirectUriValidator;
  private final AdminOAuth adminOAuth;
  private final TokenBucketRateLimiter loginLimiter;

  public OAuth2RedirectUriCookieFilter(
      OAuth2RedirectUriValidator redirectUriValidator,
      AdminOAuth adminOAuth,
      ExpiringStoreFactory stores,
      Clock clock) {
    this.redirectUriValidator = redirectUriValidator;
    this.adminOAuth = adminOAuth;
    this.loginLimiter =
        new TokenBucketRateLimiter(stores, clock, "oauth2-login", LOGIN_BURST, LOGIN_REFILL_EVERY);
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !LOGIN_START.matches(request);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {

    // Tomcat resolves the remote address using the trusted reverse proxy configuration.
    if (!loginLimiter.tryAcquire(IpRateLimitKey.from(request.getRemoteAddr()))) {
      response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(LOGIN_REFILL_EVERY.toSeconds()));
      response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
      response.sendError(HttpStatus.TOO_MANY_REQUESTS.value(), "Too many login attempts");
      return;
    }

    if (ADMIN_START.matches(request)) {
      if (!adminOAuth.enabled()) {
        response.sendError(HttpStatus.NOT_FOUND.value());
      } else if (!AdminOAuth.validNonce(request.getParameter(LOGIN_NONCE_PARAM))) {
        response.sendError(HttpStatus.BAD_REQUEST.value());
      } else {
        // The admin nonce travels in the signed OAuth request, not in the game login cookie.
        filterChain.doFilter(request, response);
      }
      return;
    }

    String redirectUri = request.getParameter(REDIRECT_URI_PARAM);
    if (redirectUriValidator.isAllowed(redirectUri)) {
      // Secure follows the real scheme (behind the proxy, forward headers make isSecure() true);
      // SameSite=Lax still lets it ride along on the top-level redirect back from Google
      ResponseCookie cookie =
          ResponseCookie.from(REDIRECT_URI_COOKIE_NAME, redirectUri)
              .path("/")
              .httpOnly(true)
              .secure(request.isSecure())
              .sameSite("Lax")
              .maxAge(COOKIE_MAX_AGE_SECONDS)
              .build();
      response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    // the browser's login nonce rides through Google like the redirect URI; the login code is
    // bound to it (LoginCodeService). No valid nonce: clear any left from an earlier attempt.
    String nonce = request.getParameter(LOGIN_NONCE_PARAM);
    boolean validNonce = nonce != null && NONCE_FORM.matcher(nonce).matches();
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        ResponseCookie.from(LOGIN_NONCE_COOKIE_NAME, validNonce ? nonce : "")
            .path("/")
            .httpOnly(true)
            .secure(request.isSecure())
            .sameSite("Lax")
            .maxAge(validNonce ? COOKIE_MAX_AGE_SECONDS : 0)
            .build()
            .toString());

    filterChain.doFilter(request, response);
  }
}
