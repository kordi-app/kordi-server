package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;

import com.kordi_api.world.HallFishingWater;
import com.kordi_api.world.HallFishingWater.Point;
import java.time.Instant;
import java.util.Random;
import org.junit.jupiter.api.Test;

class HarborHabitatTest {
  private static final String LINE = "12345678-1234-1234-1234-123456789abc";
  private final Random random = new Random(4);

  private final Random ordinary =
      new Random(0) {
        @Override
        public double nextDouble() {
          return .6;
        }
      };

  @Test
  void creekRocksAndReefMatchGuestSpeciesAndSplashCoordinates() {
    assertThat(
            FishingEncounters.swimmable(
                "front",
                HarborSchools.cell(3, 13).point(),
                FishingEncounters.CATALOG.species().get("blueTang")))
        .isFalse();
    checkSplash("front", 3, 14, 1796706000000L, "seahorse", 13.3101416571, 56.4376156330);
    checkSplash("front", 6, 17, 1796706000000L, "goby", 25.0901382656, 67.8946848558);
    checkSplash("north", 8, -26, 1796706000000L, "smelt", 36.6532591328, -97.0678244405);
    checkSplash("stream", 10, -4, 1796799600000L, "crayfish", 42.3229386062, -13.7884994116);
  }

  @Test
  void allOpenWaterSpeciesKeepTheirOriginalOddsEvenAtTheDeepPiers() {
    for (String site : new String[] {"front", "north"}) {
      for (long at : new long[] {1796698800000L, 1796706000000L}) {
        for (int i = 0; i < 2048; i++) {
          double roll = (i + .5) / 2048;
          var expected = HarborCatalog.seasonalAt(site, roll, at);
          assertThat(HarborCatalog.seasonalAt(site, roll, at, null, 12)).isEqualTo(expected);
          assertThat(HarborCatalog.seasonalAt(site, roll, at, null, 20)).isEqualTo(expected);
        }
      }
    }
  }

  @Test
  void deepPierCastsCatchTheSameVisiblePredatorsAsTheGuest() {
    // The client derives these targets from the moving shadow, .8 units ahead.
    deepCatch("front", 1796706000000L, new Point(27.75519674, 68.43681004), "7:17", "barracuda");
    deepCatch("north", 1797055200000L, new Point(38.95773112, -99.79346700), "8:-25", "dogfish");
    deepCatch("front", 1796835600000L, new Point(126.66375019, -.71644627), "33:0", "barracuda");
    deepCatch(
        "north",
        1796803200000L,
        new Point(-121.33494348, -38.25443602),
        "-31:-10",
        "atlanticSalmon");
  }

  private void deepCatch(String site, long at, Point target, String key, String fish) {
    var ledger = new HarborLedger();
    var cast = new HarborLedger.Action("cast", site, LINE, null, null, target, true, false);
    ledger.apply(cast, at, ordinary);
    assertThat(ledger.cast.shadow()).isEqualTo(key);
    var reel = new HarborLedger.Action("reel", site, LINE, null, null);
    assertThat(ledger.apply(reel, ledger.cast.bite() + 300, ordinary).fish()).isEqualTo(fish);
    assertThat(ledger.basket).containsEntry(fish, 1);
  }

  @Test
  void passingHammerheadBeyondTenUnitsMatchesTheRenderedGuestRoute() {
    var target = new Point(16.264595796165082, 65.81730078807225);
    var line =
        FishingEncounters.cast(
            LINE,
            "front",
            target,
            1796713264600L,
            "basic",
            false,
            java.util.Map.of(),
            0,
            false,
            ordinary);
    assertThat(line.shadow()).isEqualTo("1:15");
    assertThat(line.encounter().notice()).isEqualTo(1580);
    assertThat(Math.hypot(line.lure().x() - 15.8935132480, line.lure().z() - 65.7970629539))
        .isLessThan(1e-7);
  }

