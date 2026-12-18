package com.kordi_api.inventory;

import static org.assertj.core.api.Assertions.*;

import com.kordi_api.character.dto.AppearanceDto;
import com.kordi_api.character.entity.CharacterCatalog;
import com.kordi_api.character.service.CharacterService;
import com.kordi_api.global.exception.CoreException;
import com.kordi_api.support.IntegrationTest;
import com.kordi_api.user.entity.OAuthProvider;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.service.UserService;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@IntegrationTest
class GearInventoryIntegrationTest {
  @Autowired CharacterService characters;
  @Autowired UserService registration;
  @Autowired JdbcTemplate jdbc;

  private long register() {
    String tag = "gear-" + Long.toString(System.nanoTime(), 36);
    return registration
        .register(
            User.builder()
                .email(tag + "@test.invalid")
                .nickname(tag)
                .oauthProvider(OAuthProvider.GOOGLE)
                .oauthId(tag)
                .build())
        .getId();
  }

  private List<String> equipped(long owner) {
    return jdbc.queryForList(
        """
        SELECT b.item_code FROM user_equipment e
        JOIN user_items b ON b.id=e.user_item_id AND b.user_id=e.user_id
        WHERE e.user_id=?
        """,
        String.class,
        owner);
  }

  @Test
  void signupGrantsOnlyFreePiecesAndDoesNotChangeRewardProgress() {
    long id = register();
    var codes =
        jdbc.queryForList(
            "SELECT item_code FROM user_items WHERE user_id=? AND item_code <> 'cadence'",
            String.class,
            id);
    assertThat(codes).hasSize(7).containsExactlyInAnyOrderElementsOf(CharacterCatalog.BASIC_GEAR);
    assertThat(characters.getMine(id).unlocked()).isEmpty();
    assertThat(equipped(id)).containsExactly("cadence");
    characters.update(id, new AppearanceDto("cream", "beret", "default", "scarf", null));
    assertThatThrownBy(
            () ->
                characters.update(
                    id, new AppearanceDto("mint", "crown", "smile", null, "moon-whale")))
        .isInstanceOf(CoreException.class);
    assertThat(equipped(id)).containsExactlyInAnyOrder("cadence", "beret", "scarf");
  }

  @Test
  void anEarnedPetSurvivesRemovalAndIsNeverGrantedAgainOnReplay() throws Exception {
    long id = register();
    try (var pool = Executors.newFixedThreadPool(2)) {
      Callable<Boolean> claim = () -> characters.grantReward(id, "moon-whale");
      var results = pool.invokeAll(List.of(claim, claim));
      assertThat(List.of(results.get(0).get(), results.get(1).get()))
          .containsExactlyInAnyOrder(true, false);
    }
    assertThat(equipped(id)).containsExactlyInAnyOrder("cadence", "moon-whale");
    characters.update(id, new AppearanceDto("mint", "ribbon", "smile", null, null));
    assertThat(characters.grantReward(id, "moon-whale")).isFalse();
    assertThat(characters.getMine(id).unlocked()).containsExactly("moon-whale");
    assertThat(characters.get(id).appearance().pet()).isNull();
    assertThat(equipped(id)).containsExactlyInAnyOrder("cadence", "ribbon");
    assertThat(
            jdbc.queryForList(
                "SELECT reason FROM item_history WHERE user_id=? AND item_code='moon-whale'",
                String.class,
                id))
        .containsExactly("REWARD");
    long other = register();
    assertThatThrownBy(
            () ->
                characters.update(
                    other, new AppearanceDto("cream", null, "default", null, "moon-whale")))
        .isInstanceOf(CoreException.class);
  }

  @Test
  void accountEquipmentIsAuthoritativeWhenTheCompatibilityCopyIsStale() {
    long id = register();
    characters.grantReward(id, "star-crown");
    characters.grantReward(id, "gold-necklace");
    jdbc.update(
        "UPDATE character_appearances SET hat=NULL,accessory='glasses',pet='moon-whale' WHERE user_id=?",
        id);
    var profile = characters.get(id);
    assertThat(profile.appearance().hat()).isEqualTo("star-crown");
    assertThat(profile.appearance().accessory()).isEqualTo("gold-necklace");
    assertThat(profile.appearance().pet()).isNull();
    assertThat(profile.unlocked()).containsExactly("gold-necklace", "star-crown");
  }
}
