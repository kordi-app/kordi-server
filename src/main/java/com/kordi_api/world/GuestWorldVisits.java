package com.kordi_api.world;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class GuestWorldVisits {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  public void record(UUID id) {
    // Region hops and reconnects retain the first admission time, even across API instances.
    jdbc.update(
        "insert into guest_world_visits (visit_id, entered_at_ms) values (?, ?) on duplicate key update visit_id = visit_id",
        id.toString(),
        clock.millis());
  }

  public GuestWorldVisitCounts counts(Instant today, Instant weekStart, Instant asOf) {
    return jdbc.queryForObject(
        """
        select count(*), count(case when entered_at_ms >= ? then 1 end),
               count(case when entered_at_ms >= ? then 1 end)
        from guest_world_visits where entered_at_ms <= ?
        """,
        (rs, row) -> new GuestWorldVisitCounts(rs.getLong(1), rs.getLong(2), rs.getLong(3)),
        today.toEpochMilli(),
        weekStart.toEpochMilli(),
        asOf.toEpochMilli());
  }

  public record GuestWorldVisitCounts(long total, long today, long lastSevenDays) {}
}
