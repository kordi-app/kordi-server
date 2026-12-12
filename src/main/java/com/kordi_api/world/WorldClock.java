package com.kordi_api.world;

/** Mirrors world-clock.ts. Epoch zero is world midnight. */
public final class WorldClock {
  private WorldClock() {}

  public static final long DAY = 21_600_000L;
  private static final String[] FORECAST = {
    "clear", "wind", "rain", "clear", "fog", "clear", "clear", "wind", "clear", "fog", "wind",
    "rain", "clear", "clear", "wind", "clear", "fog", "clear", "wind"
  };

  public static boolean daylight(long at) {
    long hour = Math.floorMod(at, DAY) / 900_000L;
    return hour >= 6 && hour < 19;
  }

  public static String weather(long at) {
    return FORECAST[Math.floorMod(Math.floorDiv(at, 900_000L), FORECAST.length)];
  }

  public static double feedingFactor(String fish, String food, long at) {
    return switch (weather(at)) {
      case "rain" -> fish.equals("trout") ? 1.3 : food.equals("insect") ? 1.15 : 1;
      case "wind" -> food.equals("plankton") ? 1.15 : 1;
      case "fog" -> food.equals("bottom") ? 1.12 : 1;
      default -> 1;
    };
  }
}
