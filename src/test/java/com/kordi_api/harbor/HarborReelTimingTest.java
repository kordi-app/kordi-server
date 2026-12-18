package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.kordi_api.inventory.ConsumableInventory;
import com.kordi_api.inventory.GearInventory;
import com.kordi_api.support.MutableClock;
import com.kordi_api.world.HarborLocations;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;

class HarborReelTimingTest {
  @ParameterizedTest
  @CsvSource({
    "reel,9999, early",
    "reel,10000, caught",
    "reel,11600, caught",
    "reel,11800, caught",
    "reel,11801, late",
    "retract,9999,early",
    "retract,10000,retracted",
    "retract,11800,retracted"
  })
  void comparesServerArrivalAgainstBothBoundariesEvenWhenTheAccountIsBusy(
      String command, long arrival, String outcome) {
    var clock = new MutableClock();
    clock.set(arrival);
    var accounts = mock(HarborAccounts.class);
    var account = mock(HarborAccount.class);
    var gear = mock(GearInventory.class);
    var consumables = mock(ConsumableInventory.class);
    var service =
        new HarborService(
            accounts,
            gear,
            consumables,
            clock,
            mock(ApplicationEventPublisher.class),
            mock(HarborLocations.class));
    when(accounts.forUpdate(1L))
        .thenAnswer(
            ignored -> {
              clock.set(arrival + 600);
              return Optional.of(account);
            });
    when(account.getLedger())
        .thenReturn(
            """
        {"cast":{"id":"line","site":"north","bite":10000,"end":11800}}
        """);

    var result = service.change(1L, new HarborLedger.Action(command, "north", "line", null, null));

    verifyNoInteractions(gear, consumables);
    assertThat(result.receipt().type()).isEqualTo(outcome);
    assertThat(result.receivedAt()).isEqualTo(arrival);
    assertThat(result.serverTime()).isEqualTo(arrival + 600);
    assertThat(result.ledger().cast).isNull();
    if ("retract".equals(command)) assertThat(result.ledger().basket).isEmpty();
  }
}