  private void checkSplash(String site, int x, int z, long at, String id, double px, double pz) {
    var home = HarborSchools.cell(x, z);
    assertThat(HarborSchools.species(site, x, z, at).id()).isEqualTo(id);
    var profile = FishingEncounters.CATALOG.species().get(id);
    var point = HarborSchools.oceanPose(site, home, at + 860, profile).point();
    assertThat(Math.hypot(point.x() - px, point.z() - pz)).isLessThan(1e-7);
  }

  @Test
  void guestAndMemberSeeTheSameGoldenTrout() {
    assertThat(HarborLedger.specimen("trout", "12:1", 1800432000000L))
        .isEqualTo(new HarborLedger.Specimen(451, 1230, "gold", 1800432000000L));
  }

  @Test
  void eachSpeciesCanBeReeledOnceAndMeasuredOnTheServer() {
    var found = new java.util.HashSet<String>();
    checkPier("stream", new Point(49, 0), 27, found);
    checkPier("stream", new Point(-76.8, -46.25), 1, found);
    checkPier("front", new Point(-2.5, 50.3), 27, found);
    checkPier("north", new Point(16, -79.2), 27, found);
    assertThat(found)
        .containsExactlyInAnyOrderElementsOf(FishingEncounters.CATALOG.species().keySet());
  }

  private void checkPier(String site, Point pier, int total, java.util.Set<String> found) {
    int before = found.size();
    long start = Instant.parse("2026-12-08T00:10:00Z").toEpochMilli();
    // Match the guest playtest horizon, including rare open-water schools.
    for (int hour = 0; hour < 16000 && found.size() - before < total; hour++) {
      long at = start + hour * 3600000L;
      for (int x = (int) Math.floor((pier.x() - 10) / 4);
          x <= Math.floor((pier.x() + 10) / 4);
          x++) {
        for (int z = (int) Math.floor((pier.z() - 10) / 4);
            z <= Math.floor((pier.z() + 10) / 4);
            z++) {
          var home = HarborSchools.cell(x, z);
          if (home == null || !HallFishingWater.water(site, home.point())) continue;
          String fish = HarborSchools.species(site, x, z, at).id();
          if (found.contains(fish)) continue;
          var profile = FishingEncounters.CATALOG.species().get(fish);
          if (!FishingEncounters.swimmable(site, home.point(), profile)) continue;
          var pose =
              HarborSchools.oceanPose(
                  site, home, at + 860, profile, HarborSchools.chase(site, home, profile, at));
          Point target =
              new Point(
                  pose.point().x() + .15 * Math.sin(pose.facing()),
                  pose.point().z() + .15 * Math.cos(pose.facing()));
          double distance = Math.hypot(target.x() - pier.x(), target.z() - pier.z());
          if (distance < 1 || distance > 9 || !FishingEncounters.swimmable(site, target, profile))
            continue;
          var ledger = new HarborLedger();
          ledger.apply(
              new HarborLedger.Action("cast", site, LINE, null, null, target, true, false),
              at,
              ordinary);
          if (!home.key().equals(ledger.cast.shadow())) continue;
          var reel = new HarborLedger.Action("reel", site, LINE, null, null);
          long bite = ledger.cast.bite();
          assertThat(ledger.apply(reel, bite, ordinary).fish()).isEqualTo(fish);
          assertThat(ledger.apply(reel, bite, ordinary).type()).isEqualTo("stale");
          assertThat(ledger.basket).containsEntry(fish, 1);
          assertThat(ledger.records.get(fish).last().grams()).isPositive();
          found.add(fish);
        }
      }
    }
    assertThat(found.size() - before).as("%s caught %s", site, found).isEqualTo(total);
  }

  private Point ahead(String site, int x, int z, long at) {
    var fish = HarborSchools.species(site, x, z, at);
    var pose =
        HarborSchools.oceanPose(
            site,
            HarborSchools.cell(x, z),
            at + 860,
            FishingEncounters.CATALOG.species().get(fish.id()));
    return new Point(
        pose.point().x() + .1 * Math.sin(pose.facing()),
        pose.point().z() + .1 * Math.cos(pose.facing()));
  }

