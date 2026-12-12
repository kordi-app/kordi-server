package com.kordi_api.character.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.kordi_api.character.dto.AppearanceDto;
import com.kordi_api.character.entity.CharacterCatalog;
import com.kordi_api.support.IntegrationTest;
import com.kordi_api.user.entity.OAuthProvider;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class CourseRewardIntegrationTest {
  @Autowired CharacterService characters;
  @Autowired UserRepository users;
  @Autowired com.kordi_api.course.repository.CourseRecordRepository records;

  @Test
  void allSixCrownsUnlockWithoutSavingTimes() {
    String tag = "box-" + Long.toString(System.nanoTime(), 36);
    Long id =
        users
            .saveAndFlush(
                User.builder()
                    .email(tag + "@example.test")
                    .nickname(tag)
                    .oauthId(tag)
                    .oauthProvider(OAuthProvider.GOOGLE)
                    .build())
            .getId();

    assertThat(CharacterCatalog.REWARD_HATS).hasSize(6);
    for (var hat : CharacterCatalog.REWARD_HATS.keySet()) {
      assertThat(characters.grantReward(id, hat)).isTrue();
      assertThat(characters.get(id).appearance().hat()).isEqualTo(hat);
      characters.update(id, new AppearanceDto("cream", null, "default", null, null));
      assertThat(characters.grantReward(id, hat)).isFalse();
      assertThat(characters.get(id).appearance().hat()).isNull();
    }
    assertThat(characters.get(id).unlocked())
        .containsExactlyInAnyOrderElementsOf(CharacterCatalog.REWARD_HATS.keySet());
    assertThat(records.findCoursesByUserId(id)).isEmpty();
  }
}
