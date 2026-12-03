package com.kordi_api.accompaniment;

import static com.kordi_api.accompaniment.AccompanimentProgressRequest.BarResult.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