  @Test
  void baitBundlesChargeThePostedPriceAndRejectUnknownOffers() {
    var ledger = new HarborLedger();
    ledger.coins = 41;
    var small = new HarborLedger.Action("buyBait", null, null, null, null, null, null, null, 9);
    var bulk = new HarborLedger.Action("buyBait", null, null, "bulk", null, null, null, null, 32);
    var invalid = new HarborLedger.Action("buyBait", null, null, "unknown", null);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> ledger.apply(invalid, 0, ordinary))
        .isInstanceOf(com.kordi_api.global.exception.CoreException.class);
    var stale = new HarborLedger.Action("buyBait", null, null, "bulk", null, null, null, null, 9);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> ledger.apply(stale, 0, ordinary))
        .isInstanceOf(com.kordi_api.global.exception.CoreException.class);
    assertThat(ledger.coins).isEqualTo(41);
    assertThat(ledger.bait).isZero();
    assertThat(ledger.apply(small, 0, ordinary).type()).isEqualTo("baitBought");
    assertThat(ledger.coins).isEqualTo(32);
    assertThat(ledger.bait).isEqualTo(3);
    assertThat(ledger.apply(bulk, 1, ordinary).type()).isEqualTo("baitBought");
    assertThat(ledger.coins).isZero();
    assertThat(ledger.bait).isEqualTo(15);
    assertThat(ledger.apply(bulk, 2, ordinary).type()).isEqualTo("poor");
    assertThat(ledger.bait).isEqualTo(15);
  }

  @Test
  void paidBaitCannotCreateAFishInEmptyWaterOrChargeTwice() {
    var ledger = new HarborLedger();
    ledger.bait = 3;
    var miss =
        new Random(0) {
          @Override
          public double nextDouble() {
            return .9999;
          }
        };
    var cast =
        new HarborLedger.Action("cast", "stream", LINE, null, null, new Point(52, 3), true, true);
    assertThat(ledger.apply(cast, 100, miss).type()).isEqualTo("dry");
    assertThat(ledger.cast.encounter().outcome()).isEqualTo("empty");
    assertThat(ledger.cast.end()).isEqualTo(100 + 860 + 2400);
    assertThat(ledger.cast.lure()).isNull();
    assertThat(ledger.apply(cast, 101, miss).type()).isEqualTo("stale");
    assertThat(ledger.bait).isEqualTo(2);
  }

  @Test
  void waitingLineCanFindFishLaterWithoutAnotherCastOrBaitCharge() {
    var ledger = new HarborLedger();
    ledger.bait = 2;
    long at = 1796702400000L;
    var cast =
        new HarborLedger.Action(
            "cast", "stream", LINE, null, null, ahead("stream", 12, 1, at), true, true, null, true);
    var search = new HarborLedger.Action("search", "stream", LINE, null, null);
    var miss =
        new Random(0) {
          public double nextDouble() {
            return .9999;
          }
        };
    ledger.apply(cast, at - 2400, ordinary);
    assertThat(ledger.cast.encounter().outcome()).isEqualTo("searching");
    assertThat(ledger.apply(search, at - 2400 + 859, ordinary).type()).isEqualTo("stale");
    ledger.apply(search, at - 2400 + 860, miss);
    assertThat(ledger.cast.encounter().outcome()).isEqualTo("searching");
    assertThat(ledger.apply(search, at + 859, ordinary).type()).isEqualTo("stale");
    ledger.apply(search, at + 860, ordinary);
    assertThat(ledger.cast.encounter().outcome()).isEqualTo("bite");
    assertThat(ledger.cast.started()).isEqualTo(at - 2400);
    assertThat(ledger.cast.encounter().notice()).isEqualTo(2400 + 1460);
    assertThat(ledger.bait).isEqualTo(1);
    var reel = new HarborLedger.Action("reel", "stream", LINE, null, null);
    long bite = ledger.cast.bite();
    assertThat(ledger.apply(search, bite, miss).type()).isEqualTo("stale");
    assertThat(ledger.apply(reel, bite, ordinary).type()).isEqualTo("caught");
    assertThat(ledger.apply(search, bite, ordinary).type()).isEqualTo("stale");
  }

  @Test
  void aTerritoryYieldsItsSavedSpeciesAndEntersCooldown() {
    var ledger = new HarborLedger();
    long at = 1796702400000L;
    var cast =
        new HarborLedger.Action(
            "cast", "stream", LINE, null, null, ahead("stream", 12, 1, at), true, false);
    assertThat(ledger.apply(cast, at, ordinary).type()).isEqualTo("cast");
    var line = ledger.cast;
    assertThat(line.shadow()).isEqualTo("12:1");
    assertThat(line.encounter().notice()).isEqualTo(1460);
    assertThat(line.encounter().arrival()).isEqualTo(1760);
    assertThat(line.bite()).isEqualTo(at + 4270);
    assertThat(line.lure())
        .isEqualTo(
            HarborSchools.oceanPose(
                    "stream",
                    HarborSchools.cell(12, 1),
                    at + 1460,
                    FishingEncounters.CATALOG.species().get(line.encounter().fish()))
                .point());
    assertThat(line.encounter().fish())
        .isEqualTo(HarborSchools.species("stream", line.shadow(), at).id());
    var reel = new HarborLedger.Action("reel", "stream", LINE, null, null);
    assertThat(ledger.apply(reel, line.bite(), random).fish()).isEqualTo(line.encounter().fish());
    assertThat(ledger.shy).containsEntry(line.shadow(), line.bite() + 36_000);
    assertThat(ledger.apply(reel, line.bite(), random).type()).isEqualTo("stale");
  }

  @Test
  void paidBaitCannotDrawFishIntoTheSurfOrSpawnAShallowManta() {
    long at = 1797847200000L;
    var home = HarborSchools.cell(-1, 13);
    assertThat(HarborSchools.species("front", home.key(), at).id()).isEqualTo("mantaRay");
    double minShore = FishingEncounters.CATALOG.species().get("mantaRay").minShore();
    assertThat(HallFishingWater.water("front", home.point())).isTrue();
    assertThat(HallFishingWater.water("front", home.point(), minShore)).isFalse();
    var surf = new Point(30, 50);
    assertThat(HallFishingWater.water("front", surf)).isTrue();
    for (int i = 0; i < 50; i++) {
      var cast =
          FishingEncounters.cast(
              LINE, "front", surf, at, "basic", true, java.util.Map.of(), 0, false, random);
      assertThat(cast.dry()).isTrue();
      var near =
          FishingEncounters.cast(
              LINE,
              "front",
              home.point(),
              at,
              "plankton",
              true,
              java.util.Map.of(),
              0,
              false,
              random);
      assertThat(near.shadow()).isNotEqualTo(home.key());
    }
  }

  @Test
  void onlyCreekResidentsReturnAfter36Seconds() {
    assertThat(HarborSchools.cooldown("stream", new Point(49, 5))).isEqualTo(36_000);
    assertThat(HarborSchools.cooldown("stream", new Point(-76.8, -51.5))).isEqualTo(48_000);
    assertThat(HarborSchools.cooldown("front", new Point(-2, 58))).isEqualTo(48_000);
    assertThat(HarborSchools.cooldown("north", new Point(16, -85))).isEqualTo(48_000);
  }

  @Test
  void preferredFoodTurnsTheSameTheftRollIntoAPlayableBite() {
    long at = 1797991986925L;
    var point = new Point(49.63, 6.17);
    var lowRoll =
        new Random(0) {
          @Override
          public double nextDouble() {
            return .01;
          }
        };
    var basic =
        FishingEncounters.cast(
            LINE, "stream", point, at, "basic", false, java.util.Map.of(), 0, false, lowRoll);
    assertThat(basic.encounter().outcome()).isEqualTo("stolen");
    assertThat(basic.encounter().fish()).isEqualTo("minnow");
    var matched =
        FishingEncounters.cast(
            LINE, "stream", point, at, "insect", false, java.util.Map.of(), 0, false, lowRoll);
    assertThat(matched.shadow()).isEqualTo(basic.shadow());
    assertThat(matched.encounter().outcome()).isEqualTo("bite");
    assertThat(matched.end()).isGreaterThan(matched.bite());
  }

  @Test
  void theMerchantCreditsEachSpecialAtItsPostedPrice() {
    var prices =
        java.util.Map.of(
            "swordfish",
            90,
            "hammerhead",
            90,
            "oarfish",
            120,
            "mantaRay",
            120,
            "sailfish",
            150,
            "coelacanth",
            180,
            "whaleShark",
            180);
    prices.forEach(
        (id, amount) -> {
          var ledger = new HarborLedger();
          ledger.basket.put(id, 1);
          var sell = new HarborLedger.Action("sell", null, null, null, null);
          assertThat(ledger.apply(sell, 0, ordinary).coins()).isEqualTo(amount.longValue());
          assertThat(ledger.apply(sell, 1, ordinary).type()).isEqualTo("empty");
          assertThat(ledger.coins).isEqualTo(amount.longValue());
        });
  }

  @Test
  void reelingInAWhaleSharkPutsItInTheBasketUntilSold() {
    long at = 1796781600000L;
    var target = ahead("front", 2, 17, at);
    var cast = new HarborLedger.Action("cast", "front", LINE, null, null, target, true, false);
    var ledger = new HarborLedger();
    ledger.apply(new HarborLedger.Action("equipFood", null, null, "plankton", null), at, ordinary);
    ledger.apply(cast, at, ordinary);
    assertThat(ledger.cast.encounter().outcome()).isEqualTo("bite");
    assertThat(ledger.cast.encounter().food()).isEqualTo("plankton");
    assertThat(ledger.cast.end() - ledger.cast.bite()).isBetween(1400L, 2100L);
    var reel = new HarborLedger.Action("reel", "front", LINE, null, null);
    assertThat(ledger.apply(reel, ledger.cast.end(), random).fish()).isEqualTo("whaleShark");
    assertThat(ledger.basket).containsEntry("whaleShark", 1);
    assertThat(
            ledger
                .apply(new HarborLedger.Action("sell", null, null, null, null), at + 5000, ordinary)
                .coins())
        .isEqualTo(180);
    assertThat(ledger.coins).isEqualTo(180);
    assertThat(ledger.apply(cast, at + 6000, ordinary).type()).isEqualTo("stale");
  }

  @Test
  void drawsFromTheCastTimeAndDoesNotForgetAFishWhenItsLastCopyIsGone() {
    var day = Instant.parse("2026-12-08T03:00:00Z").toEpochMilli();
    var night = Instant.parse("2026-12-08T06:00:00Z").toEpochMilli();
    assertThat(HarborCatalog.seasonalAt("stream", .999, day).id()).isEqualTo("trout");
    assertThat(HarborCatalog.seasonalAt("stream", .999, night).id()).isEqualTo("crayfish");
    var ledger = new HarborLedger();
    ledger.basket.put("minnow", 4);
    ledger.apply(new HarborLedger.Action("donateFish", null, null, "minnow", null), 0, random);
    ledger.apply(new HarborLedger.Action("makeFishModel", null, null, "minnow", null), 1, random);
    assertThat(ledger.basket.get("minnow")).isZero();
    assertThat(ledger.discovered.get("minnow")).isEqualTo(4);
    assertThat(ledger.donated).containsExactly("minnow");
    assertThat(ledger.models).containsExactly("minnow");
  }
}
