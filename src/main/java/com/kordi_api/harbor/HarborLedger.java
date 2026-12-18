package com.kordi_api.harbor;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.world.HallFishingWater;
import com.kordi_api.world.HallFishingWater.Point;
import jakarta.annotation.Nullable;
import jakarta.validation.constraints.*;
import java.util.*;
import java.util.random.RandomGenerator;

/** Stored snapshot. Every change is applied under the account's database row lock. */
public class HarborLedger {
  static final long WALLET_LIMIT = 1_000_000_000L;
  public long coins;
  public CharacterGrowth growth = CharacterGrowth.INITIAL;
  public HuntRecovery recovery = HuntRecovery.INITIAL;

  public record Potions(int health, int focus, Integer revival, long version) {
    static final Map<String, String> CODES =
        Map.of("health", "health-potion", "focus", "focus-potion", "revival", "revival-stone");

    Potions withInventory(Map<String, Integer> stock) {
      return new Potions(
          stock.getOrDefault(CODES.get("health"), 0),
          stock.getOrDefault(CODES.get("focus"), 0),
          stock.getOrDefault(CODES.get("revival"), 0),
          version);
    }

    int count(String item) {
      return switch (item) {
        case "health" -> health;
        case "focus" -> focus;
        case "revival" -> revival;
        default -> throw invalid();
      };
    }

    public Potions {
      // Ledgers saved before revival stones have no revival field.
      if (revival == null) revival = 0;
    }
  }

  public Potions potions = new Potions(0, 0, 0, 0);
  public boolean dispatchPaid;
  public Map<String, Integer> basket = new HashMap<>();

  public record Specimen(int mm, int grams, String color, long at) {}

  public record FishRecord(Specimen last, Specimen longest, Specimen heaviest, Specimen rare) {}

  public Map<String, FishRecord> records = new HashMap<>();

  static Specimen specimen(String fish, String key, long at) {
    return specimen(fish, key, at, 0);
  }

  static Specimen specimen(String fish, String key, long at, int generation) {
    var cell = (key == null ? "0:0" : key).split(":");
    int x = Integer.parseInt(cell[0]), z = Integer.parseInt(cell[1]);
    int seed = (fish + ":" + x + ":" + z + ":" + HarborSchools.schoolHour(x, z, at)).hashCode();
    seed ^= generation * 0x6a09e667;
    seed = (seed ^ (seed >>> 16)) * 0x7feb352d;
    seed ^= seed >>> 15;
    double scale = .7 + (seed & 1023) / 1705.0;
    double build = .88 + ((seed >>> 10) & 255) / 1062.5;
    int roll = seed >>> 24;
    var base = FishingEncounters.CATALOG.species().get(fish);
    return new Specimen(
        (int) Math.round(base.cm() * 10 * scale),
        (int) Math.round(base.grams() * scale * scale * scale * build),
        roll == 0 ? "gold" : roll <= 3 ? "pearl" : "normal",
        at);
  }

  private void measure(String fish, Cast line, long now) {
    var last =
        specimen(
            fish,
            line.shadow(),
            line.school() != null ? line.school() : line.started() != null ? line.started() : now,
            line.encounter() == null ? 0 : line.encounter().generation());
    var old = records.get(fish);
    records.put(
        fish,
        new FishRecord(
            last,
            old != null && old.longest.mm >= last.mm ? old.longest : last,
            old != null && old.heaviest.grams >= last.grams ? old.heaviest : last,
            !last.color.equals("normal") ? last : old == null ? null : old.rare));
  }

  public Map<String, Integer> discovered = new HashMap<>();
  public Set<String> donated = new LinkedHashSet<>();
  public Set<String> models = new LinkedHashSet<>();
  public Map<String, Long> shy = new HashMap<>();

  public record Replacement(long hour, int generation) {}

  public Map<String, Replacement> replacements = new HashMap<>();
  public int bait;
  public List<String> recentCasts = new ArrayList<>();
  public String food = "basic";
  public Map<String, Integer> baitLosses = new HashMap<>();
  public Tourney tourney;
  public Long tourneyRewardDay;
  public boolean upgraded;
  public Cast cast;
  public Wardrobe wardrobe = new Wardrobe();

  public static class Wardrobe {
    public Set<String> owned = new LinkedHashSet<>();
    public Map<String, String> look = new HashMap<>();
  }

  public record Cast(
      String id,
      String site,
      long bite,
      long end,
      Long started,
      Point target,
      Point lure,
      Boolean dry,
      String shadow,
      Long school,
      Boolean hunt,
      FishingEncounters.Encounter encounter) {}

