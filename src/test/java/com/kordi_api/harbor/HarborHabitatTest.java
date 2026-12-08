package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;

import com.kordi_api.world.HallFishingWater.Point;
import java.time.Instant;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class HarborHabitatTest {
  private static final String LINE = "12345678-1234-1234-1234-123456789abc";
  private final Random random = new Random(4);

  @Test
  void openWaterCanBeEmptyButBaitAttractsAFishWithoutTrustingTheClient() {
    var ledger = new HarborLedger();
    var empty = new Point(52, 3);
    assertThat(HarborSchools.find("stream", empty, false, Map.of(), 0)).isNull();
    assertThat(HarborSchools.find("stream", new Point(51, 5), false, Map.of(), 0).point())
        .isEqualTo(new Point(49.81470588235294, 5.264117647058823));
    assertThat(
            ledger
                .apply(
                    new HarborLedger.Action("cast", "stream", LINE, null, null, empty, true, false),
                    0,
                    random)
                .type())
        .isEqualTo("dry");
    assertThat(
            ledger
                .apply(new HarborLedger.Action("reel", "stream", LINE, null, null), 6000, random)
                .type())
        .isEqualTo("retracted");
    assertThat(ledger.basket).isEmpty();
    ledger.coins = 3;
    ledger.apply(new HarborLedger.Action("buyBait", null, null, null, null), 6001, random);
    assertThat(
            ledger
                .apply(
                    new HarborLedger.Action("cast", "stream", LINE, null, null, empty, true, true),
                    6002,
                    random)
                .type())
        .isEqualTo("cast");
    assertThat(ledger.bait).isEqualTo(2);
    assertThat(ledger.cast.shadow()).isEqualTo("12:1");
    assertThat(ledger.cast.lure()).isEqualTo(HarborSchools.cell(12, 1).point());
  }

  @Test
  void aTerritoryYieldsTheSameSpeciesUntilItSwimsAway() {
    var ledger = new HarborLedger();
    var at = Instant.parse("2026-12-08T03:00:00Z").toEpochMilli();
    var location = new Point(51, 5);
    var cast = new HarborLedger.Action("cast", "stream", LINE, null, null, location, true, false);
    assertThat(ledger.apply(cast, at, random).type()).isEqualTo("cast");
    assertThat(ledger.cast.shadow()).isEqualTo("12:1");
    long bite = ledger.cast.bite();
    var reel = new HarborLedger.Action("reel", "stream", LINE, null, null);
    assertThat(ledger.apply(reel, bite, random).fish()).isEqualTo("minnow");
    assertThat(ledger.shy).containsEntry("12:1", bite + HarborSchools.COOLDOWN);
    assertThat(ledger.apply(cast, bite + 1, random).type()).isEqualTo("dry");
    assertThat(ledger.apply(cast, bite + HarborSchools.COOLDOWN, random).type()).isEqualTo("cast");
    assertThat(ledger.cast.shadow()).isEqualTo("12:1");
  }

  @Test
  void baitVisitorUsesTheSpeciesItsSilhouetteRepresents() {
    var ledger = new HarborLedger();
    long at = Instant.parse("2026-12-08T03:00:00Z").toEpochMilli();
    var target = new Point(52, 3);
    ledger.bait = 1;
    ledger.shy.put("12:1", at + 1000);
    var cast = new HarborLedger.Action("cast", "stream", LINE, null, null, target, true, true);
    assertThat(ledger.apply(cast, at, random).type()).isEqualTo("cast");
    assertThat(ledger.cast.shadow()).isNull();
    assertThat(ledger.cast.lure()).isEqualTo(target);
    var expected = HarborSchools.baitSpecies("stream", target, at).id();
    var reel = new HarborLedger.Action("reel", "stream", LINE, null, null);
    assertThat(ledger.apply(reel, ledger.cast.bite(), random).fish()).isEqualTo(expected);
  }

  @Test
  void drawsFromTheCastTimeAndDoesNotForgetAFishWhenItsLastCopyIsGone() {
    var day = Instant.parse("2026-12-08T03:00:00Z").toEpochMilli();
    var night = Instant.parse("2026-12-08T15:00:00Z").toEpochMilli();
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
