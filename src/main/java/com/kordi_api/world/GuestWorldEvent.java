package com.kordi_api.world;

import jakarta.persistence.*;

@Entity
@Table(
    name = "guest_world_events",
    indexes = @Index(name = "idx_guest_event_visit", columnList = "visit_id,id"))
class GuestWorldEvent {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(
      name = "visit_id",
      nullable = false,
      foreignKey = @ForeignKey(name = "fk_guest_event_visit"))
  GuestWorldVisit visit;

  @Column(name = "at_ms", nullable = false)
  long atMs;

  @Column(length = 16, nullable = false)
  String kind;

  @Column(length = 32, nullable = false)
  String region;

  @Column(length = 32, nullable = false)
  String detail;
}
