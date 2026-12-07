package com.kordi_api.harbor;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import jakarta.validation.constraints.*;
import java.util.*;
import java.util.random.RandomGenerator;

/** Stored snapshot. Every change is applied under the account's database row lock. */
public class HarborLedger {
  public long coins;
  public boolean dispatchPaid;
  public Map<String, Integer> basket = new HashMap<>();
  public boolean upgraded;
  public Cast cast;
  public Wardrobe wardrobe = new Wardrobe();

  public static class Wardrobe {
    public Set<String> owned = new LinkedHashSet<>();
    public Map<String, String> look = new HashMap<>();
  }

  public record Target(double x, double z) {}

  public record Cast(String id, String site, long bite, long end, Long started, Target target) {}

  public record Action(
      @NotBlank @Size(max = 24) String type,
      @Size(max = 12) String site,
      @Size(max = 36) String id,
      @Size(max = 24) String item,
      @Size(max = 10) String slot,
      Target target) {
    public Action(String type, String site, String id, String item, String slot) {
      this(type, site, id, item, slot, null);
    }
  }

  public record Receipt(String type, String fish, Long coins) {
    static Receipt of(String type) {
      return new Receipt(type, null, null);
    }
  }

  public record Change(HarborLedger ledger, Receipt receipt, long serverTime, long receivedAt) {}

  Receipt apply(Action a, long now, RandomGenerator random) {
    return switch (a.type()) {
      case "cast" -> {
        if (!HarborCatalog.site(a.site()) || a.id() == null || !a.id().matches("[0-9a-fA-F-]{36}"))
          throw invalid();
        if (cast != null && now <= cast.end()) yield Receipt.of("stale");
        long bite = now + 3000 + random.nextInt(3201);
        cast = new Cast(a.id(), a.site(), bite, bite + (upgraded ? 1900 : 1100), now, a.target());
        yield Receipt.of("cast");
      }
      case "reel" -> {
        if (cast == null || !cast.id().equals(a.id()) || !cast.site().equals(a.site()))
          yield Receipt.of("stale");
        var current = cast;
        cast = null;
        if (now < current.bite()) yield Receipt.of("early");
        if (now > current.end()) yield Receipt.of("late");
        var fish = HarborCatalog.catchAt(current.site(), random.nextDouble());
        basket.merge(fish.id(), 1, Math::addExact);
        yield new Receipt("caught", fish.id(), null);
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
