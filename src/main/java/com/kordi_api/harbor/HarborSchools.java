package com.kordi_api.harbor;

import com.kordi_api.world.HallFishingWater;
import com.kordi_api.world.HallFishingWater.Point;
import java.util.Map;

/** Deterministic shadow positions and species, shared with the browser's fishing-water.ts. */
final class HarborSchools {
  private HarborSchools() {}

  static final long COOLDOWN = 48_000;

  record Shadow(int x, int z, Point point, double facing) {
    String key() {
      return x + ":" + z;
    }
  }

  private static int mix(int seed) {
    int mixed = (seed ^ (seed >>> 16)) * 0x7feb352d;
    return mixed ^ (mixed >>> 15);
  }

  private static double offset(int seed, int shift) {
    return (((seed >>> shift) & 255) / 255.0 - .5) * 2.7;
  }

  static Shadow cell(int x, int z) {
    int seed = mix(x * 0x9e3779b1 ^ z * 0x85ebca77);
    if ((seed & 255) < 42) return null;
    return new Shadow(
        x,
        z,
        new Point(x * 4 + 2 + offset(seed, 8), z * 4 + 2 + offset(seed, 16)),
        ((seed >>> 24) & 31) * Math.PI / 16);
  }

  static Shadow find(String site, Point target, boolean bait, Map<String, Long> shy, long now) {
    if (!HallFishingWater.water(site, target)) return null;
    double radius = bait ? 3.35 : 2.55;
    boolean ocean = !"stream".equals(site);
    double search = radius + (ocean ? 1.56 : 0);
    Shadow nearest = null;
    double best = radius;
    for (int x = (int) Math.floor((target.x() - search) / 4);
        x <= Math.floor((target.x() + search) / 4);
        x++) {
      for (int z = (int) Math.floor((target.z() - search) / 4);
          z <= Math.floor((target.z() + search) / 4);
          z++) {
        var s = cell(x, z);
        if (s == null
            || shy.getOrDefault(s.key(), Long.MIN_VALUE) > now
            || !HallFishingWater.water(site, s.point)) continue;
        if (ocean) s = oceanPose(site, s, now);
        double dx = target.x() - s.point.x(), dz = target.z() - s.point.z();
        double reach = Math.hypot(dx, dz);
        double forward = dx * Math.sin(s.facing) + dz * Math.cos(s.facing);
        if (reach <= best
            && (nearest == null || reach < best)
            && (bait || reach <= .56 || forward >= Math.max(.10, reach * .20))) {
          nearest = s;
          best = reach;
        }
      }
    }
    return nearest;
  }

  /** Deterministic counterpart to fishing-water.ts's open-water path. */
  static Shadow oceanPose(String site, Shadow home, long now) {
    return oceanPose(site, home, now, 0);
  }

  static Shadow oceanPose(String site, Shadow home, long now, double minShore) {
    int seed = mix(home.x * 0x632be5ab ^ home.z * 0x9e3779b1);
    double w = Math.floorMod(now, 192_000L) / 192_000.0 * Math.PI * 2;
    double start = ((seed >>> 8) & 255) / 255.0 * Math.PI * 2;
    int du = 8 + (seed & 7), dv = 13 + ((seed >>> 4) & 3), dt = 10 + ((seed >>> 18) & 7);
    double u = w * du + start, v = w * dv + start * 1.7, t = w * dt - start;
    double along = .94 * Math.sin(u) + .28 * Math.sin(v);
    double across = .76 * Math.sin(t) + .20 * Math.cos(v);
    double s = Math.sin(home.facing), c = Math.cos(home.facing);
    double dx = s * along + c * across, dz = c * along - s * across;
    Point point = new Point(home.point.x() + dx, home.point.z() + dz);
    if (!HallFishingWater.water(site, point, minShore)) {
      double lo = 0, hi = 1;
      for (int i = 0; i < 5; i++) {
        double p = (lo + hi) * .5;
        var candidate = new Point(home.point.x() + dx * p, home.point.z() + dz * p);
        if (HallFishingWater.water(site, candidate, minShore)) lo = p;
        else hi = p;
      }
      point = new Point(home.point.x() + dx * lo, home.point.z() + dz * lo);
    }
    double forward = .94 * du * Math.cos(u) + .28 * dv * Math.cos(v);
    double sideways = .76 * dt * Math.cos(t) - .20 * dv * Math.sin(v);
    return new Shadow(
        home.x, home.z, point, Math.atan2(s * forward + c * sideways, c * forward - s * sideways));
  }

  static long schoolTime(long at) {
    return Math.floorDiv(at, 3_600_000L) * 3_600_000L;
  }

  static HarborCatalog.Fish species(String site, int cellX, int cellZ, long school) {
    int salt = "front".equals(site) ? 0x27d4eb2d : "north".equals(site) ? 0x165667b1 : 0x85ebca77;
    int hash =
        mix(
            cellX * 0x632be5ab
                ^ cellZ * 0x9e3779b1
                ^ (int) Math.floorDiv(school, 3_600_000L) * 0x94d049bb
                ^ salt);
    return HarborCatalog.seasonalAt(site, Integer.toUnsignedLong(hash) / 4294967296.0, school);
  }

  static HarborCatalog.Fish species(String site, String key, long school) {
    var coords = key.split(":", 2);
    return species(site, Integer.parseInt(coords[0]), Integer.parseInt(coords[1]), school);
  }

  static HarborCatalog.Fish baitSpecies(String site, Point target, long school) {
    return species(
        site,
        (int) Math.floor(target.x() / 4) + 7919,
        (int) Math.floor(target.z() / 4) + 104729,
        school);
  }
}
