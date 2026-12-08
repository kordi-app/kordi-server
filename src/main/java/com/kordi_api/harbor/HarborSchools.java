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
    Shadow nearest = null;
    double best = radius;
    for (int x = (int) Math.floor((target.x() - radius) / 4);
        x <= Math.floor((target.x() + radius) / 4);
        x++) {
      for (int z = (int) Math.floor((target.z() - radius) / 4);
          z <= Math.floor((target.z() + radius) / 4);
          z++) {
        var s = cell(x, z);
        if (s == null
            || shy.getOrDefault(s.key(), Long.MIN_VALUE) > now
            || !HallFishingWater.water(site, s.point)) continue;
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
