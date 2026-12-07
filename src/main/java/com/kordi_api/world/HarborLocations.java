package com.kordi_api.world;

import com.kordi_api.harbor.HarborLedger.Target;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Reads live, ticket-authenticated world presence. Sleeping or closed sockets lose their seat
 * normally.
 */
@Component
public final class HarborLocations {
  private final WorldLobby lobby;

  public HarborLocations(WorldLobby lobby) {
    this.lobby = lobby;
  }

  public boolean permits(Long userId, String type, String site) {
    return userId != null && type != null && lobby.permitsHarbor(userId, type, site);
  }

  public boolean permitsCast(Long userId, String site, Target target) {
    return userId != null && lobby.permitsHarborCast(userId, site, target);
  }

  // Grand Hall rounded coastline: engine/water.ts SEA. The server tolerates rounding to two
  // decimal places and one 10 Hz movement packet when checking the button's reach.
  static double shoreDistance(double x, double z) {
    double qx = Math.abs(x) - 107 + 22;
    double qz = Math.abs(z + 15) - 64 + 22;
    return Math.hypot(Math.max(qx, 0), Math.max(qz, 0)) + Math.min(Math.max(qx, qz), 0) - 22;
  }

  private static boolean deck(double x, double z) {
    return deck(x, z, -2.5, 50.3, 37.5, 1, 8, 18, -5.6)
        || deck(x, z, 16, -79.2, -67.5, -1, 4.6, 9.4, -2.85);
  }

  private static boolean deck(
      double x,
      double z,
      double centerX,
      double centerZ,
      double startZ,
      int out,
      double gangwayWidth,
      double platformWidth,
      double platformStart) {
    double depth = out * (z - centerZ);
    return out * (z - startZ) >= 0
        && depth <= 2.41
        && Math.abs(x - centerX)
            <= (depth >= platformStart - 0.01 ? platformWidth : gangwayWidth) / 2 + 0.01;
  }

  private static boolean facingSea(WorldPlayer p, String site) {
    double targetX = p.x() + 4.6 * Math.sin(p.h()), targetZ = p.z() + 4.6 * Math.cos(p.h());
    return validSeaTarget(p, site, new Target(targetX, targetZ));
  }

  static boolean validSeaTarget(WorldPlayer p, String site, Target target) {
    if (p.y() < -0.15 || p.y() > 0.3 || !Objects.equals(p.z() < -15 ? "north" : "front", site))
      return false;
    double shore = shoreDistance(p.x(), p.z());
    if (shore < -5.15 || (shore > 0.1 && !deck(p.x(), p.z()))) return false;
    double targetX = target.x(), targetZ = target.z();
    double distance = Math.hypot(targetX - p.x(), targetZ - p.z());
    if (!Double.isFinite(distance) || distance < 0.8 || distance > 9.65) return false;
    double beyond = shoreDistance(targetX, targetZ);
    return beyond >= 0.12
        && beyond >= shore - 0.22
        && !deck(targetX, targetZ)
        && (deck(p.x(), p.z()) || !deck((p.x() + targetX) / 2, (p.z() + targetZ) / 2));
  }

  private static double streamCenter(double z) {
    return 49 + 4.1 * Math.sin(z * .12) + 1.7 * (Math.cos(z * .219) - 1) + 1.6 * Math.sin(z * .065);
  }

  private static double streamWidth(double z) {
    return 3 + .54 * Math.sin(z * .19) + .35 * (1 - Math.cos(z * .33)) + .18 * Math.sin(z * .61);
  }

  static boolean nearStream(WorldPlayer p) {
    if (p.y() < -.2 || p.y() > .8 || Math.abs(p.z()) > 14.6) return false;
    double cross = Math.abs(p.x() - streamCenter(p.z())), width = streamWidth(p.z());
    return cross <= width + 3.6 && (Math.abs(p.z()) <= 2.2 || cross >= width - .55);
  }

  static boolean validStreamTarget(WorldPlayer p, Target target) {
    double distance = Math.hypot(target.x() - p.x(), target.z() - p.z());
    if (!nearStream(p) || !Double.isFinite(distance) || distance < .8 || distance > 9.65)
      return false;
    return streamHabitat(target);
  }

