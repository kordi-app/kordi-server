package com.kordi_api.world;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(
    name = "guest_world_visits",
    indexes = @Index(name = "idx_guest_world_entered", columnList = "entered_at_ms"))
class GuestWorldVisit {
  @Id
  @Column(name = "visit_id", columnDefinition = "char(36)")
  private String visitId;

  @Column(name = "entered_at_ms", nullable = false)
  private long enteredAtMs;

  protected GuestWorldVisit() {}
}
