package com.kordi_api.accompaniment;

import static com.kordi_api.accompaniment.AccompanimentProgressRequest.BarResult.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.support.IntegrationTest;
import com.kordi_api.user.entity.OAuthProvider;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.repository.UserRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class AccompanimentProgressIntegrationTest {

  @Autowired AccompanimentProgressService service;
  @Autowired UserRepository users;

  @Test
  void retainsBestResultsSeparatelyForEachModeAndAccount() {
    Long me = newUser();
    Long other = newUser();
    service.record(
        me, new AccompanimentProgressRequest("jazz", "guided", List.of(ON_TIME, LATE, LATE)));
    var best =
        service.record(
            me,
            new AccompanimentProgressRequest("jazz", "guided", List.of(ON_TIME, ON_TIME, MISSED)));
    service.record(
        me, new AccompanimentProgressRequest("jazz", "play", List.of(MISSED, MISSED, MISSED)));

    assertThat(best.bestMatched()).isEqualTo(3);
    assertThat(best.bestOnTime()).isEqualTo(2);
    assertThat(service.findAll(me)).hasSize(2);
    assertThat(service.findAll(other)).isEmpty();
  }

  @Test
  void keepsTheLongerChartsSeparateFromTheOriginalLessons() {
    Long me = newUser();
    service.record(
        me,
        new AccompanimentProgressRequest(
            "pop8", "play", java.util.Collections.nCopies(8, ON_TIME)));
    service.record(
        me,
        new AccompanimentProgressRequest("jazz2", "guided", List.of(ON_TIME, LATE, MISSED, LATE)));

    assertThat(service.findAll(me)).extracting("lesson").containsExactlyInAnyOrder("pop8", "jazz2");
  }

  @Test
  void rejectsAnAttemptWithTheWrongNumberOfBars() {
    Long me = newUser();
    assertThatThrownBy(
            () ->
                service.record(
                    me,
                    new AccompanimentProgressRequest(
                        "pop", "play", List.of(ON_TIME, ON_TIME, ON_TIME))))
        .isInstanceOf(CoreException.class);
    assertThat(service.findAll(me)).isEmpty();
  }

  @Autowired PopReadingService reading;
  @Autowired com.kordi_api.support.MutableClock clock;

  @Test
  void checksUseTheFirstTakeAndUnlockFollowupAtTheLearnersNextMidnight() {
    var before = PopReadingController.Stage.before;
    var practice = PopReadingController.Stage.practice;
    var after = PopReadingController.Stage.after;
    var followup = PopReadingController.Stage.followup;
    var right = PopReadingController.Outcome.onTime;
    var eight = java.util.Collections.nCopies(8, right);
    Long me = newUser();
    Long other = newUser();
    UUID take = UUID.randomUUID();
    var zone = "Asia/Seoul";
    long oldTime = clock.millis();
    try {
      clock.set(java.time.Instant.parse("2026-12-03T14:59:00Z").toEpochMilli());
      reading.update(me, new PopReadingController.PopReadingCommand(before, take, zone, null));
      assertThatThrownBy(
              () ->
                  reading.update(
                      me,
                      new PopReadingController.PopReadingCommand(
                          before, UUID.randomUUID(), zone, null)))
          .isInstanceOf(CoreException.class);
      assertThatThrownBy(
              () ->
                  reading.update(
                      me, new PopReadingController.PopReadingCommand(after, take, zone, null)))
          .isInstanceOf(CoreException.class);
      reading.update(me, new PopReadingController.PopReadingCommand(before, take, zone, eight));
      reading.update(me, new PopReadingController.PopReadingCommand(before, take, zone, eight));
      assertThatThrownBy(
              () ->
                  reading.update(
                      me,
                      new PopReadingController.PopReadingCommand(before, take, zone, List.of())))
          .isInstanceOf(CoreException.class);
      reading.update(
          me,
          new PopReadingController.PopReadingCommand(practice, take, zone, List.of(right, right)));
      reading.update(me, new PopReadingController.PopReadingCommand(after, take, zone, null));
      reading.update(me, new PopReadingController.PopReadingCommand(after, take, zone, eight));
      assertThatThrownBy(
              () ->
                  reading.update(
                      me, new PopReadingController.PopReadingCommand(followup, take, zone, null)))
          .isInstanceOf(CoreException.class);
      clock.set(java.time.Instant.parse("2026-12-03T15:00:00Z").toEpochMilli());
      assertThat(
              reading.update(
                  me, new PopReadingController.PopReadingCommand(followup, take, zone, null)))
          .hasSize(4);
      assertThat(reading.list(other)).isEmpty();
    } finally {
      clock.set(oldTime);
    }
  }

  @Autowired org.springframework.web.context.WebApplicationContext context;

  @Test
  void readingEndpointReservesOnlyForTheSignedInUserAndRejectsAnInvalidScore() throws Exception {
    var mvc =
        org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(context)
            .apply(springSecurity())
            .build();
    var auth =
        org.springframework.security.authentication.UsernamePasswordAuthenticationToken
            .authenticated(newUser(), null, List.of());
    String endpoint = "/api/accompaniment/pop-reading";
    String body =
        """
        {"stage":"before","attemptId":"%s","timeZone":"Asia/Seoul","results":null}
        """
            .formatted(UUID.randomUUID());
    mvc.perform(get(endpoint)).andExpect(status().isUnauthorized());
    mvc.perform(
            put(endpoint).with(authentication(auth)).contentType("application/json").content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[0].stage").value("before"))
        .andExpect(jsonPath("$.data[0].results").value(org.hamcrest.Matchers.nullValue()));
    mvc.perform(get(endpoint).with(authentication(auth)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(1));
    mvc.perform(
            put(endpoint)
                .with(authentication(auth))
                .contentType("application/json")
                .content(body.replace("null", "[\"unknown\"]")))
        .andExpect(status().isBadRequest());
  }

  @Test
  void roadmapKeepsSuccessfulTakesAcrossSessionsAndScopesThemToTheAccount() {
    Long me = newUser();
    var shapes = new AccompanimentProgressRequest("popshape", "guided", List.of(MATCHED, MATCHED));
    var onBeat = List.of(ON_TIME, ON_TIME, LATE, ON_TIME);
    service.record(me, shapes);
    service.record(me, shapes);
    service.record(me, new AccompanimentProgressRequest("poppulse", "guided", onBeat));
    service.record(me, new AccompanimentProgressRequest("popchart", "play", onBeat));
    service.record(me, new AccompanimentProgressRequest("popfg", "play", onBeat));
    assertThatThrownBy(
            () -> service.record(me, new AccompanimentProgressRequest("popfg", "guided", onBeat)))
        .isInstanceOf(CoreException.class);
    assertThat(service.findAll(me)).hasSize(4);
    assertThat(service.findAll(newUser())).isEmpty();
    assertThatThrownBy(
            () ->
                service.record(
                    me,
                    new AccompanimentProgressRequest(
                        "popchart", "play", List.of(ON_TIME, ON_TIME, ON_TIME, MISSED))))
        .isInstanceOf(CoreException.class);
    assertThatThrownBy(
            () ->
                service.record(
                    me,
                    new AccompanimentProgressRequest(
                        "popchart", "play", List.of(LATE, LATE, ON_TIME, ON_TIME))))
        .isInstanceOf(CoreException.class);
    assertThatThrownBy(
            () ->
                service.record(me, new AccompanimentProgressRequest("popchart", "guided", onBeat)))
        .isInstanceOf(CoreException.class);
  }

  @Test
  void jazzPracticeKeepsKeysFormsAndChartLengthsSeparate() {
    Long me = newUser();
    for (String lesson : List.of("ja0", "jb0", "ja11")) {
      service.record(
          me, new AccompanimentProgressRequest(lesson, "play", List.of(ON_TIME, LATE, ON_TIME)));
    }
    service.record(
        me, new AccompanimentProgressRequest("jshort11", "play", List.of(ON_TIME, LATE)));
    assertThat(service.findAll(me)).hasSize(4);
    for (String invalid : List.of("ja12", "ja00", "jshort11", "jinvalid")) {
      assertThatThrownBy(
              () ->
                  service.record(
                      me,
                      new AccompanimentProgressRequest(
                          invalid, "guided", List.of(ON_TIME, ON_TIME, ON_TIME))))
          .isInstanceOf(CoreException.class);
    }
  }

  private Long newUser() {
    String tag = "piano-" + UUID.randomUUID();
    return users
        .saveAndFlush(
            User.builder()
                .email(tag + "@example.test")
                .nickname(tag)
                .oauthId(tag)
                .oauthProvider(OAuthProvider.GOOGLE)
                .build())
        .getId();
  }
}
