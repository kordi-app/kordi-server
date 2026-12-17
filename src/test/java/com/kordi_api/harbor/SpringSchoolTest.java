package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;

import com.kordi_api.world.HallFishingWater;
import com.kordi_api.world.HallFishingWater.Point;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SpringSchoolTest {
  @Test
  void theThreeSpringCellsStayClearOfTheRockRim() {
    var cells = new HashSet<String>();
    for (int x = -22; x <= -17; x++) {
      for (int z = -15; z <= -11; z++) {
        var home = HarborSchools.cell(x, z);
        if (home != null && HallFishingWater.water("stream", home.point())) cells.add(home.key());
      }
    }
    assertThat(cells).containsExactlyInAnyOrder("-19:-13", "-20:-13", "-20:-14");
    assertThat(HallFishingWater.water("stream", new Point(-76.83, -54.83))).isFalse();
  }

  @Test
  void springHasItsOwnSchoolAndReplacementsWithoutDilutingTheCreek() {
    var fish = new HashSet<String>();
    for (int i = 0; i < 128; i++) {
      long at = 1796781600000L;
      fish.add(HarborSchools.species("stream", -20, -13, at, i).id());
      assertThat(HarborCatalog.seasonalAt("stream", i / 128., at).id()).isNotEqualTo("bellTrout");
    }
    assertThat(fish).containsExactlyInAnyOrder("trout", "lenok", "bellTrout");
    assertThat(HarborCatalog.species("bellTrout")).isTrue();
  }

  @Test
  void pairedPondGenerationsCoverEverySpeciesInBothSeasons() {
    var homes =
        List.of(
            HarborSchools.cell(-20, -14),
            HarborSchools.cell(-20, -13),
            HarborSchools.cell(-19, -13));
    for (String date : new String[] {"2026-01-01T00:15:00Z", "2026-07-01T00:15:00Z"}) {
      for (int hour = 0; hour < 48; hour++) {
        long at = Instant.parse(date).toEpochMilli() + hour * 3_600_000L;
        for (int first = 0; first < 6; first += 2) {
          var fish = new HashSet<String>();
          for (var home : homes) {
            for (int g = first; g <= first + 1; g++) {
              fish.add(HarborSchools.species("stream", home.x(), home.z(), at, g).id());
            }
          }
          assertThat(fish).containsExactlyInAnyOrder("trout", "lenok", "bellTrout");
        }
      }
    }
  }

  @Test
  void liveCastCatchesTheSameBellTroutAsTheGuestAtThePlaytestTime() {
    long at = Instant.parse("2026-12-17T03:28:00Z").toEpochMilli();
    var home = HarborSchools.cell(-20, -13);
    var fish = HarborSchools.species("stream", home.x(), home.z(), at);
    assertThat(fish.id()).isEqualTo("bellTrout");
    var rules = FishingEncounters.CATALOG;
    var pose =
        HarborSchools.oceanPose(
            "stream", home, at + rules.splashMs(), rules.species().get(fish.id()));
    var target =
        new Point(
            pose.point().x() + .8 * Math.sin(pose.facing()),
            pose.point().z() + .8 * Math.cos(pose.facing()));
    var ledger = new HarborLedger();
    ledger.food = "insect";
    var random =
        new Random(0) {
          @Override
          public double nextDouble() {
            return .6;
          }
        };
    String id = "12345678-1234-1234-1234-123456789abc";
    ledger.apply(
        new HarborLedger.Action("cast", "stream", id, null, null, target, true, false, null, true),
        at,
        random);
    ledger.apply(
        new HarborLedger.Action("search", "stream", id, null, null), at + rules.splashMs(), random);
    assertThat(ledger.cast.shadow()).isEqualTo(home.key());
    var reel = new HarborLedger.Action("reel", "stream", id, null, null);
    assertThat(ledger.apply(reel, ledger.cast.bite() + 300, random).fish()).isEqualTo("bellTrout");
    assertThat(ledger.discovered).containsEntry("bellTrout", 1);
    assertThat(ledger.basket).containsEntry("bellTrout", 1);
    assertThat(ledger.records.get("bellTrout").last().mm()).isPositive();
  }
}
