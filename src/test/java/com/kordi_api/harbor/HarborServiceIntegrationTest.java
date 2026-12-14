package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.kordi_api.support.IntegrationTest;
import com.kordi_api.support.MutableClock;
import com.kordi_api.user.entity.OAuthProvider;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.repository.UserRepository;
import com.kordi_api.world.HallFishingWater.Point;
import com.kordi_api.world.HarborLocations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@IntegrationTest
class HarborServiceIntegrationTest {
  @Autowired HarborService harbor;
  @Autowired UserRepository users;
  @Autowired MutableClock clock;
  @MockitoBean HarborLocations locations;

  Long player() {
    String tag = "fish-" + Long.toString(System.nanoTime(), 36);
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

  HarborLedger.Action act(String type, String site, String id, String item, String slot) {
    return new HarborLedger.Action(type, site, id, item, slot);
  }

  @Test
  void liveFloatSurvivesReloadAndOnlyOneTabCanAdvanceTheSameSearch() {
    long user = player();
    var point = new Point(-.838, 53.733);
    when(locations.permits(user, "cast", "front", point)).thenReturn(true);
    clock.set(Instant.parse("2026-12-08T03:00:00Z").toEpochMilli());
    String id = UUID.randomUUID().toString();
    harbor.change(
        user,
        new HarborLedger.Action("cast", "front", id, null, null, point, true, false, null, true));
    var line = harbor.get(user).ledger().cast;
    assertThat(line.encounter().outcome()).isEqualTo("searching");
    assertThat(line.encounter().fish()).isNull();
    var scan = act("search", "front", id, null, null);
    clock.set(line.bite());
    var next = harbor.change(user, scan).ledger().cast;
    assertThat(next.bite()).isGreaterThan(line.bite());
    assertThat(harbor.change(user, scan).receipt().type()).isEqualTo("stale");
    assertThat(harbor.get(user).ledger().cast.bite()).isEqualTo(next.bite());
  }

  @Test
  void targetedCatchAndAquariumDonationSurviveAnAccountReloadWithoutPayingTwice() {
    long user = player();
    // In front of territory -1:13 at the fixed school time below.
    var point = new Point(-.838, 53.733);
    when(locations.permits(user, "cast", "front", point)).thenReturn(true);
    clock.set(Instant.parse("2026-12-08T03:00:00Z").toEpochMilli());
    harbor.change(user, act("equipFood", null, null, "bottom", null));
    assertThat(harbor.get(user).ledger().food).isEqualTo("bottom");
    // A cast can legitimately be empty or lose the bait. Recast on a fresh school.
    HarborLedger.Cast cast = null;
    for (int attempt = 0; attempt < 60; attempt++) {
      var cmd =
          new HarborLedger.Action(
              "cast", "front", UUID.randomUUID().toString(), null, null, point, true, false);
      cast = harbor.change(user, cmd).ledger().cast;
      if ("bite".equals(cast.encounter().outcome())) break;
      clock.set(cast.end() + HarborSchools.COOLDOWN + 1);
    }
    assertThat(cast.encounter().outcome()).isEqualTo("bite");
    String fish = cast.encounter().fish();
    assertThat(cast.target()).isEqualTo(point);
    assertThat(harbor.get(user).ledger().cast.encounter().fish()).isEqualTo(fish);
    clock.set(cast.bite());
    var reel = act("reel", "front", cast.id(), null, null);
    assertThat(harbor.change(user, reel).receipt().fish()).isEqualTo(fish);
    assertThat(harbor.change(user, reel).receipt().type()).isEqualTo("stale");
    var donate = act("donateFish", null, null, fish, null);
    assertThat(harbor.change(user, donate).receipt().type()).isEqualTo("donatedFish");
    assertThat(harbor.change(user, donate).receipt().type()).isEqualTo("owned");
    var reopened = harbor.get(user).ledger();
    assertThat(reopened.donated).containsExactly(fish);
    assertThat(reopened.basket).containsEntry(fish, 0);
    assertThat(reopened.discovered).containsEntry(fish, 1);
    assertThat(reopened.records.get(fish).last())
        .isEqualTo(
            HarborLedger.specimen(
                fish, cast.shadow(), cast.school(), cast.encounter().generation()));
    assertThat(reopened.replacements.get(cast.shadow()).generation())
        .isEqualTo(cast.encounter().generation() + 1);
    assertThat(reopened.records.get(fish).longest())
        .isEqualTo(reopened.records.get(fish).heaviest());
    var other = harbor.get(player()).ledger();
    assertThat(other.donated).isEmpty();
    assertThat(other.replacements).isEmpty();
  }

  @Test
  void catchSellAndConcurrentPurchasePersistOnceAcrossSessions() throws Exception {
    Long user = player();
    when(locations.permits(eq(user), anyString(), nullable(String.class))).thenReturn(true);
    var sale = act("sell", null, null, null, null);
    int price = HarborCatalog.item("tide-sailor").price();
    while (HarborCatalog.value(harbor.get(user).ledger().basket) < price) {
      String id = UUID.randomUUID().toString();
      var cast = harbor.change(user, act("cast", "front", id, null, null)).ledger().cast;
      clock.set(cast.bite());
      var reel = act("reel", "front", id, null, null);
      assertThat(harbor.change(user, reel).receipt().type()).isEqualTo("caught");
      assertThat(harbor.change(user, reel).receipt().type()).isEqualTo("stale");
    }
    long coins = harbor.change(user, sale).ledger().coins;
    assertThat(coins).isGreaterThanOrEqualTo(price);
    assertThat(harbor.change(user, sale).receipt().type()).isEqualTo("empty");
    assertThatThrownBy(
            () -> harbor.change(user, act("buyFashion", null, null, "tide-sailor", null)))
        .isInstanceOf(com.kordi_api.global.exception.CoreException.class);
    assertThat(harbor.get(user).ledger().coins).isEqualTo(coins);
    var order =
        new HarborLedger.Action(
            "buyFashion", null, null, "tide-sailor", null, null, null, null, price);
    try (var pool = Executors.newFixedThreadPool(2)) {
      Callable<String> click = () -> harbor.change(user, order).receipt().type();
      var results = pool.invokeAll(List.of(click, click));
      assertThat(List.of(results.get(0).get(), results.get(1).get()))
          .containsExactlyInAnyOrder("owned", "bought");
    }
    assertThat(harbor.get(user).ledger().coins).isEqualTo(coins - price);
    assertThat(harbor.look(user)).containsEntry("garment", "tide-sailor");
    assertThat(harbor.get(player()).ledger().wardrobe.owned).isEmpty();
    harbor.change(user, act("removeFashion", null, null, null, "garment"));
    assertThat(harbor.look(user)).isEmpty();
    assertThat(
            harbor
                .change(user, act("wearFashion", null, null, "aurora-mantle", null))
                .receipt()
                .type())
        .isEqualTo("stale");
    assertThat(harbor.get(user).ledger().wardrobe.owned).containsExactly("tide-sailor");
  }

  @Test
  void offlineOrWrongLocationCannotStartEarning() {
    Long user = player();
    assertThatThrownBy(
            () ->
                harbor.change(user, act("cast", "front", UUID.randomUUID().toString(), null, null)))
        .isInstanceOf(com.kordi_api.global.exception.CoreException.class);
    assertThat(harbor.get(user).ledger().cast).isNull();
  }
}
