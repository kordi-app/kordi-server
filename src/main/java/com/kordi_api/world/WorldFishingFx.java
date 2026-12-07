package com.kordi_api.world;

import com.kordi_api.harbor.HarborLedger.Target;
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
  private Target target;

  synchronized boolean allow(String phase, int wait, int window, Target nextTarget, long now) {
    if ("cast".equals(phase)) {
      if (wait < 0
          || wait > 10000
          || window < 100
          || window > 4000
          || (lastCast != Long.MIN_VALUE && now - lastCast < 500)) {
        return false;
      }
      target = nextTarget;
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
    var packet =
        new HashMap<String, Object>(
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
    if (target != null) packet.put("target", target);
    return Optional.of(packet);
  }

  static boolean nearWater(WorldPlayer p) {
    // Broad tolerance around the rounded beach and its two extended piers, using the
    // server-observed move.
    double shore = HarborLocations.shoreDistance(p.x(), p.z());
    return HarborLocations.nearStream(p)
        || (p.y() >= -0.6 && p.y() <= 0.8 && shore >= -5.25 && shore <= 6);
  }
}
