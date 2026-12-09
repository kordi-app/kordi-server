package com.kordi_api.global.security;

import com.kordi_api.admin.AdminSessions;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

@RequiredArgsConstructor
final class AdminSessionAuthenticationFilter extends OncePerRequestFilter {
  static final String AUTHORITY = "ADMIN_SESSION";
  private static final String BEARER = "Bearer ";
  private static final PathPatternRequestMatcher ADMIN =
      PathPatternRequestMatcher.withDefaults().matcher("/api/admin/**");
  private final AdminSessions sessions;

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !ADMIN.matches(request);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (authorization != null && authorization.startsWith(BEARER)) {
      sessions
          .actor(authorization.substring(BEARER.length()))
          .ifPresent(
              actor -> {
                var authentication =
                    new UsernamePasswordAuthenticationToken(
                        actor, null, List.of(new SimpleGrantedAuthority(AUTHORITY)));
                SecurityContextHolder.getContext().setAuthentication(authentication);
              });
    }
    chain.doFilter(request, response);
  }
}
