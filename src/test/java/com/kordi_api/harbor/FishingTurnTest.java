package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;

import com.kordi_api.world.HallFishingWater.Point;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class FishingTurnTest {
  private HarborLedger.Cast cast(long at, Point target) {
    return FishingEncounters.cast(
        "line",
        "front",
        target,
        at,
        "basic",
        false,
        Map.of(),
        0,
        false,
        new Random(0) {
          @Override
          public double nextDouble() {
            return .6;
          }
        });
  }

  @Test
  void hammerheadFinishesItsTurnBeforeTheFirstTapJustAsInGuestFishing() {
    long at = 1796713285600L;
    var line = cast(at, new Point(11.008300535420604, 62.22051012047051));
    assertThat(line.shadow()).isEqualTo("1:15");
    assertThat(line.encounter().fish()).isEqualTo("hammerhead");
    assertThat(line.encounter().notice()).isEqualTo(1580);
    assertThat(line.encounter().arrival()).isEqualTo(5846);
    assertThat(line.encounter().taps()).containsExactly(1975);
    assertThat(line.bite()).isEqualTo(at + 9796);
    assertThat(line.end() - line.bite()).isEqualTo(1510);
    var side = cast(1796713264600L, new Point(15.535357264832802, 64.28900980772646));
    assertThat(side.shadow()).isEqualTo(line.shadow());
    assertThat(side.encounter().arrival()).isEqualTo(4336);
  }

  @Test
  void sameDistanceTakesLongerWhenTurningBackAndKeepsSmallFishUnchanged() {
    var from = new Point(0, 0);
    var target = new Point(0, 2);
    assertThat(FishingEncounters.approachMs(300, 650, from, Math.PI, target, null)).isEqualTo(650);
    int ahead = FishingEncounters.approachMs(2000, 650, from, 0, target, null);
    int side = FishingEncounters.approachMs(2000, 650, from, Math.PI / 2, target, null);
    int back = FishingEncounters.approachMs(2000, 650, from, Math.PI, target, null);
    assertThat(ahead).isLessThan(side);
    assertThat(side).isLessThan(back);
    assertThat(back).isGreaterThan(3000);
    assertThat(FishingEncounters.approachMs(3000, 650, from, Math.PI, target, null))
        .isGreaterThan(back);
  }
}
