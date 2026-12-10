package com.kordi_api.qa;

import static org.assertj.core.api.Assertions.assertThat;

import com.kordi_api.support.MySqlContainerConfig;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.util.UriComponentsBuilder;

/** Real HTTP, auth, WebSocket and database. Only the external OAuth provider is a fixture. */
@Tag("account-browser")
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "server.address=127.0.0.1",
      "spring.security.oauth2.client.registration.google.client-id=qa-client",
      "spring.security.oauth2.client.registration.google.client-secret=qa-provider-only"
    })
@Import(MySqlContainerConfig.class)
class AccountBrowserQaTest {
  // Next's local auth callback uses the localhost origin for its redirect.
  private static final String WEB = "http://localhost:3468";
  private static final String HOST = "127.0.0.1";
  private static HttpServer provider;

  @LocalServerPort int apiPort;

  @DynamicPropertySource
  static void configure(DynamicPropertyRegistry properties) throws IOException {
    provider = HttpServer.create(new InetSocketAddress(HOST, 0), 0);
    provider.createContext("/authorize", AccountBrowserQaTest::authorize);
    provider.createContext(
        "/token",
        exchange ->
            json(
                exchange,
                """
              {"access_token":"qa-access","token_type":"Bearer","expires_in":3600}
              """));
    provider.createContext(
        "/userinfo",
        exchange ->
            json(
                exchange,
                """
              {"sub":"kordi-qa-account","email":"qa@example.test","name":"Kordi QA"}
              """));
    provider.start();
    String origin = "http://" + HOST + ":" + provider.getAddress().getPort();
    String path = "spring.security.oauth2.client.provider.google.";
    properties.add(path + "authorization-uri", () -> origin + "/authorize");
    properties.add(path + "token-uri", () -> origin + "/token");
    properties.add(path + "user-info-uri", () -> origin + "/userinfo");
    properties.add("app.oauth2.redirect-url", () -> WEB + "/api/auth/callback");
    properties.add("app.oauth2.allowed-redirect-origins", () -> WEB);
    properties.add("app.cors.allowed-origins", () -> WEB);
    byte[] signingKey = new byte[32];
    new SecureRandom().nextBytes(signingKey);
    String secret = Base64.getEncoder().encodeToString(signingKey);
    properties.add("jwt.secret", () -> secret);
  }

  @AfterAll
  static void closeProvider() {
    if (provider != null) provider.stop(0);
  }

  @Test
  void freshBrowserStillHasTheOutfit() throws Exception {
    String clientDir = System.getenv("KORDI_QA_CLIENT_DIR");
    assertThat(clientDir).as("Run pnpm qa:account from the client checkout").isNotBlank();
    Path client = Path.of(clientDir);
    assertThat(client.resolve("playwright.account.config.ts")).isRegularFile();
    Path log = client.resolve("test-results/account-run.log");
    Files.createDirectories(log.getParent());
    ProcessBuilder browser =
        new ProcessBuilder(
                "pnpm", "exec", "playwright", "test", "-c", "playwright.account.config.ts")
            .directory(client.toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile());
    browser.environment().put("KORDI_QA_API_PORT", Integer.toString(apiPort));
    Process process = browser.start();
    try {
      assertThat(process.waitFor(10, TimeUnit.MINUTES))
          .as("Browser run timed out, see %s", log)
          .isTrue();
      System.out.print(Files.readString(log));
      assertThat(process.exitValue()).as("Playwright exit code, see %s", log).isZero();
    } finally {
      if (process.isAlive()) {
        process.descendants().forEach(ProcessHandle::destroy);
        process.destroy();
      }
    }
  }

  private static void authorize(HttpExchange exchange) throws IOException {
    try (exchange) {
      var query = UriComponentsBuilder.fromUri(exchange.getRequestURI()).build().getQueryParams();
      var redirect = query.getFirst("redirect_uri");
      var state = query.getFirst("state");
      if (redirect == null || state == null) {
        exchange.sendResponseHeaders(400, -1);
        return;
      }
      URI callback = URI.create(URLDecoder.decode(redirect, StandardCharsets.UTF_8));
      if (!"http".equals(callback.getScheme())
          || !HOST.equals(callback.getHost())
          || !"/login/oauth2/code/google".equals(callback.getPath())) {
        exchange.sendResponseHeaders(400, -1);
        return;
      }
      exchange.getResponseHeaders().set("Location", callback + "?code=qa-code&state=" + state);
      exchange.sendResponseHeaders(302, -1);
    }
  }

  private static void json(HttpExchange exchange, String body) throws IOException {
    try (exchange) {
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, bytes.length);
      exchange.getResponseBody().write(bytes);
    }
  }
}
