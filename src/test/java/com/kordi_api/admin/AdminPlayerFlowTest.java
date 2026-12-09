package com.kordi_api.admin;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.kordi_api.global.security.jwt.JwtTokenProvider;
import com.kordi_api.support.IntegrationTest;
import com.kordi_api.user.entity.OAuthProvider;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.entity.UserRole;
import com.kordi_api.user.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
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
  @Autowired AdminSessions sessions;
  MockMvc mvc;

  @BeforeEach
  void setup() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void everyAdminReadRejectsGuestsAndRegularMembers() throws Exception {
    var user = user(unique());
    for (var url :
        new String[] {
          "/api/admin/session", "/api/admin/players?name=a", "/api/admin/players/" + user.getId()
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
    var adminSession = adminBearer(actor);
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
  void aPreviouslyIssuedAdminTokenStopsWorkingAfterRoleRevocation() throws Exception {
    var actor = user(unique());
    setRole(actor, UserRole.ADMIN);
    var oldToken = adminBearer(actor);
    mvc.perform(get("/api/admin/session").header(HttpHeaders.AUTHORIZATION, oldToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.nickname").value(actor.getNickname()));
    setRole(actor, UserRole.USER);
    mvc.perform(get("/api/admin/players?name=a").header(HttpHeaders.AUTHORIZATION, oldToken))
        .andExpect(status().isForbidden());
  }

  @Test
  void adminCanFindAPlayerAndReadOnlyTheOperationalSnapshot() throws Exception {
    var actor = user(unique());
    setRole(actor, UserRole.ADMIN);
    var authorization = adminBearer(actor);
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

  private String adminBearer(User user) {
    String nonce = "n".repeat(43);
    String code = sessions.issueCode(users.findById(user.getId()).orElseThrow(), nonce);
    return "Bearer " + sessions.exchange(code, nonce).token();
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
