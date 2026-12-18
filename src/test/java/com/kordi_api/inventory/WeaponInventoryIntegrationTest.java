package com.kordi_api.inventory;

import static org.assertj.core.api.Assertions.*;

import com.kordi_api.character.dto.AppearanceDto;
import com.kordi_api.character.service.CharacterService;
import com.kordi_api.support.IntegrationTest;
import com.kordi_api.user.entity.OAuthProvider;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.repository.UserRepository;
import com.kordi_api.user.service.UserService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class WeaponInventoryIntegrationTest {
  @Autowired UserService registration;
  @Autowired UserRepository users;
  @Autowired WeaponInventory inventory;
  @Autowired CharacterService characters;
  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;

  private static User account() {
    var tag = "sword-" + Long.toString(System.nanoTime(), 36);
    return User.builder()
        .email(tag + "@test.invalid")
        .nickname(tag)
        .oauthProvider(OAuthProvider.GOOGLE)
        .oauthId(tag)
        .build();
  }

  private void assertGrantedOnce(long userId) {
    assertThat(
            jdbc.queryForList(
                "SELECT quantity FROM user_items WHERE user_id=? AND item_code='cadence'",
                Integer.class,
                userId))
        .containsExactly(1);
    assertThat(
            jdbc.queryForList(
                "SELECT quantity_delta FROM item_history WHERE user_id=? AND item_code='cadence' AND reason='STARTER'",
                Integer.class,
                userId))
        .containsExactly(1);
    assertThat(inventory.forCharacter(userId))
        .containsExactly(
            new OwnedWeapon(
                "cadence",
                "oneHandedSword",
                "normal",
                "cadence_combo",
                "chord_slash",
                0,
                12,
                true));
  }

  @Test
  void registrationAndAppearanceChangesKeepTheSameWeapon() {
    var id = registration.register(account()).getId();
    assertGrantedOnce(id);
    var initial = characters.getMine(id);
    var changed = characters.update(id, new AppearanceDto("mint", null, "smile", null, null));
    assertThat(changed.weapons()).isEqualTo(initial.weapons()).hasSize(1);
    assertThat(changed.unlocked()).doesNotContain("cadence");
    assertGrantedOnce(id);
    assertThat(
            jdbc.queryForObject("SELECT sellable FROM items WHERE code='cadence'", Boolean.class))
        .isFalse();
  }

  @Test
  void registrationRollbackLeavesNoOrphans() {
    var id =
        tx.execute(
            status -> {
              var registered = registration.register(account());
              assertGrantedOnce(registered.getId());
              status.setRollbackOnly();
              return registered.getId();
            });
    assertThat(users.existsById(id)).isFalse();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM item_history WHERE user_id=?", Long.class, id))
        .isZero();
  }

  @Test
  void overlappingGrantsForAnAccountFromAnOldServerAreIdempotent() throws Exception {
    var id = users.saveAndFlush(account()).getId();
    characters.get(id);
    assertThat(
            jdbc.queryForObject("SELECT COUNT(*) FROM user_items WHERE user_id=?", Long.class, id))
        .isZero();
    try (var pool = Executors.newFixedThreadPool(2)) {
      var first = pool.submit(() -> characters.getMine(id));
      var second = pool.submit(() -> characters.getMine(id));
      assertThat(first.get(10, TimeUnit.SECONDS).weapons())
          .hasSize(1)
          .isEqualTo(second.get(10, TimeUnit.SECONDS).weapons());
    }
    inventory.grantStarter(id);
    assertGrantedOnce(id);
  }

  @Test
  void compositeForeignKeyRejectsEquippingAnotherOwnersWeapon() {
    var first = registration.register(account()).getId();
    var second = registration.register(account()).getId();
    var otherWeapon =
        jdbc.queryForObject(
            "SELECT id FROM user_items WHERE user_id=? AND item_code='cadence'",
            Long.class,
            second);
    // Take the other item out of its slot so uniqueness alone cannot reject this attempt.
    jdbc.update("DELETE FROM user_equipment WHERE user_id=?", second);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "UPDATE user_equipment SET user_item_id=? WHERE user_id=?", otherWeapon, first))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertGrantedOnce(first);
  }

  @Test
  void repeatingTheStarterGrantDoesNotReplaceALaterSelection() {
    tx.executeWithoutResult(
        status -> {
          var id = registration.register(account()).getId();
          jdbc.update("INSERT INTO items VALUES ('other-sword','WEAPON',0)");
          jdbc.update(
              "INSERT INTO weapon_definitions (item_code,weapon_type,attack_speed,light_action,heavy_action,light_fp,heavy_fp) VALUES ('other-sword','oneHandedSword','fast','cadence_combo','chord_slash',3,8)");
          jdbc.update(
              "INSERT INTO user_items (user_id,item_code,quantity,acquired_at) VALUES (?,'other-sword',1,UTC_TIMESTAMP(6))",
              id);
          jdbc.update(
              "UPDATE user_equipment SET user_item_id=(SELECT id FROM user_items WHERE user_id=? AND item_code='other-sword') WHERE user_id=?",
              id,
              id);
          inventory.grantStarter(id);
          assertThat(characters.getMine(id).weapons())
              .filteredOn(OwnedWeapon::equipped)
              .containsExactly(
                  new OwnedWeapon(
                      "other-sword",
                      "oneHandedSword",
                      "fast",
                      "cadence_combo",
                      "chord_slash",
                      3,
                      8,
                      true));
          status.setRollbackOnly();
        });
  }
}
