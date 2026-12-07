package com.kordi_api.harbor;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.world.HarborLocations;
import jakarta.validation.constraints.*;
import java.util.*;
import java.util.random.RandomGenerator;

/** Stored snapshot. Every change is applied under the account's database row lock. */
public class HarborLedger {
  public long coins;
  public boolean dispatchPaid;
  public Map<String, Integer> basket = new HashMap<>();
  public boolean upgraded;
  public int bait;
  public Map<String, Integer> discovered = new HashMap<>();
  public Set<String> donated = new LinkedHashSet<>();
  public Set<String> models = new LinkedHashSet<>();
  public CatchRound tourney;
  public Long tourneyRewardDay;
  private static final long TOURNEY_LENGTH = 180_000L;

  public record CatchRound(long end, String site, int count, long day) {}

  public Cast cast;
  public Wardrobe wardrobe = new Wardrobe();

  public static class Wardrobe {
    public Set<String> owned = new LinkedHashSet<>();
    public Map<String, String> look = new HashMap<>();
  }

  public record Target(double x, double z) {}

  public record Cast(
      String id,
      String site,
      long bite,
      long end,
      Long started,
      Target target,
      Boolean hunt,
      Boolean dry,
      Target lure) {}

  public record Action(
      @NotBlank @Size(max = 24) String type,
      @Size(max = 12) String site,
      @Size(max = 36) String id,
      @Size(max = 24) String item,
      @Size(max = 10) String slot,
      Target target,
      Boolean hunt,
      Boolean useBait) {
    public Action(String type, String site, String id, String item, String slot) {
      this(type, site, id, item, slot, null, null, null);
    }
  }

  public record Receipt(String type, String fish, Long coins) {
    static Receipt of(String type) {
      return new Receipt(type, null, null);
    }
  }

  public record Change(HarborLedger ledger, Receipt receipt, long serverTime, long receivedAt) {}

