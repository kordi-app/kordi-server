package com.kordi_api.world;

import java.util.Map;
import java.util.Optional;

/**
 * Bounds short-lived visual effects to a single cast. No currency, catch or equipment is granted.
 */
final class WorldFishingFx {
  private long lastCast = Long.MIN_VALUE;
  private long activeUntil;
  private long biteAt;
  private long endAt;

  synchronized boolean allow(String phase, int wait, int window, long now) {
    if ("cast".equals(phase)) {
      if (wait < 0
          || wait > 5000
          || window < 100
          || window > 4000
          || (lastCast != Long.MIN_VALUE && now - lastCast < 500)) {
        return false;
      }
      lastCast = now;
      biteAt = now + wait;
      endAt = biteAt + window;
      activeUntil = endAt + 1000;
      return true;
    }
    if (!"stop".equals(phase) && !"reel".equals(phase)) return false;
    if (activeUntil == 0 || now > activeUntil) return false;
    activeUntil = 0;
    return true;
  }

  synchronized Optional<Map<String, Object>> snapshot(String id, long now) {
    if (activeUntil == 0 || endAt - now < 100) return Optional.empty();
    long remaining = Math.max(0, biteAt - now);
    return Optional.of(
        Map.of(
            "t",
            "fishFx",
            "id",
            id,
            "phase",
            "cast",
            "wait",
            remaining,
            "window",
            endAt - now - remaining,
            "resumed",
            true));
  }

  static boolean nearWater(WorldPlayer p) {
    // Broad tolerance around the rounded beach and its two extended piers, using the
    // server-observed move.
    double shore = HarborLocations.shoreDistance(p.x(), p.z());
    return p.y() >= -0.6 && p.y() <= 0.8 && shore >= -5.25 && shore <= 6;
  }
}
