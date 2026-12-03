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
class MusicBoxBroochIntegrationTest {
  @Autowired CharacterService characters;
  @Autowired UserRepository users;

  @Test
  void firstGrantPersistsAndEquipsButReplayRespectsThePlayersOutfit() {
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
    String brooch = CharacterCatalog.MUSICBOX_BROOCH;
    assertThat(characters.grantReward(id, brooch)).isTrue();
    var earned = characters.get(id);
    assertThat(earned.unlocked()).containsExactly(brooch);
    assertThat(earned.appearance().accessory()).isEqualTo(brooch);
    characters.update(id, new AppearanceDto("cream", null, "default", "scarf", null));
    assertThat(characters.grantReward(id, brooch)).isFalse();
    var replay = characters.get(id);
    assertThat(replay.unlocked()).containsExactly(brooch);
    assertThat(replay.appearance().accessory()).isEqualTo("scarf");
  }
}
