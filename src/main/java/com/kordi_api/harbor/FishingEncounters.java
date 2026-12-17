package com.kordi_api.harbor;

import com.kordi_api.world.HallFishingWater;
import com.kordi_api.world.HallFishingWater.Point;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;
import tools.jackson.databind.json.JsonMapper;

/** Cast-time simulation. The client replays the saved route, it never chooses an account catch. */
final class FishingEncounters {
  private FishingEncounters() {}

  static final Set<String> FOODS = Set.of("basic", "insect", "bottom", "minnow", "plankton");

  record Species(
      String role,
      int cm,
      int grams,
      double roam,
      int beats,
      int minTaps,
      String motion,
      double minShore,
      double rockRadius,
      int price,
      String habitat,
      int legacyWindow,
      double radius,
      double speed,
      double spook,
      String behavior,
      String food,
      int grade,
      double weight) {}

  record Rule(
      int pauseMin,
      int pauseMax,
      int tapsMin,
      int tapsMax,
      int windowMin,
      int windowMax,
      double steal) {}

  record Catalog(
      int version,
      int splashMs,
      int searchMs,
      Map<String, Species> species,
      Map<String, Rule> behaviors) {}

  record Encounter(
      int version,
      List<String> frightened,
      String food,
      String fish,
      String outcome,
      int notice,
      int arrival,
      Point via,
      int[] taps,
      Boolean baited,
      Integer generation) {
    Encounter {
      // Stored lines created before resident replacement had no generation field.
      if (generation == null) generation = 0;
    }
  }

  static final Catalog CATALOG =
      JsonMapper.builder()
          .build()
          .readValue(
              FishingEncounters.class.getResourceAsStream("/fishing-encounters.json"),
              Catalog.class);

  private record Route(double distance, Point via) {}

  private record Candidate(
      String key,
      String fish,
      Point from,
      double facing,
      Route route,
      int notice,
      int travel,
      int generation) {}

  private static double distance(Point a, Point b) {
    return Math.hypot(a.x() - b.x(), a.z() - b.z());
  }

  private static double bearing(Point from, Point to) {
    return Math.atan2(to.x() - from.x(), to.z() - from.z());
  }

  private static double turn(double angle) {
    return Math.abs(Math.atan2(Math.sin(angle), Math.cos(angle)));
  }

  // Match fishing-encounter.ts. Apply this after selection so a wide turn
  // cannot change the winner or disqualify a reachable fish.
  static int approachMs(int mm, int travel, Point from, double facing, Point target, Point via) {
    if (mm < 600) return travel;
    double first = bearing(from, via == null ? target : via);
    double radians = turn(first - facing) + (via == null ? 0 : turn(bearing(via, target) - first));
    double metres = Math.min(4, mm / 1000.0);
    double steering = Math.sqrt(metres) * (500 + 620 * radians);
    double braking = 900 * (.7 * metres - distance(via == null ? from : via, target));
    return Math.max(travel, (int) Math.round(Math.max(steering, braking)));
  }

  private static final Map<Integer, List<int[]>> ROCK_ROWS = new HashMap<>();

  static {
    var rows =
        JsonMapper.builder()
            .build()
            .readValue(
                FishingEncounters.class.getResourceAsStream("/fishing-rocks.json"), int[][].class);
    for (var row : rows) ROCK_ROWS.computeIfAbsent(row[0], key -> new ArrayList<>()).add(row);
  }

  // Projected rock spans in fifths of a world unit, shared with engine/fishing-rocks.ts.
  static boolean swimmable(String site, Point point, Species profile) {
    if (!HallFishingWater.water(site, point, profile == null ? 0 : profile.minShore)) return false;
    double x = point.x() * 5, z = point.z() * 5, r = (profile == null ? 0 : profile.rockRadius) * 5;
    for (int row = (int) Math.floor(z - r); row <= Math.floor(z + r); row++) {
      var runs = ROCK_ROWS.get(row);
      if (runs == null) continue;
      double dz = Math.max(0, Math.max(row - z, z - row - 1));
      for (var spans : runs) {
        for (int i = 1; i < spans.length; i += 2) {
          double dx = Math.max(0, Math.max(spans[i] - x, x - spans[i + 1]));
          if (dx * dx + dz * dz <= r * r) return false;
        }
      }
    }
    return true;
  }

  private static boolean clear(String site, Point a, Point b, Species profile) {
    int steps = (int) Math.ceil(distance(a, b) / .25);
    for (int i = 1; i <= steps; i++) {
      double t = (double) i / steps;
      if (!swimmable(
          site, new Point(a.x() + (b.x() - a.x()) * t, a.z() + (b.z() - a.z()) * t), profile))
        return false;
    }
    return true;
  }

