package com.kordi_api.harbor;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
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
  private final Clock clock;
  private final ApplicationEventPublisher events;
  private final HarborLocations locations;
  private final JsonMapper json = JsonMapper.builder().build();

  private HarborLedger snapshot(HarborAccount account) {
    return json.readValue(account.getLedger(), HarborLedger.class);
  }

  private HarborLedger read(Long userId) {
    return accounts.findById(userId).map(this::snapshot).orElseGet(HarborLedger::new);
  }

  @Transactional(readOnly = true)
  public HarborLedger.Change get(Long userId) {
    long receivedAt = clock.millis();
    return new HarborLedger.Change(read(userId), null, clock.millis(), receivedAt);
  }

  @Transactional(readOnly = true)
  public Map<String, String> look(Long userId) {
    return Map.copyOf(read(userId).wardrobe.look);
  }

  @Transactional
  public HarborLedger.Change change(Long userId, HarborLedger.Action action) {
    long receivedAt = clock.millis();
    if (Set.of("cast", "sell", "upgrade", "buyFashion", "dispatchBonus", "buyBait", "startTourney")
            .contains(action.type())
        && !(action.target() != null && "cast".equals(action.type())
            ? locations.permitsCast(userId, action.site(), action.target())
            : locations.permits(userId, action.type(), action.site())))
      throw new CoreException(CoreExceptionCode.FORBIDDEN);
    accounts.createIfMissing(userId, json.writeValueAsString(new HarborLedger()));
    var account = accounts.forUpdate(userId).orElseThrow();
    var ledger = snapshot(account);
    var previous = Map.copyOf(ledger.wardrobe.look);
    // A reel that reached us inside the window stays valid while it waits for the row lock.
    // Start a fresh cast when it is actually created so database work does not consume its wait.
    long actionTime = "reel".equals(action.type()) ? receivedAt : clock.millis();
    var receipt = ledger.apply(action, actionTime, ThreadLocalRandom.current());
    account.setLedger(json.writeValueAsString(ledger));
    if (!previous.equals(ledger.wardrobe.look))
      events.publishEvent(new HarborLookChanged(userId, Map.copyOf(ledger.wardrobe.look)));
    return new HarborLedger.Change(ledger, receipt, clock.millis(), receivedAt);
  }
}
