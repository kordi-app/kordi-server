package com.kordi_api.harbor;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

public final class HarborCatalog {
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
          new Fish("monkfish", 28));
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
          new Fish("blueTang", 18));
  private static final List<Fish> STREAM =
      List.of(new Fish("minnow", 5), new Fish("trout", 14), new Fish("crayfish", 19));
  private static final Map<String, Piece> PIECES = new HashMap<>();

  static {
    piece("garment", "tide-sailor", 12);
    piece("garment", "apricot-frock", 18);
    piece("garment", "kelp-haori", 24);
    piece("garment", "rain-slicker", 28);
    piece("garment", "velvet-maestro", 38);
    piece("garment", "cloud-cape", 48);
    piece("garment", "lantern-kimono", 60);
    piece("garment", "aurora-mantle", 80);
    piece("headwear", "shell-bonnet", 10);
    piece("headwear", "buoy-cap", 8);
    piece("headwear", "koi-comb", 21);
    piece("headwear", "brass-visor", 30);
    piece("headwear", "orchid-fascinator", 36);
    piece("headwear", "orrery-halo", 70);
    piece("trinket", "pearl-collar", 9);
    piece("trinket", "courier-satchel", 15);
    piece("trinket", "tide-lantern", 27);
    piece("trinket", "moth-wings", 55);
    piece("trinket", "compass-pin", 18);
    piece("trinket", "comet-ribbon", 45);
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

  static boolean site(String site) {
    return "north".equals(site) || "front".equals(site) || "stream".equals(site);
  }

  private static List<Fish> table(String site) {
    return "north".equals(site) ? NORTH : "stream".equals(site) ? STREAM : FRONT;
  }

  private static final Set<String> DAY =
      Set.of("wrasse", "amberjack", "clownfish", "butterflyfish", "flyingfish", "blueTang");
  private static final Set<String> NIGHT =
      Set.of("wolffish", "dogfish", "monkfish", "lionfish", "needlefish", "crayfish");
  private static final Set<String> COOL = Set.of("smelt", "cod", "halibut", "herring", "trout");

  static boolean species(String id) {
    return id != null
        && java.util.stream.Stream.of(NORTH, FRONT, STREAM)
            .flatMap(List::stream)
            .anyMatch(fish -> fish.id.equals(id));
  }

  static Fish seasonalCatchAt(String site, double roll, long now) {
    var local = Instant.ofEpochMilli(now).atOffset(ZoneOffset.ofHours(9));
    boolean day = local.getHour() >= 6 && local.getHour() < 19;
    boolean cool = local.getMonthValue() >= 10 || local.getMonthValue() <= 3;
    var available =
        table(site).stream()
            .filter(f -> day ? !NIGHT.contains(f.id) : !DAY.contains(f.id))
            .toList();
    java.util.function.ToDoubleFunction<Fish> weight =
        f -> Math.pow(.9, f.price) * (cool == COOL.contains(f.id) ? 1.2 : 1);
    double ticket = roll * available.stream().mapToDouble(weight).sum();
    for (var fish : available) {
      ticket -= weight.applyAsDouble(fish);
      if (ticket < 0) return fish;
    }
    return available.getLast();
  }

  static Fish catchAt(String site, double roll) {
    List<Fish> table = table(site);
    double total = table.stream().mapToDouble(f -> Math.pow(.9, f.price)).sum();
    double ticket = total * roll;
    for (var fish : table) {
      ticket -= Math.pow(.9, fish.price);
      if (ticket < 0) return fish;
    }
    return table.getLast();
  }

  static long value(Map<String, Integer> basket) {
    return java.util.stream.Stream.of(NORTH, FRONT, STREAM)
        .flatMap(List::stream)
        .mapToLong(f -> (long) basket.getOrDefault(f.id, 0) * f.price)
        .sum();
  }
}
