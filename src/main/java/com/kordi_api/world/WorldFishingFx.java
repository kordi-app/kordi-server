package com.kordi_api.world;

import java.util.HashMap;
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
  private HallFishingWater.Point target;

  synchronized boolean allow(String phase, int wait, int window, long now) {
    return allow(phase, wait, window, now, null);
  }

  synchronized boolean allow(
      String phase, int wait, int window, long now, HallFishingWater.Point target) {
    if ("cast".equals(phase)) {
      if (wait < 0
          || wait > 14_000
          || window < 100
          || window > 4000
          || (lastCast != Long.MIN_VALUE && now - lastCast < 500)) {
        return false;
      }
      lastCast = now;
      biteAt = now + wait;
      endAt = biteAt + window;
      activeUntil = endAt + 1000;
      this.target = target;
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
    Map<String, Object> view =
        new HashMap<>(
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
    if (target != null) view.put("target", target);
    return Optional.of(view);
  }

  static boolean nearWater(WorldPlayer p) {
    // Broad tolerance around the rounded beach and its two extended piers, using the
    // server-observed move.
    double shore = HarborLocations.shoreDistance(p.x(), p.z());
    return HallFishingWater.nearCreek(p)
        || p.y() >= -0.6 && p.y() <= 0.8 && shore >= -5.25 && shore <= 6;
  }
}
