package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import org.junit.jupiter.api.Test;

class SpringSchoolTest {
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
