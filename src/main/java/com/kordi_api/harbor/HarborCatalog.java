package com.kordi_api.harbor;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.ToDoubleFunction;

public final class HarborCatalog {
  static final int REEL_PRICE = 36;
  static final int BAIT_PRICE = 6;

  private HarborCatalog() {}

  record Fish(String id, int price) {}

  record Piece(String slot, int price) {}

  private static final List<Fish> NORTH =
      List.of(
          new Fish("smelt", 6),
          new Fish("wrasse", 10),
          new Fish("amberjack", 16),
          new Fish("cod", 9),
          new Fish("halibut", 17),
          new Fish("wolffish", 22),
          new Fish("herring", 5),
          new Fish("rockfish", 12),
          new Fish("dogfish", 23),
          new Fish("monkfish", 28),
          new Fish("sardine", 5),
          new Fish("mackerel", 11),
          new Fish("haddock", 14),
          new Fish("redSnapper", 19),
          new Fish("atlanticSalmon", 24),
          new Fish("seaRobin", 27),
          new Fish("bluefinTuna", 36),
          new Fish("swordfish", 45),
          new Fish("oarfish", 55),
          new Fish("coelacanth", 68));
  private static final List<Fish> FRONT =
      List.of(
          new Fish("clownfish", 7),
          new Fish("butterflyfish", 10),
          new Fish("seahorse", 17),
          new Fish("lionfish", 21),
          new Fish("stingray", 25),
          new Fish("pufferfish", 11),
          new Fish("flyingfish", 13),
          new Fish("needlefish", 8),
          new Fish("parrotfish", 16),
          new Fish("blueTang", 18),
          new Fish("goby", 6),
          new Fish("royalGramma", 12),
          new Fish("triggerfish", 18),
          new Fish("morayEel", 28),
          new Fish("mahiMahi", 33),
          new Fish("oceanSunfish", 40),
          new Fish("hammerhead", 47),
          new Fish("mantaRay", 54),
          new Fish("sailfish", 59),
          new Fish("whaleShark", 68));
  private static final List<Fish> STREAM =
      List.of(new Fish("minnow", 5), new Fish("trout", 14), new Fish("crayfish", 19));
  private static final List<Fish> SPECIES =
      java.util.stream.Stream.of(NORTH, FRONT, STREAM).flatMap(List::stream).toList();
  private static final Set<String> DAY =
      Set.of(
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
    piece("garment", "tide-sailor", 36);
    piece("garment", "apricot-frock", 54);
    piece("garment", "kelp-haori", 72);
    piece("garment", "rain-slicker", 84);
    piece("garment", "velvet-maestro", 114);
    piece("garment", "cloud-cape", 144);
    piece("garment", "lantern-kimono", 180);
    piece("garment", "aurora-mantle", 240);
    piece("headwear", "shell-bonnet", 30);
    piece("headwear", "buoy-cap", 24);
    piece("headwear", "koi-comb", 63);
    piece("headwear", "brass-visor", 90);
    piece("headwear", "orchid-fascinator", 108);
    piece("headwear", "orrery-halo", 210);
    piece("trinket", "pearl-collar", 27);
    piece("trinket", "courier-satchel", 45);
    piece("trinket", "tide-lantern", 81);
    piece("trinket", "moth-wings", 165);
    piece("trinket", "compass-pin", 54);
    piece("trinket", "comet-ribbon", 135);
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
    return draw(table(site), roll, f -> priceWeight(f.price));
  }

  // Same curve as fishing-catalog.ts. Expensive fish stay rare without vanishing from the pool.
  private static double priceWeight(int price) {
    return Math.pow(.9, Math.min(30, price)) * Math.pow(.95, Math.max(0, price - 30));
  }

  static int reelWindow(Fish fish, boolean upgraded) {
    int price = fish == null ? 0 : fish.price;
    int shave = price >= 58 ? 320 : price >= 42 ? 240 : price >= 31 ? 150 : price >= 24 ? 70 : 0;
    return (upgraded ? 1900 : 1100) - shave;
  }

  static Fish seasonalAt(String site, double roll, long at) {
    var date = Instant.ofEpochMilli(at).atOffset(ZoneOffset.ofHours(9));
    boolean day = date.getHour() >= 6 && date.getHour() < 19;
    boolean cool = date.getMonthValue() >= 10 || date.getMonthValue() <= 3;
    var available =
        table(site).stream()
            .filter(f -> day ? !NIGHT.contains(f.id) : !DAY.contains(f.id))
            .toList();
    return draw(
        available, roll, f -> priceWeight(f.price) * (cool == COOL.contains(f.id) ? 1.08 : 1));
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
    return SPECIES.stream().mapToLong(f -> (long) basket.getOrDefault(f.id, 0) * f.price).sum();
  }
}