  public record Tourney(long end, int count, String site, long day) {}

  public record Action(
      @NotBlank @Size(max = 24) String type,
      @Size(max = 12) String site,
      @Size(max = 36) String id,
      @Size(max = 24) String item,
      @Size(max = 10) String slot,
      Point target,
      Boolean hunt,
      Boolean useBait,
      @Nullable @Positive Integer quotedPrice,
      Boolean live,
      @Nullable CharacterGrowth.Attributes attributes,
      @Nullable @Min(1) @Max(99) Integer quantity,
      @Nullable @PositiveOrZero Long potionVersion) {
    public Action(
        String type,
        String site,
        String id,
        String item,
        String slot,
        Point target,
        Boolean hunt,
        Boolean useBait,
        Integer quotedPrice,
        Boolean live) {
      this(type, site, id, item, slot, target, hunt, useBait, quotedPrice, live, null, null, null);
    }

    public Action(
        String type,
        String site,
        String id,
        String item,
        String slot,
        Point target,
        Boolean hunt,
        Boolean useBait,
        Integer quotedPrice) {
      this(type, site, id, item, slot, target, hunt, useBait, quotedPrice, false);
    }

    public Action(
        String type,
        String site,
        String id,
        String item,
        String slot,
        Point target,
        Boolean hunt,
        Boolean useBait) {
      this(type, site, id, item, slot, target, hunt, useBait, null);
    }

    private void requireQuote(int price) {
      if (!Objects.equals(quotedPrice, price))
        throw new CoreException(CoreExceptionCode.DATA_CONFLICT);
    }

    public Action(String type, String site, String id, String item, String slot) {
      this(type, site, id, item, slot, null, false, false);
    }
  }

  public record Receipt(String type, String fish, Long coins) {
    static Receipt of(String type) {
      return new Receipt(type, null, null);
    }
  }

  public record Change(HarborLedger ledger, Receipt receipt, long serverTime, long receivedAt) {}

  void rememberDiscoveries() {
    basket.forEach((fish, count) -> discovered.merge(fish, count, Math::max));
  }

  /** Ending an encounter consumes the resident even if the angler missed the bite. */
  private void finishShadow(Cast line, long now) {
    shy.values().removeIf(until -> until <= now);
    if (line == null || line.shadow() == null) return;
    String key = line.shadow();
    long cooldown = HarborSchools.cooldown(line.site(), line.target());
    if (now < line.end() + cooldown) shy.put(key, now + cooldown);
    replacements
        .entrySet()
        .removeIf(e -> e.getValue().hour() != HarborSchools.schoolHour(e.getKey(), now));
    long hour = HarborSchools.schoolHour(key, line.school() == null ? now : line.school());
    if (hour == HarborSchools.schoolHour(key, now)) {
      int generation = line.encounter() == null ? 0 : line.encounter().generation();
      replacements.put(key, new Replacement(hour, generation + 1));
    }
  }

  private static long day(long now) {
    return Math.floorDiv(now + 9 * 3_600_000L, 86_400_000L);
  }

  private boolean credit(long amount) {
    if (amount > WALLET_LIMIT - coins) return false;
    coins += amount;
    return true;
  }