  private static Route path(String site, Point a, Point b, Species profile) {
    if (clear(site, a, b, profile)) return new Route(distance(a, b), null);
    for (double bend : new double[] {.3, -.3}) {
      var via =
          new Point(
              (a.x() + b.x()) / 2 - (b.z() - a.z()) * bend,
              (a.z() + b.z()) / 2 + (b.x() - a.x()) * bend);
      if (clear(site, a, via, profile) && clear(site, via, b, profile))
        return new Route(distance(a, via) + distance(via, b), via);
    }
    return null;
  }

  private static int sample(int lo, int hi, RandomGenerator rng) {
    return (int) Math.round(lo + (hi - lo) * (rng.nextDouble() + rng.nextDouble()) / 2);
  }

  static HarborLedger.Cast cast(
      String id,
      String site,
      Point target,
      long at,
      String food,
      boolean bait,
      Map<String, Long> shy,
      int streak,
      boolean upgraded,
      RandomGenerator rng) {
    return cast(id, site, target, at, food, bait, shy, Map.of(), streak, upgraded, rng);
  }

  static HarborLedger.Cast cast(
      String id,
      String site,
      Point target,
      long at,
      String food,
      boolean bait,
      Map<String, Long> shy,
      Map<String, HarborLedger.Replacement> replacements,
      int streak,
      boolean upgraded,
      RandomGenerator rng) {
    return scan(
        id, site, target, at, food, bait, shy, replacements, streak, upgraded, rng, at, false);
  }

  static HarborLedger.Cast waiting(
      String id,
      String site,
      Point target,
      long started,
      String food,
      boolean bait,
      long next,
      List<String> frightened) {
    int delay = Math.toIntExact(next - started);
    // Release abandoned lines when the angler leaves the panel and stops checking.
    return new HarborLedger.Cast(
        id,
        site,
        next,
        next + 12000,
        started,
        target,
        null,
        true,
        null,
        null,
        true,
        new Encounter(
            CATALOG.version,
            frightened,
            food,
            null,
            "searching",
            delay,
            delay,
            null,
            new int[0],
            bait,
            0));
  }

  static HarborLedger.Cast search(
      HarborLedger.Cast line,
      long now,
      Map<String, Long> shy,
      Map<String, HarborLedger.Replacement> replacements,
      int streak,
      boolean upgraded,
      RandomGenerator rng) {
    var encounter = line.encounter();
    var result =
        scan(
            line.id(),
            line.site(),
            line.target(),
            now - CATALOG.splashMs,
            encounter.food(),
            Boolean.TRUE.equals(encounter.baited()),
            shy,
            replacements,
            streak,
            upgraded,
            rng,
            line.started(),
            line.bite() != line.started() + CATALOG.splashMs);
    return result.dry()
        ? waiting(
            line.id(),
            line.site(),
            line.target(),
            line.started(),
            encounter.food(),
            Boolean.TRUE.equals(encounter.baited()),
            now + CATALOG.searchMs,
            result.encounter().frightened())
        : result;
  }

