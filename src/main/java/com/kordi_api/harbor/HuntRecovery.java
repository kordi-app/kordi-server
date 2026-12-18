package com.kordi_api.harbor;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** One account, one life across all hunting fields. No timestamps or HP supplied by the client. */
public record HuntRecovery(long generation, boolean down) {
  static final HuntRecovery INITIAL = new HuntRecovery(0, false);

  public enum Event {
    FALL,
    RETURN
  }

  public record Report(@NotNull @PositiveOrZero Long generation, @NotNull Event event) {}

  HuntRecovery apply(Report report) {
    if (report.generation() != generation) return this;
    // A reload can reach the village before the original keepalive FALL reaches the server.
    // Advance even then, so that delayed FALL cannot kill the hunter a second time.
    return switch (report.event()) {
      case FALL -> down ? this : new HuntRecovery(generation, true);
      case RETURN -> nextLife();
    };
  }

  HuntRecovery useStone(String lifeId) {
    // A client from before defeat persistence has no life ID. It must never clear a pending fall.
    if (lifeId == null && !down) return this;
    if (!down || !Long.toString(generation).equals(lifeId)) {
      throw new CoreException(CoreExceptionCode.DATA_CONFLICT);
    }
    return nextLife();
  }

  private HuntRecovery nextLife() {
    return new HuntRecovery(Math.incrementExact(generation), false);
  }
}
