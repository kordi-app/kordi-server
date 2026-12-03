package com.kordi_api.accompaniment;

import com.kordi_api.accompaniment.PopReadingController.Outcome;
import com.kordi_api.accompaniment.PopReadingController.PopReadingAttempt;
import com.kordi_api.accompaniment.PopReadingController.PopReadingCommand;
import com.kordi_api.accompaniment.PopReadingController.Stage;
import com.kordi_api.user.entity.User;
import jakarta.persistence.*;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(
    name = "pop_reading_attempt",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_pop_reading_stage",
            columnNames = {"user_id", "stage"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class PopReadingRecord {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(
      name = "user_id",
      nullable = false,
      foreignKey = @ForeignKey(name = "fk_pop_reading_user"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  private User user;

  @Column(nullable = false, length = 12)
  private String stage;

  @Column(nullable = false, length = 36)
  private String attemptId;

  @Column(nullable = false)
  private long startedAt;

  @Column(nullable = false)
  private long reviewAt;

  @Column(length = 80)
  private String results;

  PopReadingRecord(User user, PopReadingCommand command, long startedAt, long reviewAt) {
    this.user = user;
    this.stage = command.stage().name();
    this.attemptId = command.attemptId().toString();
    this.startedAt = startedAt;
    this.reviewAt = reviewAt;
    if (command.results() != null) finish(command.results(), reviewAt);
  }

  void finish(List<Outcome> outcomes, long reviewAt) {
    results = outcomes.stream().map(Enum::name).collect(Collectors.joining(","));
    this.reviewAt = reviewAt;
  }

  PopReadingAttempt view() {
    List<Outcome> outcomes = null;
    if (results != null)
      outcomes =
          results.isEmpty()
              ? List.of()
              : Arrays.stream(results.split(",")).map(Outcome::valueOf).toList();
    return new PopReadingAttempt(
        Stage.valueOf(stage), UUID.fromString(attemptId), startedAt, reviewAt, outcomes);
  }
}
