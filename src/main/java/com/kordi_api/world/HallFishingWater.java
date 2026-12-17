package com.kordi_api.world;

/** Grand Hall fishing geometry, from the client's hall-shore and water modules. */
public final class HallFishingWater {
  private HallFishingWater() {}

  public record Point(double x, double z) {
    public boolean finite() {
      return Double.isFinite(x) && Double.isFinite(z);
    }
  }

  public static double shoreDistance(double x, double z) {
    double qx = Math.abs(x) - 107 + 22;
    double qz = Math.abs(z + 15) - 64 + 22;
    return Math.hypot(Math.max(qx, 0), Math.max(qz, 0)) + Math.min(Math.max(qx, qz), 0) - 22;
  }

  /** Same shelf contour as the client water shader and seaDepth. */
  public static double seaDepth(double x, double z) {
    double shore = shoreDistance(x, z);
    double shelf = Math.clamp((shore - 6) / 8, 0, 1);
    double contour = 2 * Math.sin(.18 * x + .11 * z) + 1.6 * Math.cos(.21 * z - .07 * x);
    return Math.max(0, shore + shelf * contour);
  }

  static boolean deck(double x, double z) {
    for (var pier : WorldContract.RULES.piers().values()) {
      boolean horizontal = pier.x() != pier.approachX();
      double length = horizontal ? pier.x() - pier.approachX() : pier.z() - pier.approachZ();
      double along = Math.signum(length) * (horizontal ? x - pier.x() : z - pier.z());
      if (along < -Math.abs(length) || along > pier.tip() + .01) continue;
      double width = along >= pier.platformStart() - .01 ? pier.platformWidth() : pier.width();
      if (Math.abs(horizontal ? z - pier.z() : x - pier.x()) <= width / 2 + .01) return true;
    }
    return false;
  }

  private record Section(double x, double half) {}

  private static Section sectionAtRow(double z) {
    double x =
        49 + 4.1 * Math.sin(z * .12) + 1.7 * (Math.cos(z * .219) - 1) + 1.6 * Math.sin(z * .065);
    double mouth = Math.max(0, 1 - Math.min(z + 83, 53 - z) / 17);
    double half =
        3
            + .54 * Math.sin(z * .19)
            + .35 * (1 - Math.cos(z * .33))
            + .18 * Math.sin(z * .61)
            + 2.1 * mouth * mouth;
    return new Section(x, half);
  }

  public static double channelX(double z) {
    return section(z).x;
  }

  private static Section section(double z) {
    double lo = Math.floor(z * 2) / 2, weight = (z - lo) * 2;
    var a = sectionAtRow(lo);
    var b = sectionAtRow(lo + .5);
    return new Section(a.x + (b.x - a.x) * weight, a.half + (b.half - a.half) * weight);
  }

  // Only these rocks can intersect the bridge's fishing stretch (|z| <= 19).
  private static final double[][] CREEK_ROCKS = {
    {sectionAtRow(-9).x - .8, -9, .85}, {sectionAtRow(-17.5).x + 1.1, -17.5, .72},
    {sectionAtRow(9.5).x + 1.2, 9.5, .80}, {sectionAtRow(18).x - .7, 18, .70}
  };

  // The two solid cores match engine/hall-reefs.ts. The browser also checks
  // the rendered outline and decorative rocks along its individual aim ray.
  private static final double[][] REEFS = {
    {-21.9, 52.25, 2.7, 1.25, .23}, {15.1, 52.85, 2.45, 1.27, -.46}
  };

  private static boolean onReef(Point point, double margin) {
    for (var reef : REEFS) {
      double dx = point.x() - reef[0], dz = point.z() - reef[1];
      double cos = Math.cos(reef[4]), sin = Math.sin(reef[4]);
      double x = (dx * cos - dz * sin) / (reef[2] + margin),
          z = (dx * sin + dz * cos) / (reef[3] + margin);
      if (x * x + z * z <= 1) return true;
    }
    return false;
  }