  Receipt apply(Action a, long now, RandomGenerator random) {
    rememberDiscoveries();
    return switch (a.type()) {
      case "cast" -> {
        if (!HarborCatalog.site(a.site()) || a.id() == null || !a.id().matches("[0-9a-fA-F-]{36}"))
          throw invalid();
        if (recentCasts.contains(a.id())
            || (cast != null && (cast.id().equals(a.id()) || now <= cast.end())))
          yield Receipt.of("stale");
        if (recentCasts.size() >= 64) recentCasts.removeFirst();
        recentCasts.add(a.id());
        finishEncounter(cast, now);
        finishShadow(cast, now);
        if (a.target() == null) {
          if (Boolean.TRUE.equals(a.hunt())) throw invalid();
          long bite = now + 1700 + random.nextInt(2001);
          cast =
              new Cast(
                  a.id(),
                  a.site(),
                  bite,
                  bite + (upgraded ? 3200 : 1800),
                  now,
                  null,
                  null,
                  false,
                  null,
                  null,
                  false,
                  null);
          yield Receipt.of("cast");
        }
        if (!HallFishingWater.water(a.site(), a.target())) throw invalid();
        boolean baited = Boolean.TRUE.equals(a.useBait()) && bait > 0;
        if (baited) bait--;
        if (Boolean.TRUE.equals(a.live())) {
          cast =
              FishingEncounters.waiting(
                  a.id(),
                  a.site(),
                  a.target(),
                  now,
                  food,
                  baited,
                  now + FishingEncounters.CATALOG.splashMs(),
                  List.of());
          yield Receipt.of("cast");
        }
        cast =
            FishingEncounters.cast(
                a.id(),
                a.site(),
                a.target(),
                now,
                food,
                baited,
                shy,
                replacements,
                baitLosses.getOrDefault(a.site(), 0),
                upgraded,
                random);
        yield Receipt.of(Boolean.TRUE.equals(cast.dry()) ? "dry" : "cast");
      }
      case "search" -> {
        if (cast == null
            || !cast.id().equals(a.id())
            || !cast.site().equals(a.site())
            || cast.encounter() == null
            || !"searching".equals(cast.encounter().outcome())
            || now < cast.bite()
            || now > cast.end()) yield Receipt.of("stale");
        cast =
            FishingEncounters.search(
                cast,
                now,
                shy,
                replacements,
                baitLosses.getOrDefault(cast.site(), 0),
                upgraded,
                random);
        yield Receipt.of("cast");
      }
      case "equipFood" -> {
        if (a.item() == null || !FishingEncounters.FOODS.contains(a.item())) throw invalid();
        food = a.item();
        yield Receipt.of("foodEquipped");
      }
      case "reel", "retract" -> {
        if (cast == null || !cast.id().equals(a.id()) || !cast.site().equals(a.site()))
          yield Receipt.of("stale");
        var current = cast;
        cast = null;
        finishEncounter(current, now);
        finishShadow(current, now);
        if (Boolean.TRUE.equals(current.dry())) yield Receipt.of("retracted");
        if (now < current.bite()) yield Receipt.of("early");
        if (current.encounter() != null && "stolen".equals(current.encounter().outcome()))
          yield Receipt.of("stolen");
        if (now > current.end()) yield Receipt.of("late");
        // A withdrawal requested before the displayed bite cannot turn into a catch in transit.
        if ("retract".equals(a.type())) yield Receipt.of("retracted");
        String fish =
            current.encounter() != null
                ? current.encounter().fish()
                : catchFish(current, random).id();
        measure(fish, current, now);
        basket.merge(fish, 1, Math::addExact);
        discovered.merge(fish, 1, Math::addExact);
        if (current.lure() != null
            && tourney != null
            && tourney.site().equals(current.site())
            && now <= tourney.end()
            && current.started() != null
            && current.started() >= tourney.end() - 180_000L) {
          tourney = new Tourney(tourney.end(), tourney.count() + 1, tourney.site(), tourney.day());
        }
        yield new Receipt("caught", fish, null);
      }
      case "buyBait" -> {
        var offer =
            switch (a.item() == null ? "pack" : a.item()) {
              case "pack" -> HarborCatalog.ECONOMY.bait();
              case "bulk" -> HarborCatalog.ECONOMY.bulkBait();
              default -> throw invalid();
            };
        a.requireQuote(offer.price());
        if (coins < offer.price()) yield Receipt.of("poor");
        coins -= offer.price();
        bait = Math.addExact(bait, offer.quantity());
        yield Receipt.of("baitBought");
      }
      case "donateFish", "makeFishModel" -> {
        if (!HarborCatalog.species(a.item())) throw invalid();
        boolean replica = a.type().equals("makeFishModel");
        var collection = replica ? models : donated;
        int count = basket.getOrDefault(a.item(), 0), cost = replica ? 3 : 1;
        if (collection.contains(a.item())) yield Receipt.of("owned");
        if (count < cost) yield Receipt.of("empty");
        basket.put(a.item(), count - cost);
        collection.add(a.item());
        yield Receipt.of(replica ? "modeledFish" : "donatedFish");
      }
      case "startTourney" -> {
        if (!HarborCatalog.site(a.site())) throw invalid();
        if (tourney != null || cast != null && now <= cast.end()) yield Receipt.of("stale");
        tourney = new Tourney(now + 180_000L, 0, a.site(), day(now));
        yield Receipt.of("tourneyStarted");
      }
      case "claimTourney" -> {
        var round = tourney;
        if (round == null || now < round.end()) yield Receipt.of("stale");
        if (round.count() < 3 || Objects.equals(tourneyRewardDay, round.day())) {
          tourney = null;
          yield Receipt.of("tourneyFinished");
        }
        long reward = Math.min(18, round.count() * 2L);
        if (!credit(reward)) yield Receipt.of("walletFull");
        tourney = null;
        tourneyRewardDay = round.day();
        yield new Receipt("tourneyReward", null, reward);
      }
      case "sell" -> {
        long value = HarborCatalog.value(basket);
        if (value == 0) yield Receipt.of("empty");
        if (!credit(value)) yield Receipt.of("walletFull");
        basket.clear();
        yield new Receipt("sold", null, value);
      }
      case "dispatchBonus" -> {
        if (dispatchPaid) yield Receipt.of("dispatchClaimed");
        if (!credit(6)) yield Receipt.of("walletFull");
        dispatchPaid = true;
        yield new Receipt("dispatchPaid", null, 6L);
      }
      case "buyPotion", "usePotion" -> potion(a);
      case "levelUp" -> levelUp(a, HarborCatalog.ECONOMY.levelUp());
      case "allocateStats" -> {
        growth = growth.allocate(a.attributes());
        yield Receipt.of("allocated");
      }
      case "upgrade" -> {
        if (upgraded) yield Receipt.of("owned");
        a.requireQuote(HarborCatalog.ECONOMY.reelPrice());
        if (coins < HarborCatalog.ECONOMY.reelPrice()) yield Receipt.of("poor");
        coins -= HarborCatalog.ECONOMY.reelPrice();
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
        if (buying) a.requireQuote(piece.price());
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

  private static int quantity(Action action) {
    int quantity = action.quantity() == null ? 1 : action.quantity();
    if (quantity < 1 || quantity > 99) throw invalid();
    return quantity;
  }

  private Receipt potion(Action action) {
    String item = action.item();
    if (item == null || !HarborCatalog.ECONOMY.potions().containsKey(item)) throw invalid();
    if (!Objects.equals(action.potionVersion(), potions.version()))
      throw new CoreException(CoreExceptionCode.DATA_CONFLICT);
    int stock = potions.count(item);
    if (action.type().equals("buyPotion")) {
      int count = quantity(action);
      int price = Math.multiplyExact(HarborCatalog.ECONOMY.potions().get(item).price(), count);
      action.requireQuote(price);
      if (coins < price) return Receipt.of("poor");
      if (stock > Integer.MAX_VALUE - count) throw invalid();
      coins -= price;
      stock += count;
    } else {
      if (quantity(action) != 1) throw invalid();
      if (stock == 0) return Receipt.of("empty");
      if ("revival".equals(item)) recovery = recovery.useStone(action.id());
      stock--;
    }
    potions =
        new Potions(
            "health".equals(item) ? stock : potions.health(),
            "focus".equals(item) ? stock : potions.focus(),
            "revival".equals(item) ? stock : potions.revival(),
            potions.version() + 1);
    return Receipt.of(action.type().equals("buyPotion") ? "potionBought" : "potionUsed");
  }

  // The quoted price grows every level, so a retry under the account lock cannot buy twice.
  Receipt levelUp(Action action, HarborCatalog.LevelUp pricing) {
    if (pricing == null) throw new CoreException(CoreExceptionCode.DATA_CONFLICT);
    int count = quantity(action);
    long price = 0;
    for (int i = 0; i < count; i++) price += pricing.price(growth.level() + i);
    if (price > WALLET_LIMIT) throw new CoreException(CoreExceptionCode.DATA_CONFLICT);
    action.requireQuote((int) price);
    if (coins < price) return Receipt.of("poor");
    coins -= price;
    growth = new CharacterGrowth(growth.level() + count, growth.attributes());
    return Receipt.of("leveled");
  }

  private void finishEncounter(Cast line, long now) {
    if (line == null
        || line.encounter() == null
        || now < line.bite()
        || Boolean.TRUE.equals(line.dry())) return;
    int losses =
        "stolen".equals(line.encounter().outcome())
            ? Math.min(2, baitLosses.getOrDefault(line.site(), 0) + 1)
            : 0;
    baitLosses.put(line.site(), losses);
  }

  private static HarborCatalog.Fish catchFish(Cast cast, RandomGenerator random) {
    if (cast.school() != null) {
      if (cast.shadow() != null)
        return HarborSchools.species(cast.site(), cast.shadow(), cast.school());
      if (cast.lure() != null && cast.target() != null)
        return HarborSchools.baitSpecies(cast.site(), cast.target(), cast.school());
    }
    if (Boolean.TRUE.equals(cast.hunt()) && cast.started() != null)
      return HarborCatalog.seasonalAt(cast.site(), random.nextDouble(), cast.started());
    return HarborCatalog.catchAt(cast.site(), random.nextDouble());
  }

  private static CoreException invalid() {
    return new CoreException(CoreExceptionCode.INVALID_REQUEST);
  }
}
