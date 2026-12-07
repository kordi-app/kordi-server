package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;

import com.kordi_api.world.HarborLocations;
import java.time.Instant;
import java.util.Random;
import org.junit.jupiter.api.Test;

class HarborHabitatTest {
  private static final String LINE = "12345678-1234-1234-1234-123456789abc";
  private final Random random = new Random(4);

  @Test
  void openWaterCanBeEmptyButBaitAttractsAFishWithoutTrustingTheClient() {
    var ledger = new HarborLedger();
    var empty = new HarborLedger.Target(52, 3);
    assertThat(HarborLocations.fishLure("stream", empty)).isNull();
    assertThat(HarborLocations.fishLure("stream", new HarborLedger.Target(51, 5)))
        .isEqualTo(new HarborLedger.Target(49.81470588235294, 5.264117647058823));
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
    assertThat(ledger.cast.lure()).isEqualTo(empty);
  }

  @Test
  void drawsFromTheCastTimeAndDoesNotForgetAFishWhenItsLastCopyIsGone() {
    var day = Instant.parse("2026-12-08T03:00:00Z").toEpochMilli();
    var night = Instant.parse("2026-12-08T15:00:00Z").toEpochMilli();
    assertThat(HarborCatalog.seasonalCatchAt("stream", .999, day).id()).isEqualTo("trout");
    assertThat(HarborCatalog.seasonalCatchAt("stream", .999, night).id()).isEqualTo("crayfish");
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
