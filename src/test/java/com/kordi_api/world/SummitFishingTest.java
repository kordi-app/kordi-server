package com.kordi_api.world;

import static org.assertj.core.api.Assertions.assertThat;

import com.kordi_api.world.HallFishingWater.Point;
import org.junit.jupiter.api.Test;

class SummitFishingTest {
  @Test
  void springRequiresTheUpperBankAndAReachableFreshwaterTarget() {
    var bank = new WorldPlayer("1", "guest", -76.8, 15.25, -46.25, 0, null, null, null);
    var target = new Point(-76.8, -51.5);
    assertThat(HallFishingWater.cast(bank, "stream", target)).isTrue();
    assertThat(HallFishingWater.cast(bank, "north", target)).isFalse();
    assertThat(HallFishingWater.cast(bank, "stream", new Point(-76.8, -47))).isFalse();
    var lawn = bank.moved(-76.8, 0, -46.25, 0, null, null);
    assertThat(HallFishingWater.cast(lawn, "stream", target)).isFalse();
    var beyond = bank.moved(-73.3, 15.25, -45.3, 0, null, null);
    assertThat(HallFishingWater.cast(beyond, "stream", new Point(-78.2, -55))).isFalse();
  }
}
