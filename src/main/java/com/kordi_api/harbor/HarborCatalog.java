package com.kordi_api.harbor;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.ToDoubleFunction;
import tools.jackson.databind.json.JsonMapper;

public final class HarborCatalog {
  record BaitOffer(int price, int quantity) {}

  record Economy(
      Map<String, Integer> garment,
      Map<String, Integer> headwear,
      Map<String, Integer> trinket,
      int reelPrice,
      BaitOffer bait,
      BaitOffer bulkBait) {}

  static final Economy ECONOMY =
      JsonMapper.builder()
          .build()
          .readValue(HarborCatalog.class.getResourceAsStream("/world-economy.json"), Economy.class);

  private HarborCatalog() {}

  record Fish(String id) {
    int price() {
      return FishingEncounters.CATALOG.species().get(id).price();
    }
  }

  record Piece(String slot, int price) {}

  private static final List<Fish> NORTH =
      List.of(
          new Fish("smelt"),
          new Fish("wrasse"),
          new Fish("amberjack"),
          new Fish("cod"),
          new Fish("halibut"),
          new Fish("wolffish"),
          new Fish("herring"),
          new Fish("rockfish"),
          new Fish("dogfish"),
          new Fish("monkfish"),
          new Fish("sardine"),
          new Fish("mackerel"),
          new Fish("haddock"),
          new Fish("redSnapper"),
          new Fish("atlanticSalmon"),
          new Fish("seaRobin"),
          new Fish("bluefinTuna"),
          new Fish("swordfish"),
          new Fish("arcticChar"),
          new Fish("pollock"),
          new Fish("capelin"),
          new Fish("atkaMackerel"),
          new Fish("sablefish"),
          new Fish("lumpfish"),
          new Fish("bonito"),
          new Fish("oarfish"),
          new Fish("coelacanth"));
  private static final List<Fish> FRONT =
      List.of(
          new Fish("clownfish"),
          new Fish("butterflyfish"),
          new Fish("seahorse"),
          new Fish("lionfish"),
          new Fish("stingray"),
          new Fish("pufferfish"),
          new Fish("flyingfish"),
          new Fish("needlefish"),
          new Fish("parrotfish"),
          new Fish("blueTang"),
          new Fish("goby"),
          new Fish("royalGramma"),
          new Fish("triggerfish"),
          new Fish("morayEel"),
          new Fish("mahiMahi"),
          new Fish("oceanSunfish"),
          new Fish("hammerhead"),
          new Fish("mantaRay"),
          new Fish("moorishIdol"),
          new Fish("cardinalfish"),
          new Fish("yellowTang"),
          new Fish("emperorAngel"),
          new Fish("sergeantMajor"),
          new Fish("squirrelfish"),
          new Fish("barracuda"),
          new Fish("sailfish"),
          new Fish("whaleShark"));
  private static final List<Fish> STREAM =
      List.of(
          new Fish("minnow"),
          new Fish("crucian"),
          new Fish("bitterling"),
          new Fish("catfish"),
          new Fish("mandarinFish"),
          new Fish("stripedShiner"),
          new Fish("darkChub"),
          new Fish("ayu"),
          new Fish("lenok"),
          new Fish("cherrySalmon"),
          new Fish("carp"),
          new Fish("koi"),
          new Fish("grassCarp"),
          new Fish("silverCarp"),
          new Fish("loach"),
          new Fish("spinedLoach"),
          new Fish("gudgeon"),
          new Fish("perch"),
          new Fish("bluegill"),
          new Fish("bass"),
          new Fish("snakehead"),
          new Fish("riverEel"),
          new Fish("bullhead"),
          new Fish("icefish"),
          new Fish("shiner"),
          new Fish("trout"),
          new Fish("crayfish"));
  private static final Fish BELL_TROUT = new Fish("bellTrout");
  private static final List<Fish> SPRING =
      List.of(new Fish("trout"), new Fish("lenok"), BELL_TROUT);
  private static final List<Fish> SPECIES =
      java.util.stream.Stream.of(NORTH, FRONT, STREAM, List.of(BELL_TROUT))
          .flatMap(List::stream)
          .toList();
  private static final Set<String> DAY =
      Set.of(
          "stripedShiner",
          "ayu",
          "cherrySalmon",
          "koi",
          "grassCarp",
          "perch",
          "bluegill",
          "atkaMackerel",
          "bonito",
          "yellowTang",
          "emperorAngel",
          "bitterling",
          "arcticChar",
          "moorishIdol",
          "wrasse",
          "amberjack",
          "clownfish",
          "butterflyfish",
          "flyingfish",
          "blueTang",
          "mackerel",
          "redSnapper",
          "bluefinTuna",
          "swordfish",
          "royalGramma",
          "mahiMahi",
          "oceanSunfish",
          "mantaRay",
          "sailfish",
          "whaleShark");
  private static final Set<String> NIGHT =
      Set.of(
          "loach",
          "snakehead",
          "riverEel",
          "bullhead",
          "sablefish",
          "squirrelfish",
          "catfish",
          "cardinalfish",
          "wolffish",
          "dogfish",
          "monkfish",
          "lionfish",
          "needlefish",
          "crayfish",
          "seaRobin",
          "oarfish",
          "coelacanth",
          "morayEel",
          "hammerhead");
  private static final Set<String> COOL =
      Set.of(
          "lenok",
          "cherrySalmon",
          "icefish",
          "capelin",
          "atkaMackerel",
          "sablefish",
          "lumpfish",
          "arcticChar",
          "pollock",
          "smelt",
          "cod",
          "halibut",
          "herring",
          "trout",
          "sardine",
          "mackerel",
          "haddock",
          "atlanticSalmon",
          "bluefinTuna",
          "oarfish",
          "coelacanth");
  private static final Map<String, Piece> PIECES = new HashMap<>();

