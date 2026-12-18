package com.kordi_api.world;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.kordi_api.harbor.HarborAccount;
import com.kordi_api.harbor.HarborAccounts;
import com.kordi_api.harbor.HarborLedger;
import com.kordi_api.harbor.HarborService;
import com.kordi_api.inventory.ConsumableInventory;
import com.kordi_api.inventory.GearInventory;
import com.kordi_api.world.HallFishingWater.Point;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HarborLocationsTest {
  private final WorldLobby lobby = new WorldLobby();
  private final HarborLocations harbor = new HarborLocations(lobby);
  private long clock;

  private String seat(String region) {
    return lobby.join(region, "visitor").orElseThrow().player().id();
  }

  @Test
  void onlyTheGrandHallPiersAllowWalkingOutsideTheNormalBounds() {
    for (var key : new String[] {"deepNorth", "deepWest", "deepEast"}) {
      var pier = WorldContract.RULES.piers().get(key);
      double x = pier.x() + (pier.x() == pier.approachX() ? 6 : 0);
      double z = pier.z() + (pier.z() == pier.approachZ() ? 6 : 0);
      var offDeck = new WorldMove(x, .067, z, 0., null, null);
      var onDeck = new WorldMove(pier.x(), .067, pier.z(), 0., null, null);
      assertThat(lobby.move(seat("hall"), offDeck, 100)).isFalse();
      assertThat(lobby.move(seat("neon"), onDeck, 100)).isFalse();
    }
  }

  @Test
  void walksAndFishesFromEveryOffshorePlatformOnlyOverOpenWater() {
    for (var key : new String[] {"deepFront", "deepNorth", "deepWest", "deepEast"}) {
      var lobby = new WorldLobby();
      var access = new HarborLocations(lobby);
      String id = lobby.join("hall", "visitor").orElseThrow().player().id();
      lobby.associateHarborMember(id, 5);
      var site = key.equals("deepFront") || key.equals("deepEast") ? "front" : "north";
      var pier = WorldContract.RULES.piers().get(key);
      double dx = Math.signum(pier.x() - pier.approachX());
      double dz = Math.signum(pier.z() - pier.approachZ());
      double x = pier.x() + dx * 2, z = pier.z() + dz * 2;
      var move = new WorldMove(x, .067, z, Math.atan2(dx, dz), null, null);
      assertThat(lobby.move(id, move, 100)).isTrue();
      var target = new Point(x + dx * 4.6, z + dz * 4.6);
      assertThat(access.permits(5L, "cast", site, target)).isTrue();
      assertThat(access.permits(5L, "cast", site.equals("front") ? "north" : "front", target))
          .isFalse();
      assertThat(access.permits(5L, "cast", site, new Point(x + dz * 2, z + dx * 2))).isFalse();
      assertThat(HallFishingWater.water(site, new Point(pier.x(), pier.z()))).isFalse();
      assertThat(access.permits(5L, "cast", site, new Point(x + dx * 11, z + dz * 11))).isFalse();
    }
  }

  @Test
  void doesNotAuthorizeTheReefButAllowsAdjacentSeaWater() {
    String id = seat("hall");
    lobby.associateHarborMember(id, 5);
    stand(id, 15.1, 0, 48.25, 0);
    assertThat(harbor.permits(5L, "cast", "front", new Point(15.1, 52.85))).isFalse();
    assertThat(harbor.permits(5L, "cast", "front", new Point(12.5, 54.8))).isTrue();
  }

  private void stand(String id, double x, double y, double z, double heading) {
    clock += 100;
    assertThat(lobby.move(id, new WorldMove(x, y, z, heading, null, null), clock)).isTrue();
  }

  @Test
  void validatesPickedWaterAndRejectsTheXylophoneDeckBanksAndRocks() {
    String id = seat("hall");
    lobby.associateHarborMember(id, 5);
    stand(id, 49, .5, 0, 0);
    assertThat(harbor.permits(5L, "cast", "stream", new Point(51, 4))).isTrue();
    assertThat(harbor.permits(5L, "cast", "stream", new Point(49, 1))).isFalse();
    assertThat(harbor.permits(5L, "cast", "stream", new Point(46, 4))).isFalse();
    assertThat(harbor.permits(5L, "cast", "stream")).isFalse();
    stand(id, 56.5, 0, 8, 0);
    assertThat(harbor.permits(5L, "cast", "stream", new Point(52.32, 9.5))).isFalse();
    assertThat(harbor.permits(5L, "cast", "stream", new Point(51.4, 11))).isTrue();

    stand(id, -2.5, .067, 52, 0);
    assertThat(harbor.permits(5L, "cast", "front", new Point(1, 56))).isTrue();
    assertThat(harbor.permits(5L, "cast", "front", new Point(0, 51))).isFalse();
    assertThat(harbor.permits(5L, "cast", "front", new Point(1, 64))).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"meadow", "pasture"})
  void villageCountersAndFieldPotionsRequireTheRightPlace(String field) {
    String a = seat("yeoul");
    lobby.associateHarborMember(a, 1L);
    stand(a, 0, 0, -5, 0);
    assertThat(harbor.permits(1L, "levelUp", null)).isFalse();
    assertThat(harbor.permits(1L, "buyPotion", null)).isFalse();
    stand(a, 1, 0, -4.5, 0);
    assertThat(harbor.permits(1L, "buyPotion", null)).isFalse();
    stand(a, -4.05, 0, -3.28, 0);
    assertThat(harbor.permits(1L, "levelUp", null)).isTrue();
    assertThat(harbor.permits(1L, "buyPotion", null)).isFalse();
    stand(a, 4, 0, -3, 0);
    assertThat(harbor.permits(1L, "buyPotion", null)).isTrue();
    assertThat(harbor.permits(1L, "levelUp", null)).isFalse();
    assertThat(harbor.permits(1L, "usePotion", null)).isFalse();
    String hunter = seat(field);
    lobby.associateHarborMember(hunter, 2L);
    stand(hunter, 0, 0, 10, 0);
    assertThat(harbor.permits(2L, "usePotion", null)).isTrue();
    assertThat(harbor.permits(2L, "buyPotion", null)).isFalse();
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

  private String connect(String region, long account, String instance) {
    String id = seat(region);
    lobby.associateHarborMember(id, account, instance, clock);
    return id;
  }

  private void walk(String id, double x, double z, double targetX, double targetZ) {
    int count = Math.max(1, (int) Math.ceil(Math.hypot(targetX - x, targetZ - z) / .5));
    for (int n = 1; n <= count; n++)
      stand(id, x + (targetX - x) * n / count, 0, z + (targetZ - z) * n / count, 0);
  }

  private String twoStops(long account, String instance) {
    String id = connect("neon", account, instance);
    stand(id, -12, 0, 7, 0);
    walk(id, -12, 7, -22, -.35);
    walk(id, -22, -.35, 16, -10);
    return id;
  }

  @Test
  void reconnectAfterSecondHandoffPaysTheOneTimeBonusThroughTheMemberService() {
    String instance = UUID.randomUUID().toString();
    String first = twoStops(7, instance);
    lobby.leave(first, clock);
    clock += 1400;
    String next = seat("neon");
    // The first position can arrive before asynchronous ticket redemption.
    stand(next, 16, 0, -10, 0);
    lobby.associateHarborMember(next, 7, instance, clock);
    walk(next, 16, -10, 23, 8);

    HarborAccounts accounts = mock(HarborAccounts.class);
    HarborAccount account = new HarborAccount() {};
    account.setLedger("{}");
    when(accounts.forUpdate(7L)).thenReturn(Optional.of(account));
    HarborService service =
        new HarborService(
            accounts,
            mock(GearInventory.class),
            mock(ConsumableInventory.class),
            Clock.systemUTC(),
            e -> {},
            harbor);
    var claim = new HarborLedger.Action("dispatchBonus", null, null, null, null);
    assertThat(service.change(7L, claim).receipt().type()).isEqualTo("dispatchPaid");
    var duplicate = service.change(7L, claim);
    assertThat(duplicate.receipt().type()).isEqualTo("dispatchClaimed");
    assertThat(duplicate.ledger().coins).isEqualTo(6);
  }

  @Test
  void aConfirmedRegionTripResumesAtNeonsActualPortalArrival() {
    String instance = UUID.randomUUID().toString();
    String first = twoStops(7, instance);
    lobby.leave(first, clock);
    String elsewhere = connect("hall", 7, instance);
    stand(elsewhere, -22, 0, 8, 0);
    lobby.leave(elsewhere, clock);
    clock += 1000;
    String next = connect("neon", 7, instance);
    stand(next, 4.9, 0, 7.4, 0);
    walk(next, 4.9, 7.4, 23, 8);
    assertThat(harbor.permits(7L, "dispatchBonus", null)).isTrue();
  }

  @Test
  void parallelTabsAndOtherAccountsCannotStitchTheirRoutesOrClaimFromTheirSeats() {
    String firstTab = UUID.randomUUID().toString(), secondTab = UUID.randomUUID().toString();
    String first = twoStops(7, firstTab);
    // Another tab on the same account, and another account reusing its token.
    for (String id : new String[] {connect("neon", 7, secondTab), connect("neon", 8, firstTab)}) {
      stand(id, 16, 0, -10, 0);
      walk(id, 16, -10, 23, 8);
    }
    assertThat(harbor.permits(7L, "dispatchBonus", null)).isFalse();
    assertThat(harbor.permits(8L, "dispatchBonus", null)).isFalse();
    // The replacement can authenticate before TCP closes the old connection.
    String next = connect("neon", 7, firstTab);
    stand(next, 16, 0, -10, 0);
    walk(first, 16, -10, 23, 8);
    assertThat(harbor.permits(7L, "dispatchBonus", null)).isFalse();
    lobby.leave(first, clock);
    walk(next, 16, -10, 23, 8);
    assertThat(harbor.permits(7L, "dispatchBonus", null)).isTrue();
  }

  @Test
  void anExpiredOrTeleportedReconnectCanStartAnotherRealRouteAtDispatch() {
    for (boolean expires : new boolean[] {false, true}) {
      String instance = UUID.randomUUID().toString();
      String first = twoStops(7, instance);
      lobby.leave(first, clock);
      clock += expires ? HarborLocations.COURIER_RESUME_MS + 1 : 100;
      lobby.expireCourierSessions(clock);
      String replacement = connect("neon", 7, instance);
      if (expires) stand(replacement, 16, 0, -10, 0);
      else stand(replacement, 23, 0, 8, 0);
      walk(replacement, expires ? 16 : 23, expires ? -10 : 8, 23, 8);
      assertThat(harbor.permits(7L, "dispatchBonus", null)).isFalse();
      stand(replacement, -12, 0, 7, 0);
      walk(replacement, -12, 7, -22, -.35);
      walk(replacement, -22, -.35, 16, -10);
      walk(replacement, 16, -10, 23, 8);
      assertThat(harbor.permits(7L, "dispatchBonus", null)).isTrue();
      lobby.leave(replacement, clock);
    }
  }
}
