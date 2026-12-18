package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.*;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.harbor.CharacterGrowth.Attributes;
import java.util.Random;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CharacterGrowthTest {
  private final JsonMapper json = JsonMapper.builder().build();

  private HarborLedger.Action allocate(Attributes attributes) {
    return new HarborLedger.Action(
        "allocateStats",
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        attributes,
        null,
        null);
  }

  @Test
  void levelingRequiresTheExactCurrentPriceAndEnoughNotes() {
    var ledger = new HarborLedger();
    var pricing = new HarborCatalog.LevelUp(23, 7);
    var purchase = new HarborLedger.Action("levelUp", null, null, null, null, null, null, null, 23);
    assertThatThrownBy(() -> ledger.levelUp(purchase, null)).isInstanceOf(CoreException.class);
    assertThat(ledger.levelUp(purchase, pricing).type()).isEqualTo("poor");
    assertThat(ledger.growth).isEqualTo(CharacterGrowth.INITIAL);
    ledger.coins = 100;
    assertThat(ledger.levelUp(purchase, pricing).type()).isEqualTo("leveled");
    assertThatThrownBy(() -> ledger.levelUp(purchase, pricing)).isInstanceOf(CoreException.class);
    assertThat(ledger.coins).isEqualTo(77);
    assertThat(ledger.growth.level()).isEqualTo(2);
    assertThat(pricing.price(ledger.growth.level())).isEqualTo(30);
    ledger.apply(allocate(new Attributes(0, 0, 1, 0, 0)), 1, new Random());
    assertThat(ledger.growth.attributes().strength()).isEqualTo(1);
  }

  private HarborLedger.Action shop(
      String type, String item, int count, Integer price, long version) {
    return new HarborLedger.Action(
        type, null, null, item, null, null, null, null, price, null, null, count, version);
  }

  @Test
  void buyingSeveralLevelsIsOneAtomicCharge() {
    var ledger = new HarborLedger();
    var purchase = shop("levelUp", null, 3, 450, 0);
    ledger.coins = 449;
    assertThat(ledger.apply(purchase, 0, new Random()).type()).isEqualTo("poor");
    assertThat(ledger.growth.level()).isEqualTo(1);
    ledger.coins = 900;
    ledger.apply(purchase, 1, new Random());
    assertThat(ledger.growth.level()).isEqualTo(4);
    assertThatThrownBy(() -> ledger.apply(purchase, 2, new Random()))
        .isInstanceOf(CoreException.class);
    ledger.apply(allocate(new Attributes(2, 1, 0, 0, 0)), 3, new Random());
    assertThat(ledger.coins).isEqualTo(450);
  }

  @Test
  void revivalStonesShareStockVersionAndCannotBeSpentTwice() {
    var ledger =
        json.readValue(
            "{\"coins\":60,\"potions\":{\"health\":2,\"focus\":1,\"version\":7}}",
            HarborLedger.class);
    var random = new Random();
    assertThat(ledger.potions.revival()).isZero();
    assertThatThrownBy(() -> ledger.apply(shop("buyPotion", "revival", 1, 1, 7), 0, random))
        .isInstanceOf(CoreException.class);
    ledger.apply(shop("buyPotion", "revival", 2, 60, 7), 1, random);
    var saved = json.readValue(json.writeValueAsString(ledger), HarborLedger.class);
    assertThat(saved.coins).isZero();
    assertThat(saved.potions).isEqualTo(new HarborLedger.Potions(2, 1, 2, 8));
    var use = shop("usePotion", "revival", 1, null, 8);
    assertThat(saved.apply(use, 2, random).type()).isEqualTo("potionUsed");
    assertThatThrownBy(() -> saved.apply(use, 3, random)).isInstanceOf(CoreException.class);
    assertThat(saved.potions).isEqualTo(new HarborLedger.Potions(2, 1, 1, 9));
  }

  @Test
  void stockChangesOncePerVersionAndSurvivesReload() {
    var ledger = json.readValue("{\"coins\":30}", HarborLedger.class);
    var random = new Random();
    var buy = shop("buyPotion", "health", 3, 18, 0);
    assertThat(ledger.apply(shop("usePotion", "focus", 1, null, 0), 0, random).type())
        .isEqualTo("empty");
    assertThatThrownBy(() -> ledger.apply(shop("buyPotion", "health", 3, 6, 0), 1, random))
        .isInstanceOf(CoreException.class);
    assertThat(ledger.apply(buy, 2, random).type()).isEqualTo("potionBought");
    assertThatThrownBy(() -> ledger.apply(buy, 3, random)).isInstanceOf(CoreException.class);
    assertThat(ledger.apply(shop("buyPotion", "focus", 4, 16, 1), 4, random).type())
        .isEqualTo("poor");
    ledger.apply(shop("buyPotion", "focus", 3, 12, 1), 5, random);
    var saved = json.readValue(json.writeValueAsString(ledger), HarborLedger.class);
    var drink = shop("usePotion", "health", 1, null, 2);
    assertThat(saved.apply(drink, 6, random).type()).isEqualTo("potionUsed");
    assertThatThrownBy(() -> saved.apply(drink, 7, random)).isInstanceOf(CoreException.class);
    for (var invalid :
        new HarborLedger.Action[] {
          shop("usePotion", "focus", 2, null, 3),
          shop("buyPotion", "health", 0, 0, 3),
          shop("buyPotion", "gold", 1, 1, 3),
          shop("buyPotion", "focus", 100, 400, 3)
        })
      assertThatThrownBy(() -> saved.apply(invalid, 8, random)).isInstanceOf(CoreException.class);
    assertThat(saved.coins).isZero();
    assertThat(saved.potions).isEqualTo(new HarborLedger.Potions(2, 3, 0, 3));
  }

  @Test
  void existingAccountStartsWithNoSpendablePoints() {
    var ledger = json.readValue("{\"coins\":126}", HarborLedger.class);
    assertThat(ledger.growth).isEqualTo(CharacterGrowth.INITIAL);
    var action = allocate(new Attributes(1, 0, 0, 0, 0));
    assertThatThrownBy(() -> ledger.apply(action, 0, new Random()))
        .isInstanceOf(CoreException.class);
    assertThat(ledger.coins).isEqualTo(126);
  }

  @Test
  void allocationsSurviveReloadAndDuplicateDelivery() {
    var ledger = new HarborLedger();
    ledger.growth = new CharacterGrowth(4, CharacterGrowth.INITIAL.attributes());
    var totals = new Attributes(1, 0, 1, 0, 0);
    var action = allocate(totals);
    ledger.apply(action, 0, new Random());
    var saved = json.readValue(json.writeValueAsString(ledger), HarborLedger.class);
    saved.apply(action, 1, new Random());
    assertThat(saved.growth.attributes()).isEqualTo(totals);
    assertThat(saved.growth.level()).isEqualTo(4);
    var last = new Attributes(1, 0, 1, 1, 0);
    saved.apply(allocate(last), 2, new Random());
    assertThat(saved.growth.attributes()).isEqualTo(last);
  }

  @Test
  void disallowsOverspendingRefundsNegativeAndOverflowingInputs() {
    var growth = new CharacterGrowth(3, new Attributes(1, 0, 0, 0, 0));
    for (var invalid :
        new Attributes[] {
          null,
          new Attributes(0, 1, 0, 0, 0),
          new Attributes(1, 1, 0, 1, 0),
          new Attributes(1, -1, 0, 0, 0),
          new Attributes(1, Integer.MAX_VALUE, 0, 0, 0)
        }) assertThatThrownBy(() -> growth.allocate(invalid)).isInstanceOf(CoreException.class);
  }
}