  static {
    ECONOMY.garment.forEach((id, price) -> piece("garment", id, price));
    ECONOMY.headwear.forEach((id, price) -> piece("headwear", id, price));
    ECONOMY.trinket.forEach((id, price) -> piece("trinket", id, price));
  }

  private static void piece(String slot, String id, int price) {
    PIECES.put(id, new Piece(slot, price));
  }

  static Piece item(String id) {
    return PIECES.get(id);
  }

  public static boolean matchesSlot(String slot, String item) {
    var piece = PIECES.get(item);
    return piece != null && piece.slot().equals(slot);
  }

  public static boolean site(String site) {
    return "north".equals(site) || "front".equals(site) || "stream".equals(site);
  }

  private static List<Fish> table(String site) {
    return "north".equals(site) ? NORTH : "stream".equals(site) ? STREAM : FRONT;
  }

  public static boolean species(String id) {
    return SPECIES.stream().anyMatch(f -> f.id.equals(id));
  }

  static Fish catchAt(String site, double roll) {
    return draw(table(site), roll, f -> FishingEncounters.CATALOG.species().get(f.id).weight());
  }

  static int reelWindow(Fish fish, boolean upgraded) {
    int window =
        fish == null ? 1100 : FishingEncounters.CATALOG.species().get(fish.id).legacyWindow();
    return window + (upgraded ? 800 : 0);
  }

  static boolean timed(String fish) {
    return DAY.contains(fish) || NIGHT.contains(fish);
  }

  static Fish seasonalAt(String site, double roll, long at) {
    return seasonalAt(site, roll, at, null, 0);
  }

  static Fish seasonalAt(String site, double roll, long at, String habitat, double shoreDistance) {
    return seasonalAt(site, roll, at, habitat, shoreDistance, shoreDistance);
  }

  static Fish seasonalAt(
      String site, double roll, long at, String habitat, double shoreDistance, double depth) {
    var date = Instant.ofEpochMilli(at).atOffset(ZoneOffset.ofHours(9));
    boolean day = com.kordi_api.world.WorldClock.daylight(at);
    boolean cool = date.getMonthValue() >= 10 || date.getMonthValue() <= 3;
    var pool = "stream".equals(site) && "spring".equals(habitat) ? SPRING : table(site);
    var available =
        pool.stream().filter(f -> day ? !NIGHT.contains(f.id) : !DAY.contains(f.id)).toList();
    double shallow = !"stream".equals(site) && depth > 0 ? Math.max(0, 3 - depth) : 0;
    double offshore = "stream".equals(site) ? 0 : Math.clamp((depth - 9) / 7, 0, 1);
    return draw(
        available,
        roll,
        f -> {
          var profile = FishingEncounters.CATALOG.species().get(f.id);
          int bonus =
              "rocks".equals(habitat) && "crayfish".equals(f.id)
                  ? 3
                  : profile.habitat().equals(habitat) && shoreDistance >= profile.minShore()
                      ? 2
                      : 1;
          double weight = profile.weight() * (cool == COOL.contains(f.id) ? 1.08 : 1) * bonus;
          if (profile.minShore() <= 2.5) weight *= 1 + shallow;
          if (offshore == 0) return weight;
          return weight * (1 + offshore * (offshoreAffinity(profile) - 1));
        });
  }

  private static double offshoreAffinity(FishingEncounters.Species profile) {
    if (profile.minShore() >= 5.5) return 3.5;
    if (profile.habitat().equals("open") && profile.minShore() >= 2.5) return 1;
    return profile.minShore() >= 3.5 ? .45 : .08;
  }

  private static Fish draw(List<Fish> table, double roll, ToDoubleFunction<Fish> weight) {
    double total = table.stream().mapToDouble(weight).sum();
    double ticket = total * roll;
    for (var fish : table) {
      ticket -= weight.applyAsDouble(fish);
      if (ticket < 0) return fish;
    }
    return table.getLast();
  }

  static long value(Map<String, Integer> basket) {
    return SPECIES.stream().mapToLong(f -> (long) basket.getOrDefault(f.id, 0) * f.price()).sum();
  }
}
