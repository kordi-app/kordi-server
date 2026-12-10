package com.kordi_api.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.kordi_api.global.security.jwt.JwtTokenProvider;
import com.kordi_api.support.IntegrationTest;
import com.kordi_api.support.MutableClock;
import com.kordi_api.user.entity.OAuthProvider;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.entity.UserRole;
import com.kordi_api.user.repository.UserRepository;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@IntegrationTest
class AdminPlayerFlowTest {
  @Autowired WebApplicationContext context;
  @Autowired UserRepository users;
  @Autowired JdbcTemplate jdbc;
  @Autowired JwtTokenProvider tokens;
  @Autowired DataSource dataSource;
  @Autowired MutableClock clock;
  @Autowired com.kordi_api.world.GuestWorldVisits guestVisits;
  MockMvc mvc;
  private static final String EMAIL = "root@example.test";
  private static final String PASSWORD = "fixture password only";

  @BeforeEach
  void setup() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    jdbc.update("delete from admin_credentials");
    jdbc.update("delete from studio_credentials");
    jdbc.update("delete from studio_preview");
    clock.set(clock.millis() + 240_000L);
  }

  @Test
  void studioUsesTheAdminLoginButCannotReadPlayerData() throws Exception {
    seed();
    String reviewer = "reviewer@example.test";
    try (var connection = dataSource.getConnection()) {
      assertThat(AdminBootstrap.setStudio(connection, reviewer, AdminPassword.hash(PASSWORD)))
          .isTrue();
    }
    String route = "/api/admin/studio/preview";
    var session =
        mvc.perform(login(reviewer, PASSWORD))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.scope").value("studio"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String token =
        "Bearer "
            + tools.jackson.databind.json.JsonMapper.builder()
                .build()
                .readTree(session)
                .path("data")
                .path("token")
                .asText();
    mvc.perform(get("/api/admin/dashboard").header(HttpHeaders.AUTHORIZATION, token))
        .andExpect(status().isForbidden());
    mvc.perform(
            get("/api/admin/guest-visits/" + UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, token))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/players").header(HttpHeaders.AUTHORIZATION, token))
        .andExpect(status().isForbidden());
    mvc.perform(get(route).header(HttpHeaders.AUTHORIZATION, token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.root").value(false));
    mvc.perform(
            post(route)
                .param("file", "test.glb")
                .contentType("model/gltf-binary")
                .content(testGlb(",\"images\":[{\"uri\":\"https://example.test/image.png\"}]"))
                .header(HttpHeaders.AUTHORIZATION, token))
        .andExpect(status().isBadRequest());

    byte[] glb = testGlb("");
    mvc.perform(
            post(route)
                .param("file", "테스트.glb")
                .contentType("model/gltf-binary")
                .content(glb)
                .header(HttpHeaders.AUTHORIZATION, token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.file").value("테스트.glb"));
    var revision =
        jdbc.queryForObject("select revision from studio_preview where id = 1", String.class);
    mvc.perform(get(route + "/" + revision)).andExpect(status().isUnauthorized());
    mvc.perform(
            get(route + "/" + revision)
                .header(HttpHeaders.AUTHORIZATION, bearer(user(unique()), UserRole.USER)))
        .andExpect(status().isForbidden());
    mvc.perform(get(route).header(HttpHeaders.AUTHORIZATION, adminBearer(PASSWORD)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.root").value(true))
        .andExpect(jsonPath("$.data.snapshot.revision").value(revision));
    mvc.perform(get(route + "/" + revision).header(HttpHeaders.AUTHORIZATION, token))
        .andExpect(status().isOk())
        .andExpect(content().bytes(glb))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

    jdbc.update("update studio_credentials set enabled = false where email = ?", reviewer);
    mvc.perform(get(route + "/" + revision).header(HttpHeaders.AUTHORIZATION, token))
        .andExpect(status().isUnauthorized());
  }

  private static byte[] testGlb(String trailingFields) {
    String source = "{\"asset\":{\"version\":\"2.0\"},\"meshes\":[{}]" + trailingFields + "}";
    byte[] json =
        (source + " ".repeat((4 - source.length() % 4) % 4)).getBytes(StandardCharsets.US_ASCII);
    return ByteBuffer.allocate(20 + json.length)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putInt(0x46546c67)
        .putInt(2)
        .putInt(20 + json.length)
        .putInt(json.length)
        .putInt(0x4e4f534a)
        .put(json)
        .array();
  }

  @Test
  void everyAdminReadRejectsGuestsAndRegularMembers() throws Exception {
    var user = user(unique());
    for (var url :
        new String[] {
          "/api/admin/session",
          "/api/admin/dashboard",
          "/api/admin/players",
          "/api/admin/players?name=a",
          "/api/admin/players/" + user.getId()
        }) {
      mvc.perform(get(url)).andExpect(status().isUnauthorized());
      mvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, bearer(user, UserRole.USER)))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void gameAdminCredentialAndAdminSessionCannotCrossSurfaces() throws Exception {
    var actor = user(unique());
    setRole(actor, UserRole.ADMIN);
    seed();
    var adminSession = adminBearer(PASSWORD);
    mvc.perform(login(actor.getEmail(), PASSWORD)).andExpect(status().isUnauthorized());
    mvc.perform(
            get("/api/admin/session")
                .header(HttpHeaders.AUTHORIZATION, bearer(actor, UserRole.ADMIN)))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/characters/me").header(HttpHeaders.AUTHORIZATION, adminSession))
        .andExpect(status().isUnauthorized());
    mvc.perform(post("/api/admin/auth/logout").header(HttpHeaders.AUTHORIZATION, adminSession))
        .andExpect(status().isOk());
    mvc.perform(get("/api/admin/session").header(HttpHeaders.AUTHORIZATION, adminSession))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void activeSessionSurvivesThirtyMinutesAndExpiresAfterInactivityOrSevenDays() throws Exception {
    long start = clock.millis();
    try {
      seed();
      String active = adminBearer(PASSWORD);
      String idle = adminBearer(PASSWORD);
      for (int hours = 10; hours < 168; hours += 10) {
        clock.set(start + java.time.Duration.ofHours(hours).toMillis());
        mvc.perform(get("/api/admin/session").header(HttpHeaders.AUTHORIZATION, active))
            .andExpect(status().isOk());
      }
      mvc.perform(get("/api/admin/session").header(HttpHeaders.AUTHORIZATION, idle))
          .andExpect(status().isUnauthorized());
      clock.set(start + java.time.Duration.ofDays(7).toMillis());
      mvc.perform(get("/api/admin/session").header(HttpHeaders.AUTHORIZATION, active))
          .andExpect(status().isUnauthorized());
    } finally {
      clock.set(start);
    }
  }

  @Test
  void rotatingRootCredentialsInvalidatesExistingSessions() throws Exception {
    seed();
    var oldToken = adminBearer(PASSWORD);
    mvc.perform(get("/api/admin/session").header(HttpHeaders.AUTHORIZATION, oldToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.nickname").value("루트 관리자"));
    try (var connection = dataSource.getConnection()) {
      assertThat(
              AdminBootstrap.write(
                  connection, EMAIL, AdminPassword.hash("rotated test fixture password"), true))
          .isTrue();
    }
    mvc.perform(get("/api/admin/players?name=a").header(HttpHeaders.AUTHORIZATION, oldToken))
        .andExpect(status().isUnauthorized());
    mvc.perform(login(EMAIL, PASSWORD)).andExpect(status().isUnauthorized());
    mvc.perform(login(EMAIL, "rotated test fixture password")).andExpect(status().isOk());
  }

  @Test
  void missingRootAndWrongCredentialsAreRejectedAndRepeatedAttemptsAreThrottled() throws Exception {
    mvc.perform(login(EMAIL, PASSWORD))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(2004));
    seed();
    for (int i = 1; i < AdminSessions.LOGIN_BURST; i++) {
      mvc.perform(login("wrong-" + i + "@example.test", PASSWORD))
          .andExpect(status().isUnauthorized());
    }
    mvc.perform(login(EMAIL, PASSWORD)).andExpect(status().isTooManyRequests());
    clock.set(clock.millis() + AdminSessions.LOGIN_REFILL.toMillis());
    mvc.perform(login(EMAIL, PASSWORD)).andExpect(status().isOk());
  }

  @Test
  void dashboardReturnsAuthorizedCountsBySeoulCalendarDayAndTheFirstPage() throws Exception {
    var previousTime = clock.millis();
    var prefix = unique();
    clock.set(Instant.parse("2032-01-15T02:03:00Z").toEpochMilli());
    try {
      seed();
      var authorization = adminBearer(PASSWORD);
      var newest = user(prefix + "Today");
      jdbc.update(
          "update users set created_at = ? where id = ?", "2032-01-14 15:00:00", newest.getId());
      jdbc.update(
          "update users set created_at = ? where id = ?",
          "2032-01-08 15:00:00",
          user(prefix + "Week").getId());
      jdbc.update(
          "update users set created_at = ? where id = ?",
          "2032-01-08 14:59:59",
          user(prefix + "Before").getId());
      jdbc.update("delete from guest_world_events");
      jdbc.update("delete from guest_world_visits");
      var visit = UUID.randomUUID();
      guestVisits.enter(visit, "hall");
      guestVisits.enter(visit, "hall");
      guestVisits.event(visit, "cast", "hall", "front");
      guestVisits.enter(visit, "clouds");
      guestVisits.enter(visit, "hall");
      guestVisits.event(visit, "wake", "hall", "tower");
      mvc.perform(
              get("/api/admin/guest-visits/" + visit)
                  .header(HttpHeaders.AUTHORIZATION, authorization))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.events.length()").value(5))
          .andExpect(jsonPath("$.data.events[0].kind").value("region"))
          .andExpect(jsonPath("$.data.events[1].detail").value("front"))
          .andExpect(jsonPath("$.data.events[4].detail").value("tower"));
      for (String instant :
          new String[] {
            "2032-01-14T15:00:00Z",
            "2032-01-08T15:00:00Z",
            "2032-01-08T14:59:59Z",
            "2032-01-15T02:03:01Z"
          }) {
        jdbc.update(
            "insert into guest_world_visits values (?, ?)",
            UUID.randomUUID().toString(),
            Instant.parse(instant).toEpochMilli());
      }
      mvc.perform(
              get("/api/admin/guest-visits")
                  .param("before", visit.toString())
                  .header(HttpHeaders.AUTHORIZATION, authorization))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.length()").value(3));
      var latest = user(prefix + "Future");
      jdbc.update(
          "update users set created_at = ? where id = ?", "2032-01-15 02:03:01", latest.getId());

      mvc.perform(get("/api/admin/dashboard").header(HttpHeaders.AUTHORIZATION, authorization))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.operator.nickname").value("루트 관리자"))
          .andExpect(jsonPath("$.data.overview.totalPlayers").value(users.count()))
          .andExpect(jsonPath("$.data.overview.joinedToday").value(1))
          .andExpect(jsonPath("$.data.overview.joinedLastSevenDays").value(2))
          .andExpect(jsonPath("$.data.overview.guestWorldVisits.total").value(4))
          .andExpect(jsonPath("$.data.overview.guestWorldVisits.today").value(2))
          .andExpect(jsonPath("$.data.overview.guestWorldVisits.lastSevenDays").value(3))
          .andExpect(jsonPath("$.data.overview.asOf").value("2032-01-15T02:03:00Z"))
          .andExpect(jsonPath("$.data.players.players[0].id").value(latest.getId().toString()))
          .andExpect(jsonPath("$.data.players.players[0].email").doesNotExist());
    } finally {
      clock.set(previousTime);
      jdbc.update("delete from users where nickname like ?", prefix + "%");
    }
  }

  @Test
  void adminCanPageThroughRegisteredPlayersWithoutSearching() throws Exception {
    seed();
    var authorization = adminBearer(PASSWORD);
    var prefix = unique();
    var created = IntStream.range(0, 25).mapToObj(i -> user(prefix + i)).toList();

    mvc.perform(get("/api/admin/players").header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.players.length()").value(20))
        .andExpect(jsonPath("$.data.players[0].id").value(created.get(24).getId().toString()))
        .andExpect(jsonPath("$.data.players[19].id").value(created.get(5).getId().toString()))
        .andExpect(jsonPath("$.data.players[0].email").doesNotExist())
        .andExpect(jsonPath("$.data.hasMore").value(true));

    mvc.perform(
            get("/api/admin/players")
                .param("cursor", created.get(5).getId().toString())
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.players[0].id").value(created.get(4).getId().toString()))
        .andExpect(jsonPath("$.data.players[4].id").value(created.get(0).getId().toString()));

    mvc.perform(
            get("/api/admin/players")
                .param("name", prefix)
                .param("order", "OLDEST")
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.players[0].id").value(created.get(0).getId().toString()))
        .andExpect(jsonPath("$.data.players[19].id").value(created.get(19).getId().toString()))
        .andExpect(jsonPath("$.data.hasMore").value(true));

    mvc.perform(
            get("/api/admin/players")
                .param("name", prefix)
                .param("order", "OLDEST")
                .param("cursor", created.get(19).getId().toString())
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.players.length()").value(5))
        .andExpect(jsonPath("$.data.players[0].id").value(created.get(20).getId().toString()))
        .andExpect(jsonPath("$.data.hasMore").value(false));

    mvc.perform(
            get("/api/admin/players")
                .param("cursor", "1")
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.players").isEmpty())
        .andExpect(jsonPath("$.data.hasMore").value(false));

    mvc.perform(
            get("/api/admin/players")
                .param("cursor", "0")
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isBadRequest());
  }

  @Test
  void playerDetailIncludesPersistedGameAndPracticeRecordsForThatPlayer() throws Exception {
    seed();
    var authorization = adminBearer(PASSWORD);
    var player = user(unique());
    var other = user(unique());
    jdbc.update(
        "insert into quiz_best_scores (user_id, difficulty, total_score, correct_count,"
            + " total_count, achieved_at) values (?, 'EASY', 820, 8, 10, '2026-12-07 00:00:00'),"
            + " (?, 'HARD', 940, 9, 10, '2026-12-07 00:00:00')",
        player.getId(),
        other.getId());
    jdbc.update(
        "insert into adventure_records (user_id, score, defeated, duration_ms, achieved_at) values"
            + " (?, 1500, 4, 55000, '2026-12-07 00:00:00')",
        player.getId());
    jdbc.update(
        "insert into course_records (user_id, course, time_ms, achieved_at) values (?, 'NIGHT',"
            + " 27462, '2026-12-07 00:00:00')",
        player.getId());
    jdbc.update(
        "insert into accompaniment_progress (user_id, lesson, mode, best_matched, best_on_time,"
            + " last_practiced_at) values (?, 'pop', 'play', 4, 3, '2026-12-07 00:00:00')",
        player.getId());
    jdbc.update(
        "insert into pop_reading_attempt (user_id, stage, attempt_id, started_at, review_at,"
            + " results) values (?, 'before', ?, 1796601600000, 1796688000000,"
            + " 'onTime,late,tryAgain')",
        player.getId(),
        UUID.randomUUID().toString());
    jdbc.update(
        "insert into scores (user_id, difficulty, total_score, correct_count, total_count,"
            + " created_at) values (?, 'EASY', 650, 6, 10, '2026-12-07 00:00:00')",
        player.getId());
    jdbc.update(
        "insert into chord_reviews (user_id, quiz_chord_id, correct_count, wrong_count,"
            + " leitner_box, due_at, last_seen_at) select ?, min(id), 1, 2, 1, '2020-12-09"
            + " 00:00:00', '2020-12-07 00:00:00' from quiz_chords",
        player.getId());
    jdbc.update(
        "insert into world_warp_stones (user_id, stone) values (?, 'drums')", player.getId());

    mvc.perform(
            get("/api/admin/players/{id}", player.getId())
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.records.quiz.length()").value(1))
        .andExpect(jsonPath("$.data.records.quiz[0].score").value(820))
        .andExpect(jsonPath("$.data.records.adventure.score").value(1500))
        .andExpect(jsonPath("$.data.records.courses[0].course").value("NIGHT"))
        .andExpect(jsonPath("$.data.records.accompaniment[0].bestOnTime").value(3))
        .andExpect(jsonPath("$.data.records.reading[0].completed").value(true))
        .andExpect(jsonPath("$.data.records.reading[0].onTime").value(1))
        .andExpect(jsonPath("$.data.records.recentQuiz[0].score").value(650))
        .andExpect(jsonPath("$.data.records.review.tracked").value(1))
        .andExpect(jsonPath("$.data.records.review.due").value(1))
        .andExpect(jsonPath("$.data.records.awakeWarpStones[0]").value("drums"))
        .andExpect(jsonPath("$.data.records.reading[0].attemptId").doesNotExist());
  }

  @Test
  void adminCanFindAPlayerAndReadOnlyTheOperationalSnapshot() throws Exception {
    seed();
    var authorization = adminBearer(PASSWORD);
    var prefix = unique();
    var player = user(prefix + "_harbor");
    user(prefix + "xother");
    jdbc.update(
        "insert into harbor_ledgers (user_id, ledger) values (?, ?)",
        player.getId(),
        """
{"coins":82,"bait":3,"basket":{"seahorse":2},"discovered":{"seahorse":4},
 "donated":["seahorse"],"wardrobe":{"owned":["tide-sailor"],"look":{"garment":"tide-sailor"}}}
""");

    mvc.perform(
            get("/api/admin/players")
                .param("name", prefix + "_")
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.players.length()").value(1))
        .andExpect(jsonPath("$.data.players[0].id").value(player.getId().toString()))
        .andExpect(jsonPath("$.data.players[0].email").doesNotExist());
    mvc.perform(
            get("/api/admin/players")
                .param("name", "#" + player.getId())
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.players[0].nickname").value(player.getNickname()));
    mvc.perform(
            get("/api/admin/players/{id}", player.getId())
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isOk())
        .andExpect(
            header()
                .string(
                    HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
        .andExpect(jsonPath("$.data.coins").value("82"))
        .andExpect(jsonPath("$.data.fish[0].held").value(2))
        .andExpect(jsonPath("$.data.fish[0].caught").value(4))
        .andExpect(jsonPath("$.data.fish[0].donated").value(true))
        .andExpect(jsonPath("$.data.wardrobe[0]").value("tide-sailor"))
        .andExpect(jsonPath("$.data.equippedFashion.garment").value("tide-sailor"))
        .andExpect(jsonPath("$.data.cast").doesNotExist());
    mvc.perform(
            post("/api/admin/players/{id}", player.getId())
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isMethodNotAllowed());
    mvc.perform(
            get("/api/admin/players/{id}", Long.MAX_VALUE)
                .header(HttpHeaders.AUTHORIZATION, authorization))
        .andExpect(status().isNotFound());
  }

  private void setRole(User user, UserRole role) {
    jdbc.update("update users set role = ? where id = ?", role.name(), user.getId());
  }

  private String bearer(User user, UserRole role) {
    return "Bearer " + tokens.createAccessToken(user.getId(), role);
  }

  private String adminBearer(String password) throws Exception {
    String json =
        mvc.perform(login("ROOT@example.test", password))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return "Bearer " + com.jayway.jsonpath.JsonPath.<String>read(json, "$.data.token");
  }

  private void seed() throws Exception {
    String hash = AdminPassword.hash(PASSWORD);
    assertThat(hash).doesNotContain(PASSWORD);
    try (var connection = dataSource.getConnection()) {
      assertThat(AdminBootstrap.write(connection, EMAIL, hash, false)).isTrue();
    }
    assertThat(
            jdbc.queryForObject(
                "select password_hash from admin_credentials where id = 1", String.class))
        .isEqualTo(hash);
  }

  private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder login(
      String email, String password) {
    return post("/api/admin/auth/login")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
  }

  private User user(String nickname) {
    return users.saveAndFlush(
        User.builder()
            .nickname(nickname)
            .email(nickname + "@example.test")
            .oauthProvider(OAuthProvider.GOOGLE)
            .oauthId(nickname)
            .build());
  }

  private static String unique() {
    return "ops" + UUID.randomUUID().toString().substring(0, 8);
  }
}
