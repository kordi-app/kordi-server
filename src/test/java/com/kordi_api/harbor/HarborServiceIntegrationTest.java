package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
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
  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
  @Autowired com.kordi_api.character.service.CharacterService characters;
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
    assertThat(
            jdbc.queryForList(
                "SELECT reason FROM item_history WHERE user_id=? AND item_code='tide-sailor'",
                String.class,
                user))
        .containsExactly("SHOP");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_equipment WHERE user_id=? AND slot='GARMENT'",
                Long.class,
                user))
        .isOne();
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
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_equipment WHERE user_id=? AND slot='GARMENT'",
                Long.class,
                user))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT quantity FROM user_items WHERE user_id=? AND item_code='tide-sailor'",
                Integer.class,
                user))
        .isOne();
  }

  @Test
  void removingTailorPiecesRevealsBaseGearAndLeavesThePetEquipped() {
    var id = player();
    characters.grantReward(id, "star-crown");
    characters.grantReward(id, "gold-necklace");
    characters.grantReward(id, "moon-whale");
    jdbc.update(
        "INSERT INTO harbor_ledgers(user_id,ledger) VALUES (?,?)",
        id,
        """
        {"coins":1000,"wardrobe":{"look":{"headwear":"buoy-cap"},"owned":["buoy-cap","pearl-collar"]}}
        """);
    harbor.change(id, act("wearFashion", null, null, "pearl-collar", null));
    assertThat(harbor.look(id))
        .containsEntry("headwear", "buoy-cap")
        .containsEntry("trinket", "pearl-collar");
    jdbc.update(
        "UPDATE harbor_ledgers SET ledger=JSON_REMOVE(ledger,'$.wardrobe') WHERE user_id=?", id);
    assertThat(harbor.look(id))
        .containsEntry("headwear", "buoy-cap")
        .containsEntry("trinket", "pearl-collar");
    harbor.change(id, act("removeFashion", null, null, null, "headwear"));
    harbor.change(id, act("removeFashion", null, null, null, "trinket"));
    assertThat(harbor.look(id)).isEmpty();
    var appearance = characters.getMine(id).appearance();
    assertThat(appearance.hat()).isEqualTo("star-crown");
    assertThat(appearance.accessory()).isEqualTo("gold-necklace");
    assertThat(appearance.pet()).isEqualTo("moon-whale");
    assertThat(harbor.get(id).ledger().coins).isEqualTo(1000);
    assertThat(harbor.get(id).ledger().wardrobe.owned)
        .containsExactlyInAnyOrder("buoy-cap", "pearl-collar");
  }

  @Test
  void allTailorItemsHaveTheirClientsSlotInTheInventoryCatalog() {
    var catalog =
        jdbc.queryForMap(
            "SELECT COUNT(*) AS total FROM items WHERE kind IN ('TRINKET','HEADWEAR','GARMENT')");
    int size = 0;
    for (String slot : List.of("garment", "headwear", "trinket")) {
      var expected =
          switch (slot) {
            case "garment" -> HarborCatalog.ECONOMY.garment();
            case "headwear" -> HarborCatalog.ECONOMY.headwear();
            default -> HarborCatalog.ECONOMY.trinket();
          };
      assertThat(
              jdbc.queryForList(
                  "SELECT code FROM items WHERE kind=?",
                  String.class,
                  slot.toUpperCase(java.util.Locale.ROOT)))
          .containsExactlyInAnyOrderElementsOf(expected.keySet());
      size += expected.size();
    }
    assertThat(catalog.get("total")).isEqualTo((long) size);
  }

  private long shopper(int coins) {
    long id = player();
    when(locations.permits(id, "buyPotion", null)).thenReturn(true);
    when(locations.permits(id, "usePotion", null)).thenReturn(true);
    jdbc.update(
        "INSERT INTO harbor_ledgers(user_id,ledger) VALUES (?,JSON_OBJECT('coins',?))", id, coins);
    return id;
  }

  private HarborLedger.Action shop(
      String type, String item, int count, Integer quote, long version) {
    return new HarborLedger.Action(
        type, null, null, item, null, null, null, null, quote, null, null, count, version);
  }

  private List<String> receipts(long owner) {
    return jdbc.queryForList(
        """
      SELECT CONCAT(item_code,'/',reason,'/',quantity_delta) FROM item_history
      WHERE user_id=? AND event_key LIKE 'potion:%' ORDER BY id
      """,
        String.class, owner);
  }

  @Test
  void potionCodesMatchPricesAndOnlySuccessfulTransactionsChangeStock() {
    assertThat(HarborLedger.Potions.CODES.keySet())
        .isEqualTo(HarborCatalog.ECONOMY.potions().keySet());
    assertThat(jdbc.queryForList("SELECT code FROM items WHERE kind='CONSUMABLE'", String.class))
        .containsExactlyInAnyOrderElementsOf(HarborLedger.Potions.CODES.values());
    long user = shopper(26);
    assertThat(harbor.change(user, shop("buyPotion", "health", 3, 18, 0)).receipt().type())
        .isEqualTo("potionBought");
    harbor.change(user, shop("buyPotion", "focus", 2, 8, 1));
    assertThat(harbor.change(user, shop("buyPotion", "revival", 1, 30, 2)).receipt().type())
        .isEqualTo("poor");
    assertThat(harbor.change(user, shop("usePotion", "revival", 1, null, 2)).receipt().type())
        .isEqualTo("empty");
    assertThatThrownBy(() -> harbor.change(user, shop("buyPotion", "health", 3, 1, 2)))
        .isInstanceOf(CoreException.class);
    harbor.change(user, shop("usePotion", "health", 1, null, 2));
    var saved = harbor.get(user).ledger();
    assertThat(saved.potions).isEqualTo(new HarborLedger.Potions(2, 2, 0, 3));
    assertThat(saved.coins).isZero();
    assertThat(receipts(user))
        .containsExactly("health-potion/SHOP/3", "focus-potion/SHOP/2", "health-potion/USE/-1");
    assertThat(harbor.get(shopper(10)).ledger().potions)
        .isEqualTo(new HarborLedger.Potions(0, 0, 0, 0));
  }

  private void race(long user, HarborLedger.Action action, String expected) throws Exception {
    try (var pool = Executors.newFixedThreadPool(2)) {
      Callable<String> request =
          () -> {
            try {
              return harbor.change(user, action).receipt().type();
            } catch (CoreException conflict) {
              assertThat(conflict.getErrorCode()).isEqualTo(CoreExceptionCode.DATA_CONFLICT);
              return "conflict";
            }
          };
      var replies = pool.invokeAll(List.of(request, request));
      assertThat(List.of(replies.get(0).get(), replies.get(1).get()))
          .containsExactlyInAnyOrder(expected, "conflict");
    }
  }

  @Test
  void racingTabsPayAndSpendOnceAndDepletionKeepsTheVersionAndReceipts() throws Exception {
    long user = shopper(120);
    race(user, shop("buyPotion", "revival", 1, 30, 0), "potionBought");
    assertThat(harbor.get(user).ledger().coins).isEqualTo(90);
    race(user, shop("usePotion", "revival", 1, null, 1), "potionUsed");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_items WHERE user_id=? AND item_code='revival-stone'",
                Long.class,
                user))
        .isZero();
    // A stale copy cannot restore the last stone.
    jdbc.update(
        "UPDATE harbor_ledgers SET ledger=JSON_SET(ledger,'$.potions.revival',5) WHERE user_id=?",
        user);
    assertThat(harbor.get(user).ledger().potions).isEqualTo(new HarborLedger.Potions(0, 0, 0, 2));
    assertThat(harbor.change(user, shop("usePotion", "revival", 1, null, 2)).receipt().type())
        .isEqualTo("empty");
    harbor.change(user, shop("buyPotion", "revival", 2, 60, 2));
    var saved = harbor.get(user).ledger();
    assertThat(saved.coins).isEqualTo(30);
    assertThat(saved.potions).isEqualTo(new HarborLedger.Potions(0, 0, 2, 3));
    assertThat(receipts(user))
        .containsExactly("revival-stone/SHOP/1", "revival-stone/USE/-1", "revival-stone/SHOP/2");
  }

  @Test
  void aReceiptFailureRollsBackTheStockAndWalletTogether() {
    long user = shopper(50);
    jdbc.update(
        "INSERT INTO inventory_operations(user_id,event_key,reason,created_at) VALUES (?,'potion:1','SHOP',UTC_TIMESTAMP(6))",
        user);
    jdbc.update(
        """
        INSERT INTO item_history (user_id,item_code,event_key,reason,quantity_delta,created_at)
        VALUES (?,'focus-potion','potion:1','SHOP',1,UTC_TIMESTAMP(6))
        """,
        user);
    assertThatThrownBy(() -> harbor.change(user, shop("buyPotion", "health", 2, 12, 0)))
        .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    var saved = harbor.get(user).ledger();
    assertThat(saved.coins).isEqualTo(50);
    assertThat(saved.potions).isEqualTo(new HarborLedger.Potions(0, 0, 0, 0));
    assertThat(receipts(user)).containsExactly("focus-potion/SHOP/1");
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

  @Test
  void aVaultStackIsNeverSpentOrMergedWithABagPurchase() {
    long user = shopper(50);
    jdbc.update(
        """
        INSERT INTO user_items(user_id,item_code,quantity,storage_kind,place,acquired_at)
        VALUES (?,'health-potion',7,'STACK','VAULT',UTC_TIMESTAMP(6))
        """,
        user);
    assertThat(harbor.get(user).ledger().potions.health()).isZero();
    harbor.change(user, shop("buyPotion", "health", 2, 12, 0));
    harbor.change(user, shop("usePotion", "health", 1, null, 1));
    harbor.change(user, shop("usePotion", "health", 1, null, 2));
    assertThat(harbor.get(user).ledger().potions.health()).isZero();
    assertThat(
            jdbc.queryForList(
                "SELECT quantity FROM user_items WHERE user_id=? AND item_code='health-potion'",
                Integer.class,
                user))
        .containsExactly(7);
    assertThat(
            jdbc.queryForList(
                "SELECT note_delta FROM inventory_operations WHERE user_id=? AND event_key LIKE 'potion:%' ORDER BY event_key",
                Long.class, user))
        .containsExactly(-12L, 0L, 0L);
  }

  private HarborLedger.Action revive(long generation, long potionVersion) {
    return new HarborLedger.Action(
        "usePotion",
        null,
        Long.toString(generation),
        "revival",
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        1,
        potionVersion);
  }

  @Test
  void aFallPersistsAcrossReadsAndOnlyASuccessfulStoneResolvesThatLife() {
    long id = shopper(100);
    long other = player();
    var fall = new HuntRecovery.Report(0L, HuntRecovery.Event.FALL);
    assertThat(harbor.recovery(id)).isEqualTo(HuntRecovery.INITIAL);
    assertThat(harbor.report(id, fall)).isEqualTo(new HuntRecovery(0, true));
    assertThat(harbor.get(id).ledger().coins).isEqualTo(100);
    assertThat(harbor.change(id, revive(0, 0)).receipt().type()).isEqualTo("empty");
    assertThat(harbor.recovery(other)).isEqualTo(HuntRecovery.INITIAL);
    harbor.change(id, shop("buyPotion", "revival", 2, 60, 0));
    assertThat(harbor.recovery(id)).isEqualTo(new HuntRecovery(0, true));
    assertThatThrownBy(() -> harbor.change(id, revive(0, 0))).isInstanceOf(CoreException.class);
    assertThatThrownBy(() -> harbor.change(id, revive(2, 1))).isInstanceOf(CoreException.class);
    assertThat(harbor.report(id, fall)).isEqualTo(new HuntRecovery(0, true));
    assertThat(harbor.change(id, revive(0, 1)).receipt().type()).isEqualTo("potionUsed");
    assertThat(harbor.recovery(id)).isEqualTo(new HuntRecovery(1, false));
    assertThat(harbor.report(id, fall)).isEqualTo(new HuntRecovery(1, false));
    assertThatThrownBy(() -> harbor.change(id, revive(0, 2))).isInstanceOf(CoreException.class);
    harbor.report(id, new HuntRecovery.Report(0L, HuntRecovery.Event.RETURN));
    assertThat(harbor.get(id).ledger().coins).isEqualTo(40);
    assertThat(defeatDeltas(id)).isEmpty();
    assertThat(harbor.get(id).ledger().potions.revival()).isEqualTo(1);
    assertThat(receipts(id)).containsExactly("revival-stone/SHOP/2", "revival-stone/USE/-1");
  }

  @Test
  void aVillageArrivalCanBeatTheFallRequestButCannotResolveANewerFall() {
    long id = shopper(50);
    harbor.change(id, shop("buyPotion", "revival", 1, 30, 0));
    var arrival = new HuntRecovery.Report(0L, HuntRecovery.Event.RETURN);
    assertThat(harbor.report(id, arrival)).isEqualTo(new HuntRecovery(1, false));
    assertThat(harbor.report(id, new HuntRecovery.Report(0L, HuntRecovery.Event.FALL)))
        .isEqualTo(new HuntRecovery(1, false));
    harbor.report(id, new HuntRecovery.Report(1L, HuntRecovery.Event.FALL));
    assertThat(harbor.report(id, arrival)).isEqualTo(new HuntRecovery(1, true));
    assertThat(harbor.report(id, new HuntRecovery.Report(1L, HuntRecovery.Event.RETURN)))
        .isEqualTo(new HuntRecovery(2, false));
    assertThatThrownBy(() -> harbor.change(id, revive(1, 1))).isInstanceOf(CoreException.class);
    var saved = harbor.get(id).ledger();
    assertThat(saved.coins).isZero();
    assertThat(defeatDeltas(id)).containsExactly(-20L);
    assertThat(saved.potions.revival()).isEqualTo(1);
    assertThat(receipts(id)).containsExactly("revival-stone/SHOP/1");
  }

  private List<Long> defeatDeltas(long id) {
    return jdbc.queryForList(
        "SELECT note_delta FROM inventory_operations WHERE user_id=? AND reason='HUNT_DEFEAT' ORDER BY created_at",
        Long.class,
        id);
  }

  @Test
  void onlyTheFirstVillageReturnLosesNotesEvenWhenTwoTabsConfirmTogether() throws Exception {
    long id = shopper(10030);
    long other = shopper(9);
    harbor.change(id, shop("buyPotion", "revival", 1, 30, 0));
    var fall = new HuntRecovery.Report(0L, HuntRecovery.Event.FALL);
    var arrival = new HuntRecovery.Report(0L, HuntRecovery.Event.RETURN);
    harbor.report(id, fall);
    assertThat(harbor.get(id).ledger().coins).isEqualTo(10000);
    assertThatThrownBy(() -> harbor.change(id, revive(0, 0))).isInstanceOf(CoreException.class);
    assertThat(harbor.get(id).ledger().coins).isEqualTo(10000);
    try (var pool = Executors.newFixedThreadPool(2)) {
      Callable<HuntRecovery> confirm = () -> harbor.report(id, arrival);
      for (var future : pool.invokeAll(List.of(confirm, confirm))) {
        assertThat(future.get()).isEqualTo(new HuntRecovery(1, false));
      }
    }
    assertThat(harbor.get(id).ledger().coins).isZero();
    assertThat(harbor.get(id).ledger().potions.revival()).isEqualTo(1);
    assertThat(harbor.get(other).ledger().coins).isEqualTo(9);
    jdbc.update(
        "UPDATE harbor_ledgers SET ledger=JSON_SET(ledger,'$.coins',12) WHERE user_id=?", id);
    harbor.report(id, arrival);
    harbor.report(id, fall);
    assertThat(harbor.get(id).ledger().coins).isEqualTo(12);
    assertThat(defeatDeltas(id)).containsExactly(-10000L);
  }
}