  private static boolean streamHabitat(Target target) {
    double z = target.z(), x = target.x();
    if (Math.abs(z) < 2.15 || Math.abs(z) > 19) return false;
    double row = Math.floor(z * 2) / 2, t = (z - row) * 2;
    double center = streamCenter(row) + (streamCenter(row + .5) - streamCenter(row)) * t;
    double width = streamWidth(row) + (streamWidth(row + .5) - streamWidth(row)) * t;
    if (Math.abs(x - center) > width - .28) return false;
    return Math.hypot(x - (streamCenter(-9) - .8), z + 9) >= .85
        && Math.hypot(x - (streamCenter(-17.5) + 1.1), z + 17.5) >= .72
        && Math.hypot(x - (streamCenter(9.5) + 1.2), z - 9.5) >= .8
        && Math.hypot(x - (streamCenter(18) - .7), z - 18) >= .7;
  }

  /** Stable fish territories match the silhouettes drawn by the client. */
  public static Target fishLure(String site, Target target) {
    if (target == null
        || !Double.isFinite(target.x())
        || !Double.isFinite(target.z())
        || Math.abs(target.x()) > 500
        || Math.abs(target.z()) > 500) return null;
    double distance = 2.55;
    Target nearest = null;
    for (int gx = (int) Math.floor((target.x() - 2.55) / 4);
        gx <= Math.floor((target.x() + 2.55) / 4);
        gx++) {
      for (int gz = (int) Math.floor((target.z() - 2.55) / 4);
          gz <= Math.floor((target.z() + 2.55) / 4);
          gz++) {
        int seed = gx * 0x9e3779b1 ^ gz * 0x85ebca77;
        seed = (seed ^ (seed >>> 16)) * 0x7feb352d;
        seed ^= seed >>> 15;
        if ((seed & 255) < 42) continue;
        var school =
            new Target(
                gx * 4 + 2 + ((((seed >>> 8) & 255) / 255.0) - .5) * 2.7,
                gz * 4 + 2 + ((((seed >>> 16) & 255) / 255.0) - .5) * 2.7);
        boolean habitat =
            "stream".equals(site)
                ? streamHabitat(school)
                : shoreDistance(school.x(), school.z()) >= .55 && !deck(school.x(), school.z());
        if (!habitat) continue;
        double dx = target.x() - school.x(), dz = target.z() - school.z();
        double reach = Math.hypot(dx, dz);
        double angle = ((seed >>> 24) & 31) * Math.PI / 16;
        if (reach > distance || (reach > 1.65 && dx * Math.sin(angle) + dz * Math.cos(angle) <= .1))
          continue;
        if (nearest == null || reach < distance) {
          nearest = school;
          distance = reach;
        }
      }
    }
    return nearest;
  }

  static final long COURIER_RESUME_MS = 5 * 60_000L;

  /**
   * The random ID lives alongside the client delivery UI for one mount; it is never proof of
   * account identity.
   */
  static final class CourierSessions {
    private record Key(long user, UUID instance) {}

    private final Map<Key, Courier> routes = new HashMap<>();

    synchronized Courier connect(long user, String token, String seat, String region, long now) {
      UUID instance = parseInstance(token);
      boolean neon = region.equals("neon");
      Courier route;
      if (instance == null) {
        if (!neon) return null;
        route = new Courier(); // Clients without the optional field keep their socket-local route.
      } else {
        Key key = new Key(user, instance);
        route = routes.get(key);
        if (route != null && route.expired(now)) {
          routes.remove(key);
          route = null;
        }
        if (route == null) {
          if (!neon) return null;
          route = new Courier();
          routes.put(key, route);
        }
      }
      route.connect(seat, neon, now);
      return route;
    }

    private static UUID parseInstance(String raw) {
      if (raw == null || raw.length() != 36) return null;
      try {
        return UUID.fromString(raw);
      } catch (IllegalArgumentException invalid) {
        return null;
      }
    }

    synchronized void expire(long now) {
      routes.values().removeIf(route -> route.expired(now));
    }
  }

  /**
   * Only the newest socket of this authenticated world instance can advance or present this route.
   */
  static final class Courier {
    private long newestSeat;
    private String owner;
    private int leg;
    private MovementBudget movement;
    private WorldPlayer previous;
    private long previousAt;
    private long expires;
    private boolean resuming;
    private boolean changedRegion;

