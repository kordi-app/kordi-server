package com.kordi_api.accompaniment;

import com.kordi_api.user.entity.User;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(
    name = "accompaniment_progress",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_accompaniment_progress_user_lesson_mode",
            columnNames = {"user_id", "lesson", "mode"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class AccompanimentProgress {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(
      name = "user_id",
      nullable = false,
      foreignKey = @ForeignKey(name = "fk_accompaniment_progress_user"))
  private User user;

  @Column(nullable = false, length = 8)
  private String lesson;

  @Column(nullable = false, length = 8)
  private String mode;

  @Column(nullable = false)
  private int bestMatched;

  @Column(nullable = false)
  private int bestOnTime;

  @Column(nullable = false)
  private Instant lastPracticedAt;
}
