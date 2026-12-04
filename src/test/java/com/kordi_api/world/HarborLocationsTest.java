package com.kordi_api.world;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HarborLocationsTest {
  private final WorldLobby lobby = new WorldLobby();
  private final HarborLocations harbor = new HarborLocations(lobby);
  private long clock;

  private String seat(String region) {
    return lobby.join(region, "visitor").orElseThrow().player().id();
  }

  private void stand(String id, double x, double y, double z, double heading) {
    clock += 100;
    assertThat(lobby.move(id, new WorldMove(x, y, z, heading, null, null), clock)).isTrue();
  }

  @Test
  void authenticatesTheMovingSeatAndRemovesItOnLogoutOrDisconnect() {
    String a = seat("hall"), b = seat("neon");
    stand(a, -10, 0, 16.8, 0);
    assertThat(harbor.permits(1L, "buyFashion", null)).isFalse();
    lobby.associateHarborMember(a, 1L);
    assertThat(harbor.permits(1L, "buyFashion", null)).isTrue();
    assertThat(harbor.permits(2L, "buyFashion", null)).isFalse();
    lobby.associateHarborMember(b, 1L);
    stand(b, 21, 0, 13.4, 0);
    assertThat(harbor.permits(1L, "sell", null)).isTrue();
    assertThat(harbor.permits(1L, "upgrade", null)).isFalse();
    stand(b, 27.5, 0, 8.6, 0);
    assertThat(harbor.permits(1L, "upgrade", null)).isTrue();
    lobby.associateHarborMember(a, 2L);
    assertThat(harbor.permits(1L, "buyFashion", null)).isFalse();
    lobby.leave(a);
    assertThat(harbor.permits(2L, "buyFashion", null)).isFalse();
    lobby.leave(b);
    assertThat(harbor.permits(1L, "upgrade", null)).isFalse();
  }

  @Test
  void castsFromUnmarkedShoreOrEitherWidePierOnlyWhileAimingAtWater() {
    String id = seat("hall");
    lobby.associateHarborMember(id, 3);
    for (double[] source :
        new double[][] {{0.8, 51.3}, {-18.2, 46.7}, {13.2, -80.3}, {33, -76.8}, {105.7, -30}}) {
      double x = source[0], z = source[1];
      String site = z < -15 ? "north" : "front";
      double heading = x > 100 ? Math.PI / 2 : z < -15 ? Math.PI : 0;
      stand(id, x, .067, z, heading);
      assertThat(harbor.permits(3L, "cast", site)).isTrue();
      assertThat(harbor.permits(3L, "cast", site.equals("north") ? "front" : "north")).isFalse();
      stand(id, x, .067, z, heading + Math.PI);
      assertThat(harbor.permits(3L, "cast", site)).isFalse();
    }
    stand(id, -10, 0, 18, 0);
    assertThat(harbor.permits(3L, "cast", "front")).isFalse();
    stand(id, -18.2, 2, 46.7, 0);
    assertThat(harbor.permits(3L, "cast", "front")).isFalse();
  }

  @Test
  void permitsBothOuterFrontCornersAndPreservesTheNarrowerNorthPier() {
    String id = seat("hall");
    lobby.associateHarborMember(id, 4);
    for (double dx : new double[] {-8, 8}) {
      stand(id, -2.5 + dx, .067, 51.8, 0);
      assertThat(harbor.permits(4L, "cast", "front")).isTrue();
      stand(id, -2.5 + dx, .067, 46.4, 0);
      assertThat(harbor.permits(4L, "cast", "front")).isFalse();
      stand(id, 16 + dx, .067, -80.3, Math.PI);
      assertThat(harbor.permits(4L, "cast", "north")).isFalse();
    }
  }

  @Test
  void onlyCountsTheOrderedCourierRouteOnOneAuthenticatedSocketAtPlausibleSpeed() {
    String id = seat("neon");
    lobby.associateHarborMember(id, 7);
    stand(id, 23, 0, 8, 0);
    assertThat(harbor.permits(7L, "dispatchBonus", null)).isFalse();
    stand(id, -12, 0, 7, 0);
    stand(id, -22, 0, -0.35, 0);
    stand(id, 16, 0, -10, 0);
    stand(id, 23, 0, 8, 0);
    assertThat(harbor.permits(7L, "dispatchBonus", null)).isFalse();
    stand(id, -12, 0, 7, 0);
    double x = -12, z = 7;
    for (double[] stop : new double[][] {{-22, -0.35}, {16, -10}, {23, 8}}) {
      int count = (int) Math.ceil(Math.hypot(stop[0] - x, stop[1] - z) / .5);
      for (int n = 1; n <= count; n++) {
        stand(id, x + (stop[0] - x) * n / count, 0, z + (stop[1] - z) * n / count, 0);
      }
      x = stop[0];
      z = stop[1];
    }
    assertThat(harbor.permits(7L, "dispatchBonus", null)).isTrue();
    assertThat(harbor.permits(8L, "dispatchBonus", null)).isFalse();
    lobby.leave(id);
    String other = seat("neon");
    lobby.associateHarborMember(other, 7);
    stand(other, 23, 0, 8, 0);
    assertThat(harbor.permits(7L, "dispatchBonus", null)).isFalse();
  }
}
