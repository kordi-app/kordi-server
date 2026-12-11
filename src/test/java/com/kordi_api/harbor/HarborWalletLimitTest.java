package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Random;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HarborWalletLimitTest {
  @ParameterizedTest
  @CsvSource({"sell,sold", "dispatchBonus,dispatchPaid", "claimTourney,tourneyReward"})
  void excessCreditLeavesItsSourceIntactAndCanBeRetried(String command, String success) {
    var ledger = new HarborLedger();
    ledger.basket.put("smelt", 1);
    ledger.tourney = new HarborLedger.Tourney(100, 3, "front", 0);
    var action = new HarborLedger.Action(command, null, null, null, null);
    var random = new Random(0);
    ledger.coins = 999_999_995L;

    assertThat(ledger.apply(action, 101, random).type()).isEqualTo("walletFull");
    assertThat(ledger.coins).isEqualTo(999_999_995L);
    assertThat(ledger.basket).containsEntry("smelt", 1);
    assertThat(ledger.dispatchPaid).isFalse();
    assertThat(ledger.tourney).isNotNull();
    assertThat(ledger.tourneyRewardDay).isNull();

    ledger.coins--;
    assertThat(ledger.apply(action, 101, random).type()).isEqualTo(success);
    assertThat(ledger.coins).isEqualTo(1_000_000_000L);
    assertThat(ledger.apply(action, 101, random).type()).isNotEqualTo(success);
    assertThat(ledger.coins).isEqualTo(1_000_000_000L);
  }
}
