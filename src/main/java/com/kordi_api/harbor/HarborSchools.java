package com.kordi_api.harbor;

import com.kordi_api.world.HallFishingWater;
import com.kordi_api.world.HallFishingWater.Point;
import com.kordi_api.world.WorldClock;
import com.kordi_api.world.WorldContract;
import java.util.Map;

/** Deterministic shadow positions and species, shared with the browser's fishing-water.ts. */
final class HarborSchools {
  private HarborSchools() {}

  static final long COOLDOWN = 48_000;

  static long cooldown(String site, Point target) {
    if (!"stream".equals(site) || target == null) return COOLDOWN;
    return "spring".equals(HallFishingWater.schoolHabitat(site, target)) ? COOLDOWN : 36_000;
  }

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
    // The north spring cell keeps its identity, with room to turn before the stone rim.
    double homeZ =
        x == -20 && z == -14
            ? WorldContract.RULES.spring().northHomeZ()
            : z * 4 + 2 + offset(seed, 16);
    return new Shadow(
        x, z, new Point(x * 4 + 2 + offset(seed, 8), homeZ), ((seed >>> 24) & 31) * Math.PI / 16);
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
    return oceanPose(site, home, now, null);
  }

  static int routeSeed(Shadow home) {
    return mix(home.x * 0x632be5ab ^ home.z * 0x9e3779b1);
  }

  record Chase(int phase, boolean fleeing, SwimRoute other) {
    double burst(long now) {
      long t = Math.floorMod(now + phase * 1000L - (fleeing ? 260 : 0), 12000L);
      return t < 3600 ? Math.pow(Math.sin(Math.PI * t / 3600), 2) : 0;
    }
  }

  private static final int[][] NEIGHBORS = {{-1, 0}, {0, -1}, {0, 1}, {1, 0}};

  static Chase chase(String site, Shadow home, FishingEncounters.Species profile, long at) {
    return chase(site, home, profile, at, Map.of());
  }

  static Chase chase(
      String site,
      Shadow home,
      FishingEncounters.Species profile,
      long at,
      Map<String, HarborLedger.Replacement> replacements) {
    boolean fleeing = profile.role().equals("school");
    if (site.equals("stream") || (!fleeing && !profile.role().equals("hunter"))) return null;
    double best = 5.6;
    Chase result = null;
    outer:
    for (int[] step : NEIGHBORS) {
      var other = cell(home.x + step[0], home.z + step[1]);
      if (other == null || !HallFishingWater.water(site, other.point)) continue;
      double x = other.point.x() - home.point.x(),
          z = other.point.z() - home.point.z(),
          d = Math.hypot(x, z);
      if (d >= best) continue;
      int generation = generation(other, at, replacements);
      var p =
          FishingEncounters.CATALOG
              .species()
              .get(species(site, other.x, other.z, at, generation).id());
      if (!p.role().equals(fleeing ? "hunter" : "school")
          || !FishingEncounters.swimmable(site, other.point, p)) continue;
      for (double t = .25; t < 1; t += .25)
        if (!HallFishingWater.water(
            site, new Point(home.point.x() + x * t, home.point.z() + z * t))) continue outer;
      var hunter = fleeing ? other : home;
      result = new Chase(hunter.x * 31 + hunter.z, fleeing, new SwimRoute(site, other, p));
      best = d;
    }
    return result;
  }

  static Shadow oceanPose(String site, Shadow home, long now, FishingEncounters.Species profile) {
    return oceanPose(site, home, now, profile, null);
  }

  static Shadow oceanPose(
      String site, Shadow home, long now, FishingEncounters.Species profile, Chase chase) {
    if (profile != null) return new SwimRoute(site, home, profile).pose(now, chase);

    int seed = mix(home.x * 0x632be5ab ^ home.z * 0x9e3779b1);
    double w = Math.floorMod(now, 192_000L) / 192_000.0 * Math.PI * 2;
    double start = ((seed >>> 8) & 255) / 255.0 * Math.PI * 2;
    int du = 8 + (seed & 7), dv = 13 + ((seed >>> 4) & 3), dt = 10 + ((seed >>> 18) & 7);
    double u = w * du + start, v = w * dv + start * 1.7, t = w * dt - start;
    double along = .94 * Math.sin(u) + .28 * Math.sin(v);
    double across = .76 * Math.sin(t) + .20 * Math.cos(v);
    double s = Math.sin(home.facing), c = Math.cos(home.facing);
    double dx = s * along + c * across, dz = c * along - s * across;
    Point point = home.point;
    for (int step = 1; step <= 4; step++) {
      point = new Point(home.point.x() + dx * step / 4, home.point.z() + dz * step / 4);
      if (FishingEncounters.swimmable(site, point, profile)) continue;
      double lo = (step - 1) / 4.0, hi = step / 4.0;
      for (int i = 0; i < 5; i++) {
        double p = (lo + hi) * .5;
        var candidate = new Point(home.point.x() + dx * p, home.point.z() + dz * p);
        if (FishingEncounters.swimmable(site, candidate, profile)) lo = p;
        else hi = p;
      }
      point = new Point(home.point.x() + dx * lo, home.point.z() + dz * lo);
      break;
    }
    double forward = .94 * du * Math.cos(u) + .28 * dv * Math.cos(v);
    double sideways = .76 * dt * Math.cos(t) - .20 * dv * Math.sin(v);
    return new Shadow(
        home.x, home.z, point, Math.atan2(s * forward + c * sideways, c * forward - s * sideways));
  }

  static long schoolTime(long at) {
    return Math.floorDiv(at, 5000L) * 5000L;
  }

  static long schoolHour(int x, int z, long at) {
    return Math.floorDiv(at + Integer.remainderUnsigned(mix(x * 31 ^ z), 60) * 5000L, 3_600_000L);
  }

  static HarborCatalog.Fish species(String site, int cellX, int cellZ, long school) {
    return species(site, cellX, cellZ, school, 0);
  }

  static long schoolHour(String key, long at) {
    var coords = key.split(":", 2);
    return schoolHour(Integer.parseInt(coords[0]), Integer.parseInt(coords[1]), at);
  }

  static int generation(Shadow home, long at, Map<String, HarborLedger.Replacement> replacements) {
    var entry = replacements.get(home.key());
    return entry != null && entry.hour() == schoolHour(home.x, home.z, at) ? entry.generation() : 0;
  }

  // Mirror fishing-water.ts. The three pond homes and their replacements sample
  // six evenly spaced points on the weighted table, rotated for each pair of generations.
  private static double springRoll(Point home, int hourSeed, int generation) {
    var pond = WorldContract.RULES.spring();
    int slot = home.z() < pond.z() ? 0 : home.x() < pond.x() ? 1 : 2;
    int hash = mix(hourSeed ^ (generation >>> 1) * 0x7f4a7c15);
    double rotation = Integer.toUnsignedLong(hash) / 4294967296.0;
    return (rotation + slot / 3.0 + (generation & 1) * .5) % 1;
  }

  static HarborCatalog.Fish species(
      String site, int cellX, int cellZ, long school, int generation) {
    long hour = schoolHour(cellX, cellZ, school);
    int salt = "front".equals(site) ? 0x27d4eb2d : "north".equals(site) ? 0x165667b1 : 0x85ebca77;
    int hourSeed = (int) hour * 0x94d049bb ^ salt;
    var home = cell(cellX, cellZ);
    String habitat = home == null ? null : HallFishingWater.schoolHabitat(site, home.point);
    long start = hour * 3_600_000L;
    double roll;
    if ("spring".equals(habitat)) {
      roll = springRoll(home.point, hourSeed, generation);
    } else {
      int hash = mix(cellX * 0x632be5ab ^ cellZ * 0x9e3779b1 ^ hourSeed ^ generation * 0x7f4a7c15);
      roll = Integer.toUnsignedLong(hash) / 4294967296.0;
    }
    double shore =
        home == null ? 0 : HallFishingWater.shoreDistance(home.point.x(), home.point.z());
    double depth =
        home != null && shore > 0 && !"stream".equals(site)
            ? HallFishingWater.seaDepth(home.point, shore)
            : 0;
    var resident = HarborCatalog.seasonalAt(site, roll, start, habitat, shore, depth);
    long arrival = school - (1 + Integer.remainderUnsigned(mix(cellX ^ cellZ * 31), 60)) * 5000L;
    if (arrival > start
        && WorldClock.daylight(start) != WorldClock.daylight(arrival)
        && HarborCatalog.timed(resident.id()))
      return HarborCatalog.seasonalAt(site, roll, arrival, habitat, shore, depth);
    return resident;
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