    synchronized void connect(String seat, boolean neon, long now) {
      long generation = Long.parseLong(seat, 36);
      if (generation < newestSeat) return;
      newestSeat = generation;
      if (!neon) {
        if (owner != null) expires = now + COURIER_RESUME_MS;
        owner = null;
        changedRegion = true;
        return;
      }
      owner = seat;
      resuming = movement != null;
    }

    synchronized void disconnect(String seat, long now) {
      if (seat.equals(owner)) {
        owner = null;
        expires = now + COURIER_RESUME_MS;
      }
    }

    synchronized boolean expired(long now) {
      return owner == null && now >= expires;
    }

    synchronized boolean finished(String seat) {
      return seat.equals(owner) && !resuming && leg == 3;
    }

    synchronized void observe(String seat, WorldPlayer p, long now) {
      if (!seat.equals(owner)) return;
      if (resuming) {
        // A region hop really returns at the Neon entrance. A network reconnect keeps the avatar
        // where it stood; allow walking during the gap, but never credit a jump across the
        // district.
        boolean atEntrance = changedRegion && near(p, 4.9, 7.4, 2.15);
        double reach = Math.min(8, 0.65 + Math.max(0, now - previousAt) * 0.006);
        if (atEntrance)
          movement = new MovementBudget(p.x(), p.y(), p.z(), now, MovementBudget.JOURNEY_BURST);
        else if (Math.hypot(p.x() - previous.x(), p.z() - previous.z()) > reach) clear();
      }
      resuming = false;
      changedRegion = false;
      previous = p;
      previousAt = now;
      if (movement != null && !movement.step(p.x(), p.y(), p.z(), now)) clear();
      if (movement == null) {
        if (near(p, -12, 7, 1.9))
          movement = new MovementBudget(p.x(), p.y(), p.z(), now, MovementBudget.JOURNEY_BURST);
        return;
      }
      switch (leg) {
        case 0 -> {
          if (near(p, -22, -0.35, 1.9)) leg++;
        }
        case 1 -> {
          if (near(p, 16, -10, 1.9)) leg++;
        }
        case 2 -> {
          if (near(p, 23, 8, 1.8)) leg++;
        }
        default -> {}
      }
    }

    private void clear() {
      leg = 0;
      movement = null;
    }
  }

  private static boolean near(WorldPlayer p, double x, double z, double reach) {
    return p.y() >= -0.3 && p.y() <= 2.5 && Math.hypot(p.x() - x, p.z() - z) <= reach + 0.55;
  }

  static final class Presence {
    final long userId;
    private WorldPlayer player;
    private final String region;
    private final String seat;
    private final Courier courier;

    Presence(long userId, String region, String seat, Courier courier) {
      this.userId = userId;
      this.region = region;
      this.seat = seat;
      this.courier = courier;
    }

    void disconnect(long now) {
      if (courier != null) courier.disconnect(seat, now);
    }

    synchronized void observe(WorldPlayer p, long now) {
      player = p;
      if (courier != null) courier.observe(seat, p, now);
    }

    synchronized boolean permitsCast(String site, Target target) {
      return player != null
          && region.equals("hall")
          && ("stream".equals(site)
              ? validStreamTarget(player, target)
              : validSeaTarget(player, site, target));
    }

    synchronized boolean permits(String type, String site) {
      if (player == null) return false;
      return switch (type) {
        case "startTourney" ->
            region.equals("hall")
                && ("stream".equals(site) ? nearStream(player) : facingSea(player, site));
        case "buyBait" -> region.equals("neon") && near(player, 27.5, 8.6, 1.8);
        case "cast" -> region.equals("hall") && facingSea(player, site);
        case "buyFashion" -> region.equals("hall") && near(player, -10, 16.8, 1.85);
        case "sell" -> region.equals("neon") && near(player, 21, 13.4, 1.8);
        case "upgrade" -> region.equals("neon") && near(player, 27.5, 8.6, 1.8);
        case "dispatchBonus" ->
            region.equals("neon")
                && courier != null
                && courier.finished(seat)
                && near(player, 23, 8, 1.8);
        default -> false;
      };
    }
  }
}