  Receipt apply(Action a, long now, RandomGenerator random) {
    // Existing baskets are the only discovery evidence on older saves.
    basket.forEach((species, count) -> discovered.merge(species, count, Math::max));
    return switch (a.type()) {
      case "cast" -> {
        if (!HarborCatalog.site(a.site()) || a.id() == null || !a.id().matches("[0-9a-fA-F-]{36}"))
          throw invalid();
        if (cast != null && now <= cast.end()) yield Receipt.of("stale");
        boolean hunt = Boolean.TRUE.equals(a.hunt());
        if (hunt && a.target() == null) throw invalid();
        boolean baited = hunt && Boolean.TRUE.equals(a.useBait()) && bait > 0;
        if (baited) bait--;
        var lure =
            baited ? a.target() : hunt ? HarborLocations.fishLure(a.site(), a.target()) : null;
        boolean dry = hunt && lure == null;
        long bite = now + (dry ? 11000 : 5000 + random.nextInt(4501));
        cast =
            new Cast(
                a.id(),
                a.site(),
                bite,
                bite + (upgraded ? 1900 : 1100),
                now,
                a.target(),
                hunt,
                dry,
                lure);
        yield Receipt.of(dry ? "dry" : "cast");
      }
      case "reel" -> {
        if (cast == null || !cast.id().equals(a.id()) || !cast.site().equals(a.site()))
          yield Receipt.of("stale");
        var current = cast;
        cast = null;
        if (Boolean.TRUE.equals(current.dry())) yield Receipt.of("retracted");
        if (now < current.bite()) yield Receipt.of("early");
        if (now > current.end()) yield Receipt.of("late");
        var fish =
            Boolean.TRUE.equals(current.hunt()) && current.started() != null
                ? HarborCatalog.seasonalCatchAt(
                    current.site(), random.nextDouble(), current.started())
                : HarborCatalog.catchAt(current.site(), random.nextDouble());
        basket.merge(fish.id(), 1, Math::addExact);
        discovered.merge(fish.id(), 1, Math::addExact);
        if (Boolean.TRUE.equals(current.hunt())
            && tourney != null
            && tourney.site().equals(current.site())
            && now <= tourney.end()
            && current.started() != null
            && current.started() >= tourney.end() - TOURNEY_LENGTH) {
          tourney =
              new CatchRound(tourney.end(), tourney.site(), tourney.count() + 1, tourney.day());
        }
        yield new Receipt("caught", fish.id(), null);
      }
      case "buyBait" -> {
        if (coins < 3) yield Receipt.of("poor");
        coins -= 3;
        bait = Math.addExact(bait, 3);
        yield Receipt.of("baitBought");
      }
      case "donateFish", "makeFishModel" -> {
        if (!HarborCatalog.species(a.item())) throw invalid();
        boolean model = a.type().equals("makeFishModel");
        var collection = model ? models : donated;
        int cost = model ? 3 : 1, count = basket.getOrDefault(a.item(), 0);
        if (collection.contains(a.item())) yield Receipt.of("owned");
        if (count < cost) yield Receipt.of("empty");
        basket.put(a.item(), count - cost);
        collection.add(a.item());
        yield Receipt.of(model ? "modeledFish" : "donatedFish");
      }
      case "startTourney" -> {
        if (!HarborCatalog.site(a.site())) throw invalid();
        if (tourney != null || (cast != null && now <= cast.end())) yield Receipt.of("stale");
        long day = Math.floorDiv(now + 9 * 3_600_000L, 86_400_000L);
        tourney = new CatchRound(now + TOURNEY_LENGTH, a.site(), 0, day);
        yield Receipt.of("tourneyStarted");
      }
      case "claimTourney" -> {
        if (tourney == null || now < tourney.end()) yield Receipt.of("stale");
        var round = tourney;
        tourney = null;
        if (round.count() < 3 || Objects.equals(tourneyRewardDay, round.day()))
          yield Receipt.of("tourneyFinished");
        long reward = Math.min(18, round.count() * 2);
        coins = Math.addExact(coins, reward);
        tourneyRewardDay = round.day();
        yield new Receipt("tourneyReward", null, reward);
      }
      case "sell" -> {
        long value = HarborCatalog.value(basket);
        if (value == 0) yield Receipt.of("empty");
        coins = Math.addExact(coins, value);
        basket.clear();
        yield new Receipt("sold", null, value);
      }
      case "dispatchBonus" -> {
        if (dispatchPaid) yield Receipt.of("dispatchClaimed");
        dispatchPaid = true;
        coins = Math.addExact(coins, 6);
        yield new Receipt("dispatchPaid", null, 6L);
      }
      case "upgrade" -> {
        if (upgraded) yield Receipt.of("owned");
        if (coins < 18) yield Receipt.of("poor");
        coins -= 18;
        upgraded = true;
        yield Receipt.of("bought");
      }
      case "buyFashion", "wearFashion" -> {
        var piece = HarborCatalog.item(a.item());
        if (piece == null) throw invalid();
        boolean buying = a.type().equals("buyFashion");
        boolean owns = wardrobe.owned.contains(a.item());
        if (buying && owns) yield Receipt.of("owned");
        if (!buying && !owns) yield Receipt.of("stale");
        if (buying && coins < piece.price()) yield Receipt.of("poor");
        if (buying) {
          coins -= piece.price();
          wardrobe.owned.add(a.item());
        }
        wardrobe.look.put(piece.slot(), a.item());
        yield Receipt.of(buying ? "bought" : "owned");
      }
      case "removeFashion" -> {
        if (a.slot() == null || !Set.of("garment", "headwear", "trinket").contains(a.slot()))
          throw invalid();
        wardrobe.look.remove(a.slot());
        yield Receipt.of("owned");
      }
      default -> throw invalid();
    };
  }

  private static CoreException invalid() {
    return new CoreException(CoreExceptionCode.INVALID_REQUEST);
  }
}
