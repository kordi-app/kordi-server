package com.kordi_api.harbor;

import com.kordi_api.harbor.FishingEncounters.Species;
import com.kordi_api.harbor.HarborSchools.Chase;
import com.kordi_api.harbor.HarborSchools.Shadow;
import com.kordi_api.world.HallFishingWater;
import com.kordi_api.world.HallFishingWater.Point;

/** Same surveyed swim corridor and clocks as swim-route.ts. */
final class SwimRoute {
  static final double SCAN_RADIUS = 25;
  final String site;
  final Species p;
  final Shadow home;
  final boolean creek, rest;
  final double ax, az, channel, mid, half, width, phase;
  final long period;

  static double reach(Species p) {
    if (p.habitat().equals("riffle")) return 6 * p.roam();
    if (p.role().equals("shelter")) return 3.5 * p.roam();
    if (p.role().equals("sand") || p.habitat().equals("sand") && !p.role().equals("school"))
      return 3 * p.roam();
    if (p.habitat().equals("reef")) return 3.8 * p.roam();
    if (p.role().equals("hunter") || p.cm() >= 170) return 11 * p.roam();
    return (p.role().equals("school") ? 8 : 6) * p.roam();
  }

  static double range(Species p, boolean chase) {
    return Math.min(14, reach(p) * 1.22 + (chase ? 1.45 : 0));
  }

  // Depth steers a resident's patrol without changing the species draw.
  private static double depthBias(Species p, double depth) {
    if (p.minShore() >= 5.5) return Math.max(0, 12 - depth);
    double limit = p.habitat().equals("open") ? 16 : p.minShore() >= 3.5 ? 13 : 9;
    return Math.min(0, limit - depth);
  }

  SwimRoute(String site, Shadow home, Species p) {
    this.site = site;
    this.home = home;
    this.p = p;
    int seed = HarborSchools.routeSeed(home);
    creek = p.habitat().equals("riffle");
    rest = p.role().equals("shelter") || p.role().equals("sand");
    double length = reach(p);
    double x = home.point().x(), z = home.point().z();
    double bias = creek ? 0 : depthBias(p, HallFishingWater.seaDepth(x, z));
    double angle = length > 4 ? .32 * Math.sin(home.facing()) : home.facing();
    channel = creek ? HallFishingWater.channelX(z) : 0;
    double hi = 0;
    if (bias != 0) {
      double dx = HallFishingWater.seaDepth(x + 1, z) - HallFishingWater.seaDepth(x - 1, z);
      double dz = HallFishingWater.seaDepth(x, z + 1) - HallFishingWater.seaDepth(x, z - 1);
      double preferred = Math.atan2(bias * dz, bias * dx) + .45 * Math.sin(home.facing());
      hi = extent(1, length, Math.cos(preferred), Math.sin(preferred));
      if (hi >= p.rockRadius()) angle = preferred;
      else bias = 0;
    }
    ax = creek ? 0 : Math.cos(angle);
    az = creek ? 1 : Math.sin(angle);
    if (bias == 0) hi = extent(1, length, ax, az);
    double lo = extent(-1, length, ax, az) * (1 - .8 * Math.min(hi, Math.abs(bias)) / length);
    half = (hi - lo) / 2;
    mid = (hi + lo) / 2;
    width = Math.min(creek ? .54 : 1.9, Math.min(length * .22, .15 + half * .46));
    period = Math.round(1000 * (29 + (seed & 15) + half * (p.role().equals("hunter") ? 3.2 : 4.7)));
    phase = ((seed >>> 8) & 255) / 255.0 * 2 * Math.PI;
  }

  private Point centre(double along) {
    return centre(along, ax, az);
  }

  private Point centre(double along, double axisX, double axisZ) {
    double z = home.point().z() + axisZ * along;
    return new Point(
        home.point().x() + axisX * along + (creek ? HallFishingWater.channelX(z) - channel : 0), z);
  }

  private double extent(int sign, double length, double axisX, double axisZ) {
    double end = 0;
    for (int i = 1; i <= Math.ceil(length * 5); i++) {
      double d = sign * Math.min(length, i / 5.0);
      var c = centre(d, axisX, axisZ);
      if ((creek && Math.hypot(c.x() - home.point().x(), c.z() - home.point().z()) > length + 1e-8)
          || !FishingEncounters.swimmable(site, c, p)) break;
      end = d;
    }
    return end;
  }

  private record Station(Point centre, Point point, double along) {}

  private Station station(long now) {
    double wave = now % 97300 / 97300.0 * 2 * Math.PI + phase;
    double cycle = now % period / (double) period * 2 * Math.PI + phase;
    double a = cycle + .17 * Math.sin(wave) + (rest ? .84 : .23) * Math.sin(cycle);
    double along = mid + half * Math.sin(a);
    var c = centre(along);
    double cross = width * (.77 * Math.cos(a) + .23 * Math.sin(2 * a + wave));
    return new Station(c, new Point(c.x() - az * cross, c.z() + ax * cross), along);
  }

  private Point position(long now, Chase chase) {
    var station = station(now);
    var c = station.centre;
    double x = station.point.x(), z = station.point.z();
    double burst = chase == null ? 0 : chase.burst(now);
    if (burst > 0) {
      var other = chase.other().station(now).point;
      double dx = other.x() - x, dz = other.z() - z, d = Math.hypot(dx, dz);
      double step =
          (chase.fleeing() ? -1 : 1)
              * burst
              * Math.min(1.45, Math.min(d * .52, Math.max(0, 5.6 - d)))
              / Math.max(.01, d);
      x += step * dx;
      z += step * dz;
    }
    double dx = x - c.x(), dz = z - c.z();
    int steps = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) * 5));
    Point prev = c;
    for (int i = 1; i <= steps; i++) {
      Point next = new Point(c.x() + dx * i / steps, c.z() + dz * i / steps);
      if (!FishingEncounters.swimmable(site, next, p)) {
        double lo = (i - 1.0) / steps, hi = i / (double) steps;
        for (int j = 0; j < 6; j++) {
          double t = (lo + hi) * .5;
          var test = new Point(c.x() + dx * t, c.z() + dz * t);
          if (FishingEncounters.swimmable(site, test, p)) {
            lo = t;
            prev = test;
          } else hi = t;
        }
        return FishingEncounters.swimmable(site, prev, p)
            ? prev
            : centre(((int) (station.along * 5)) / 5.0);
      }
      prev = next;
    }
    return prev;
  }

  Shadow pose(long now, Chase chase) {
    var next = position(now + 80, chase);
    var point = position(now, chase);
    return new Shadow(
        home.x(), home.z(), point, Math.atan2(next.x() - point.x(), next.z() - point.z()));
  }
}
