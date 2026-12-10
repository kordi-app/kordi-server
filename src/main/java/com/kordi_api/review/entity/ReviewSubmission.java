package com.kordi_api.review.entity;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.review.dto.ReviewResultResponse;
import com.kordi_api.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(
    name = "review_submissions",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_review_submission_user_attempt",
            columnNames = {"user_id", "attempt_id"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReviewSubmission {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(
      name = "user_id",
      nullable = false,
      foreignKey = @ForeignKey(name = "fk_review_submission_user"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  private User user;

  @Column(nullable = false, length = 36)
  private String attemptId;

  // Ordered chord IDs and verdicts. Each of up to 50 outcomes fits in 22 characters.
  @Column(nullable = false, length = 1100)
  private String outcomes;

  @Column(nullable = false)
  private long dueCount;

  public ReviewSubmission(User user, String attemptId, String outcomes, long dueCount) {
    this.user = user;
    this.attemptId = attemptId;
    this.outcomes = outcomes;
    this.dueCount = dueCount;
  }

  public ReviewResultResponse replay(String submitted, int count) {
    if (!outcomes.equals(submitted)) throw new CoreException(CoreExceptionCode.DATA_CONFLICT);
    return new ReviewResultResponse(count, dueCount);
  }
}
