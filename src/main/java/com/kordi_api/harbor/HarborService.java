package com.kordi_api.harbor;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.inventory.ConsumableInventory;
import com.kordi_api.inventory.GearInventory;
import com.kordi_api.inventory.GearInventory.Layer;
import com.kordi_api.inventory.GearInventory.Source;
import com.kordi_api.world.HarborLocations;
import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class HarborService {
  private final HarborAccounts accounts;
  private final GearInventory gear;
  private final ConsumableInventory consumables;
  private final Clock clock;
  private final ApplicationEventPublisher events;
  private final HarborLocations locations;
  private final JsonMapper json = JsonMapper.builder().build();

  private HarborLedger snapshot(HarborAccount account) {
    return json.readValue(account.getLedger(), HarborLedger.class);
  }

  private HarborAccount lockAccount(Long userId) {
    accounts.createIfMissing(userId, json.writeValueAsString(new HarborLedger()));
    return accounts.forUpdate(userId).orElseThrow();
  }

  @Transactional(readOnly = true)
  public HuntRecovery recovery(Long userId) {
    return accounts
        .findById(userId)
        .map(account -> snapshot(account).recovery)
        .orElse(HuntRecovery.INITIAL);
  }

  // The socket may already be gone on refresh. Keep the wallet intact until the choice is final.
  // A stone still requires a live field and is settled under this same lock in change().
  @Transactional
  public HuntRecovery report(Long userId, HuntRecovery.Report report) {
    var account = lockAccount(userId);
    var ledger = snapshot(account);
    var next = ledger.recovery.apply(report);
    if (!next.equals(ledger.recovery)) {
      // RETURN may beat FALL on a reload. A completed stone or an earlier RETURN already
      // advanced this generation, so a late or repeated report never touches the next wallet.
      if (report.event() == HuntRecovery.Event.RETURN && ledger.coins > 0) {
        accounts.recordDefeatLoss(userId, "defeat:" + ledger.recovery.generation(), -ledger.coins);
        ledger.coins = 0;
      }
      ledger.recovery = next;
      account.setLedger(json.writeValueAsString(ledger));
    }
    return next;
  }

  private HarborLedger read(Long userId) {
    var ledger = accounts.findById(userId).map(this::snapshot).orElseGet(HarborLedger::new);
    loadWardrobe(userId, ledger.wardrobe, false);
    return ledger;
  }

  private void loadPotions(long userId, HarborLedger ledger) {
    // No row means zero, even if a stale copy of the old ledger still contains stock.
    ledger.potions =
        ledger.potions.withInventory(consumables.read(userId, HarborLedger.Potions.CODES.values()));
  }

  /** The wardrobe in the API is a projection of the same inventory used for character rewards. */
  private void loadWardrobe(Long userId, HarborLedger.Wardrobe wardrobe, boolean initialize) {
    var current = gear.read(userId, Layer.TAILOR);
    if (!current.owned().isEmpty()) {
      wardrobe.owned.clear();
      wardrobe.owned.addAll(current.owned());
      wardrobe.look.clear();
      wardrobe.look.putAll(current.equipped());
      return;
    }

    // Compatibility for a purchase made on an old server after the SQL backfill.
    wardrobe.owned.removeIf(item -> HarborCatalog.item(item) == null);
    wardrobe.look.entrySet().removeIf(e -> !HarborCatalog.matchesSlot(e.getKey(), e.getValue()));
    wardrobe.owned.addAll(wardrobe.look.values());
    if (initialize && !wardrobe.owned.isEmpty()) {
      gear.grant(userId, wardrobe.owned, Source.MIGRATION);
      gear.restore(userId, Layer.TAILOR, wardrobe.look);
    }
  }

  @Transactional(readOnly = true)
  public HarborLedger.Change get(Long userId) {
    long receivedAt = clock.millis();
    var ledger = read(userId);
    loadPotions(userId, ledger);
    ledger.rememberDiscoveries();
    return new HarborLedger.Change(ledger, null, clock.millis(), receivedAt);
  }

  @Transactional(readOnly = true)
  public Map<String, String> look(Long userId) {
    return Map.copyOf(read(userId).wardrobe.look);
  }

  @Transactional
  public HarborLedger.Change change(Long userId, HarborLedger.Action action) {
    long receivedAt = clock.millis();
    if (Set.of(
                "cast",
                "sell",
                "upgrade",
                "buyBait",
                "buyFashion",
                "dispatchBonus",
                "startTourney",
                "levelUp",
                "buyPotion",
                "usePotion")
            .contains(action.type())
        && !(action.target() == null
            ? locations.permits(userId, action.type(), action.site())
            : locations.permits(userId, action.type(), action.site(), action.target())))
      throw new CoreException(CoreExceptionCode.FORBIDDEN);
    var account = lockAccount(userId);
    var ledger = snapshot(account);
    // Only tailor commands can change this projection. Keep the reel/float timing path
    // free of inventory queries while holding the harbor row lock.
    if (Set.of("buyFashion", "wearFashion", "removeFashion").contains(action.type()))
      loadWardrobe(userId, ledger.wardrobe, true);
    if ("buyPotion".equals(action.type()) || "usePotion".equals(action.type()))
      loadPotions(userId, ledger);
    long previousCoins = ledger.coins;
    var stock = ledger.potions;
    var previous = Map.copyOf(ledger.wardrobe.look);
    // A reel that reached us inside the window stays valid while it waits for the row lock.
    // Start a fresh cast when it is actually created so database work does not consume its wait.
    long actionTime =
        "reel".equals(action.type()) || "retract".equals(action.type())
            ? receivedAt
            : clock.millis();
    var receipt = ledger.apply(action, actionTime, ThreadLocalRandom.current());
    if (stock.version() != ledger.potions.version()) {
      var item = action.item();
      consumables.settle(
          userId,
          HarborLedger.Potions.CODES.get(item),
          stock.count(item),
          ledger.potions.count(item),
          "potion:" + ledger.potions.version(),
          ledger.coins - previousCoins);
    }
    if ("buyFashion".equals(action.type()) && "bought".equals(receipt.type())) {
      gear.purchase(userId, action.item(), ledger.coins - previousCoins);
    }
    if (!previous.equals(ledger.wardrobe.look))
      gear.change(userId, Layer.TAILOR, previous, ledger.wardrobe.look);
    account.setLedger(json.writeValueAsString(ledger));
    if (!previous.equals(ledger.wardrobe.look))
      events.publishEvent(new HarborLookChanged(userId, Map.copyOf(ledger.wardrobe.look)));
    return new HarborLedger.Change(ledger, receipt, clock.millis(), receivedAt);
  }
}
