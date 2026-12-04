package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.kordi_api.support.MutableClock;
import com.kordi_api.world.HarborLocations;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;

class HarborReelTimingTest {
  @ParameterizedTest
  @CsvSource({"9999, early", "10000, caught", "11600, caught", "11800, caught", "11801, late"})
  void comparesServerArrivalAgainstBothBoundariesEvenWhenTheAccountIsBusy(
      long arrival, String outcome) {
    var clock = new MutableClock();
    clock.set(arrival);
    var accounts = mock(HarborAccounts.class);
    var account = mock(HarborAccount.class);
    var service =
        new HarborService(
            accounts, clock, mock(ApplicationEventPublisher.class), mock(HarborLocations.class));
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

    var result = service.change(1L, new HarborLedger.Action("reel", "north", "line", null, null));

    assertThat(result.receipt().type()).isEqualTo(outcome);
    assertThat(result.receivedAt()).isEqualTo(arrival);
    assertThat(result.serverTime()).isEqualTo(arrival + 600);
    assertThat(result.ledger().cast).isNull();
  }
}
