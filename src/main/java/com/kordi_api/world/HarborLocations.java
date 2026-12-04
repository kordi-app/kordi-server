package com.kordi_api.world;

import java.util.Objects;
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
    if (p.y() < -0.15 || p.y() > 0.3 || !Objects.equals(p.z() < -15 ? "north" : "front", site))
      return false;
    double shore = shoreDistance(p.x(), p.z());
    if (shore < -5.15 || (shore > 0.1 && !deck(p.x(), p.z()))) return false;
    double targetX = p.x() + 4.6 * Math.sin(p.h()), targetZ = p.z() + 4.6 * Math.cos(p.h());
    double beyond = shoreDistance(targetX, targetZ);
    return beyond >= 0.12
        && beyond >= shore - 0.22
        && !deck(targetX, targetZ)
        && (deck(p.x(), p.z()) || !deck((p.x() + targetX) / 2, (p.z() + targetZ) / 2));
  }

  /**
   * One instance belongs to one authenticated socket. Concurrent REST checks see each move
   * atomically.
   */
  static final class Presence {
    final long userId;
    private WorldPlayer player;
    private final String region;
    private int courierLeg;
    private MovementBudget courierMovement;

    Presence(long userId, String region) {
      this.userId = userId;
      this.region = region;
    }

    synchronized void observe(WorldPlayer p, long now) {
      player = p;
      if (!region.equals("neon")) return;
      if (courierMovement != null && !courierMovement.step(p.x(), p.y(), p.z(), now)) {
        courierMovement = null;
        courierLeg = 0;
      }
      if (courierMovement == null) {
        if (near(p, -12, 7, 1.9)) {
          courierMovement =
              new MovementBudget(p.x(), p.y(), p.z(), now, MovementBudget.JOURNEY_BURST);
        }
        return;
      }
      switch (courierLeg) {
        case 0 -> {
          if (near(p, -22, -0.35, 1.9)) courierLeg++;
        }
        case 1 -> {
          if (near(p, 16, -10, 1.9)) courierLeg++;
        }
        case 2 -> {
          if (near(p, 23, 8, 1.8)) courierLeg++;
        }
        default -> {}
      }
    }

    synchronized boolean permits(String type, String site) {
      if (player == null) return false;
      return switch (type) {
        case "cast" -> region.equals("hall") && facingSea(player, site);
        case "buyFashion" -> region.equals("hall") && near(player, -10, 16.8, 1.85);
        case "sell" -> region.equals("neon") && near(player, 21, 13.4, 1.8);
        case "upgrade" -> region.equals("neon") && near(player, 27.5, 8.6, 1.8);
        case "dispatchBonus" ->
            region.equals("neon") && courierLeg == 3 && near(player, 23, 8, 1.8);
        default -> false;
      };
    }

    private static boolean near(WorldPlayer p, double x, double z, double reach) {
      return p.y() >= -0.3 && p.y() <= 2.5 && Math.hypot(p.x() - x, p.z() - z) <= reach + 0.55;
    }
  }
}
