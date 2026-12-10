package com.kordi_api.world;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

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

  @Transactional
  public void enter(UUID id, String region) {
    // The upsert locks the visit row until the region transition has been recorded.
    record(id);
    var previous =
        jdbc.query(
            "select region from guest_world_events where visit_id=? order by id desc limit 1",
            (rs, i) -> rs.getString(1),
            id.toString());
    if (previous.isEmpty() || !region.equals(previous.getFirst())) event(id, "region", region, "");
  }

  public void event(UUID visit, String kind, String region, String detail) {
    jdbc.update(
        "insert into guest_world_events (visit_id,at_ms,kind,region,detail) values (?,?,?,?,?)",
        visit.toString(),
        clock.millis(),
        kind,
        region,
        detail);
  }

  public List<VisitSummary> recent() {
    return jdbc.query(
        "select visit_id,entered_at_ms from guest_world_visits order by entered_at_ms desc,visit_id desc limit 20",
        (rs, i) -> new VisitSummary(rs.getString(1), Instant.ofEpochMilli(rs.getLong(2))));
  }

  public List<VisitSummary> older(UUID before) {
    return jdbc.query(
        """
      select v.visit_id,v.entered_at_ms from guest_world_visits v
      join guest_world_visits cursor_visit on cursor_visit.visit_id=?
      where v.entered_at_ms < cursor_visit.entered_at_ms or
        (v.entered_at_ms=cursor_visit.entered_at_ms and v.visit_id < cursor_visit.visit_id)
      order by v.entered_at_ms desc,v.visit_id desc limit 20
      """,
        (rs, i) -> new VisitSummary(rs.getString(1), Instant.ofEpochMilli(rs.getLong(2))),
        before.toString());
  }

  public ActivityPage activity(UUID visit, long after) {
    var events =
        jdbc.query(
            "select id,at_ms,kind,region,detail from guest_world_events where visit_id=? and id>? order by id limit 51",
            (rs, i) ->
                new Activity(
                    Long.toString(rs.getLong(1)),
                    Instant.ofEpochMilli(rs.getLong(2)),
                    rs.getString(3),
                    rs.getString(4),
                    rs.getString(5)),
            visit.toString(),
            after);
    return new ActivityPage(events.stream().limit(50).toList(), events.size() > 50);
  }

  public record VisitSummary(String visitId, Instant enteredAt) {}

  public record Activity(String id, Instant at, String kind, String region, String detail) {}

  public record ActivityPage(List<Activity> events, boolean hasMore) {}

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
