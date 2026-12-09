package com.kordi_api.global.security;

import com.kordi_api.admin.AdminSessions;
import com.kordi_api.global.security.jwt.JwtAuthenticationFilter;
import com.kordi_api.global.security.oauth2.CookieOAuth2AuthorizationRequestRepository;
import com.kordi_api.global.security.oauth2.CustomOAuth2UserService;
import com.kordi_api.global.security.oauth2.NoOpOAuth2AuthorizedClientRepository;
import com.kordi_api.global.security.oauth2.OAuth2FailureHandler;
import com.kordi_api.global.security.oauth2.OAuth2RedirectUriCookieFilter;
import com.kordi_api.global.security.oauth2.OAuth2SuccessHandler;
import jakarta.servlet.DispatcherType;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

  private final JwtAuthenticationFilter jwtAuthenticationFilter;
  private final AdminSessions adminSessions;
  private final CustomOAuth2UserService customOAuth2UserService;
  private final OAuth2SuccessHandler oAuth2SuccessHandler;
  private final OAuth2FailureHandler oAuth2FailureHandler;
  private final OAuth2RedirectUriCookieFilter oAuth2RedirectUriCookieFilter;
  private final CookieOAuth2AuthorizationRequestRepository authorizationRequestRepository;

  @Value("${app.cors.allowed-origins}")
  private List<String> allowedOrigins;

  private final String[] publicPaths = {
    "/api/auth/**",
    "/api/users/check-nickname",
    "/api/rankings/**",
    "/api/course-rankings",
    "/api/adventure/rankings",
    "/health-check",
    // actuator: only health (status only, no details) and info are exposed at all
    // (application.yaml)
    "/actuator/health",
    "/actuator/health/**",
    "/actuator/info",
    "/ws/**"
  };

  @Bean
  public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
    return http.csrf(crsf -> crsf.disable())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .cors(cors -> cors.configurationSource(corsConfigurationSource()))
        .authorizeHttpRequests(
            auth ->
                auth
                    // container error dispatches keep their real status instead of becoming 401
                    .dispatcherTypeMatchers(DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/admin/auth/login")
                    .permitAll()
                    .requestMatchers("/api/admin/studio/**", "/api/admin/auth/logout")
                    .hasAnyAuthority(
                        AdminSessionAuthenticationFilter.AUTHORITY,
                        AdminSessionAuthenticationFilter.STUDIO_AUTHORITY)
                    .requestMatchers("/api/admin", "/api/admin/**")
                    .hasAuthority(AdminSessionAuthenticationFilter.AUTHORITY)
                    .requestMatchers(HttpMethod.GET, "/api/quiz/chords")
                    .permitAll()
                    .requestMatchers(
                        HttpMethod.POST,
                        "/api/guest-play/quiz/start",
                        "/api/guest-play/quiz/finish",
                        "/api/guest-play/adventure/start",
                        "/api/guest-play/adventure/finish")
                    .permitAll()
                    .requestMatchers(publicPaths)
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        // API 서버이므로 미인증 요청은 로그인 페이지 리다이렉트(302) 대신 401 반환
        // (302를 주면 BFF 프록시의 401 자동 재발급이 트리거되지 않음)
        .exceptionHandling(
            exception ->
                exception.authenticationEntryPoint(
                    new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
        .oauth2Login(
            oauth2 ->
                oauth2
                    // state lives in a signed cookie, not an HttpSession: the login start is
                    // public, and a session per hit would pile up in the heap
                    .authorizationEndpoint(
                        endpoint ->
                            endpoint.authorizationRequestRepository(authorizationRequestRepository))
                    .authorizedClientRepository(new NoOpOAuth2AuthorizedClientRepository())
                    .userInfoEndpoint(userInfo -> userInfo.userService(customOAuth2UserService))
                    .successHandler(oAuth2SuccessHandler)
                    .failureHandler(oAuth2FailureHandler))
        .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(
            new AdminSessionAuthenticationFilter(adminSessions),
            UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(
            oAuth2RedirectUriCookieFilter, OAuth2AuthorizationRequestRedirectFilter.class)
        .build();
  }

  @Bean
  public CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(allowedOrigins);
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of("*"));
    config.setAllowCredentials(true);

    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", config);
    return source;
  }
}
