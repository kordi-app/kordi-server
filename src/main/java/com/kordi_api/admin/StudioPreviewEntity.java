package com.kordi_api.admin;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;

/** Schema mapping. The JDBC preview reads can retrieve metadata without loading the model. */
@Entity
@Table(
    name = "studio_preview",
    check = @CheckConstraint(name = "chk_studio_preview_slot", constraint = "id = 1"))
class StudioPreviewEntity {
  @Id private Byte id;

  @Column(nullable = false, columnDefinition = "char(36)")
  private String revision;

  @Column(nullable = false, length = 100)
  private String filename;

  @Lob
  @Column(nullable = false, columnDefinition = "mediumblob")
  private byte[] glb;

  @Column(name = "published_at", nullable = false, columnDefinition = "timestamp(6)")
  private Instant publishedAt;

  protected StudioPreviewEntity() {}
}