  private static HarborLedger.Cast scan(
      String id,
      String site,
      Point target,
      long at,
      String food,
      boolean bait,
      Map<String, Long> shy,
      Map<String, HarborLedger.Replacement> replacements,
      int streak,
      boolean upgraded,
      RandomGenerator rng,
      long started,
      boolean settled) {
    int elapsed = Math.toIntExact(at - started);
    int searchEnd = CATALOG.splashMs + CATALOG.searchMs;
    long school = HarborSchools.schoolTime(at);
    String habitat = HallFishingWater.habitat(site, target);
    var frightened = new ArrayList<String>();
    Candidate best = null;
    double scan = SwimRoute.SCAN_RADIUS;
    for (int x = (int) Math.floor((target.x() - scan) / 4);
        x <= Math.floor((target.x() + scan) / 4);
        x++) {
      for (int z = (int) Math.floor((target.z() - scan) / 4);
          z <= Math.floor((target.z() + scan) / 4);
          z++) {
        var home = HarborSchools.cell(x, z);
        if (home == null
            || distance(home.point(), target) > scan
            || shy.getOrDefault(home.key(), 0L) > at) continue;
        int generation = HarborSchools.generation(home, school, replacements);
        String fish = HarborSchools.species(site, x, z, school, generation).id();
        Species p = CATALOG.species.get(fish);
        if (!swimmable(site, home.point(), p)) continue;

        double affinity =
            food.equals("basic")
                ? 1
                : p.food.equals(food) ? (p.habitat.equals(habitat) ? 1.22 : 1.10) : .45;
        double radius =
            p.radius
                * (bait ? 1.25 : 1)
                * com.kordi_api.world.WorldClock.feedingFactor(fish, p.food, at);
        if (distance(home.point(), target) > radius + SwimRoute.range(p, true)) continue;
        var chase = HarborSchools.chase(site, home, p, school, replacements);
        var patrol = new SwimRoute(site, home, p);
        double threshold = rng.nextDouble();
        boolean startled = rng.nextDouble() < p.spook;
        double speed = p.speed * (.9 + .2 * rng.nextDouble());
        var splash = patrol.pose(at + CATALOG.splashMs, chase);
        if (!settled && startled && distance(splash.point(), target) < .6) {
          frightened.add(home.key());
          continue;
        }
        if (!swimmable(site, target, p)) continue;
        int reaction = (int) Math.round(300 + 600 * p.spook + 450 * rng.nextDouble());
        for (int notice = CATALOG.splashMs + reaction;
            notice <= searchEnd && (best == null || notice <= best.notice);
            notice += 300) {
          var pose = patrol.pose(at + notice - reaction, chase);
          double dx = target.x() - pose.point().x(), dz = target.z() - pose.point().z();
          double reach = Math.hypot(dx, dz);
          boolean front = dx * Math.sin(pose.facing()) + dz * Math.cos(pose.facing()) >= 0;
          double ratio = reach / (front ? radius : radius / 2);
          if (ratio > 1
              || threshold
                  >= Math.min(
                      .99, (.95 - 1.2 * Math.max(0, ratio - .5)) * affinity * (front ? 1 : .5)))
            continue;
          if (path(site, pose.point(), target, p) == null) continue;
          pose = patrol.pose(at + notice, chase);
          if (distance(pose.point(), target) > radius) continue;
          var route = path(site, pose.point(), target, p);
          if (route == null) continue;
          int travel = Math.max(300, (int) Math.round(1000 * route.distance / speed));
          if (travel > 4000) continue;
          if (best == null
              || notice < best.notice
              || travel < best.travel
              || (travel == best.travel && home.key().compareTo(best.key) < 0))
            best =
                new Candidate(
                    home.key(),
                    fish,
                    pose.point(),
                    pose.facing(),
                    route,
                    notice,
                    travel,
                    generation);
          break;
        }
      }
    }
    if (best == null)
      return new HarborLedger.Cast(
          id,
          site,
          at + searchEnd,
          at + searchEnd,
          at,
          target,
          null,
          true,
          null,
          school,
          true,
          new Encounter(
              CATALOG.version,
              frightened,
              food,
              null,
              "empty",
              searchEnd,
              searchEnd,
              null,
              new int[0],
              bait,
              0));
    Species winner = CATALOG.species.get(best.fish);
    Rule rule = CATALOG.behaviors.get(winner.behavior);
    int mm = HarborLedger.specimen(best.fish, best.key, school, best.generation).mm();
    int arrival =
        best.notice + approachMs(mm, best.travel, best.from, best.facing, target, best.route.via);
    int pause = sample(rule.pauseMin, rule.pauseMax, rng);
    long bite = at + arrival + pause;
    boolean stolen = streak < 2 && rng.nextDouble() < rule.steal && !winner.food.equals(food);
    int count =
        Math.min(
            Math.max(1, pause / 220),
            Math.max(
                winner.minTaps, Math.max(stolen ? 1 : 0, sample(rule.tapsMin, rule.tapsMax, rng))));
    int[] taps = new int[count];
    for (int i = 0; i < count; i++)
      taps[i] =
          (int)
              Math.round(
                  pause / 2.0
                      + ((count - 1) / 2.0 - i) * Math.max(220, (double) pause / (count + 1)));
    String outcome = stolen ? "stolen" : "bite";
    var encounter =
        new Encounter(
            CATALOG.version,
            frightened,
            food,
            best.fish,
            outcome,
            elapsed + best.notice,
            elapsed + arrival,
            best.route.via,
            taps,
            bait,
            best.generation);
    long end =
        bite + (stolen ? 0 : sample(rule.windowMin, rule.windowMax, rng) + (upgraded ? 800 : 0));
    return new HarborLedger.Cast(
        id, site, bite, end, started, target, best.from, false, best.key, school, true, encounter);
  }
}
