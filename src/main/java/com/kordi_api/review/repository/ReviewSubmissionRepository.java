package com.kordi_api.review.repository;

import com.kordi_api.review.entity.ReviewSubmission;
import java.util.Optional;
import org.springframework.data.repository.Repository;

public interface ReviewSubmissionRepository extends Repository<ReviewSubmission, Long> {
  Optional<ReviewSubmission> findByUserIdAndAttemptId(long userId, String attemptId);

  ReviewSubmission save(ReviewSubmission submission);
}