  // Paired with summit-water.ts. Keep the pond's school separate from the creek.
  private static boolean spring(Point p) {
    var pond = WorldContract.RULES.spring();
    double dx = (p.x - pond.x()) / pond.swimRx(), dz = (p.z - pond.z()) / pond.swimRz();
    return dx * dx + dz * dz <= 1;
  }

  private static boolean atSpring(WorldPlayer p) {
    return Math.abs(p.y() - 15.25) < .31
        && Math.abs(p.x() + 76.8) <= 3.9
        && p.z() >= -48.32
        && p.z() <= -44.9;
  }

  public static String schoolHabitat(String site, Point p) {
    if ("stream".equals(site)) {
      if (spring(p)) return "spring";
      for (var rock : CREEK_ROCKS)
        if (Math.hypot(p.x - rock[0], p.z - rock[1]) <= rock[2] + 2) return "rocks";
      return null;
    }
    String bed = habitat(site, p);
    return "open".equals(bed) ? null : bed;
  }

  public static String habitat(String site, Point p) {
    if ("stream".equals(site)) return "riffle";
    if (onReef(p, 2)) return "reef";
    return shoreDistance(p.x(), p.z()) < 7.5 ? "sand" : "open";
  }

  public static boolean water(String site, Point p) {
    return water(site, p, 0);
  }

  /** Offshore distance approximates the sea bed depth rendered by the client. */
  public static boolean water(String site, Point p, double minShore) {
    if (p == null || !p.finite()) return false;
    if (!"stream".equals(site))
      return shoreDistance(p.x, p.z) >= Math.max(.55, minShore) && !deck(p.x, p.z) && !onReef(p, 0);
    if (spring(p)) return true;
    if (Math.abs(p.z) < 2.15 || Math.abs(p.z) > 19) return false;
    var bank = section(p.z);
    if (Math.abs(p.x - bank.x) > bank.half - .28) return false;
    for (var rock : CREEK_ROCKS)
      if (Math.hypot(p.x - rock[0], p.z - rock[1]) < rock[2]) return false;
    return true;
  }

  static boolean nearCreek(WorldPlayer p) {
    if (atSpring(p)) return true;
    if (p.y() < -.24 || p.y() > .84 || Math.abs(p.z()) > 14.35) return false;
    var bank = section(p.z());
    double cross = Math.abs(p.x() - bank.x);
    return cross <= bank.half + 3.35 && (Math.abs(p.z()) <= 2.0 || cross >= bank.half - .55);
  }

  static boolean cast(WorldPlayer p, String site, Point target) {
    if (target != null && !target.finite()) return false;
    if (target == null && "stream".equals(site)) return false;
    Point point =
        target == null
            ? new Point(p.x() + 4.6 * Math.sin(p.h()), p.z() + 4.6 * Math.cos(p.h()))
            : target;
    // The wire position is rounded and can be one 10 Hz movement packet behind.
    double reach = Math.hypot(point.x - p.x(), point.z - p.z());
    if (reach < .65 || reach > 9.55) return false;
    if ("stream".equals(site))
      return nearCreek(p) && atSpring(p) == spring(point) && water(site, point);
    if (!nearSea(p, site)) return false;
    double shore = shoreDistance(p.x(), p.z());
    double beyond = shoreDistance(point.x, point.z);
    return beyond >= (target == null ? .12 : .55)
        && beyond >= shore - .22
        && !deck(point.x, point.z)
        && !onReef(point, 0)
        && (deck(p.x(), p.z()) || !deck((p.x() + point.x) / 2, (p.z() + point.z) / 2));
  }

  static boolean nearSea(WorldPlayer p, String site) {
    if (p.y() < -.15 || p.y() > .30 || !(p.z() < -15 ? "north" : "front").equals(site))
      return false;
    double shore = shoreDistance(p.x(), p.z());
    return shore >= -5.15 && (shore <= .1 || deck(p.x(), p.z()));
  }
}
