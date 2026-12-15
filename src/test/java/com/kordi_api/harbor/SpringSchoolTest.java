package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;

import com.kordi_api.world.HallFishingWater;
import com.kordi_api.world.HallFishingWater.Point;
import java.util.HashSet;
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
}
