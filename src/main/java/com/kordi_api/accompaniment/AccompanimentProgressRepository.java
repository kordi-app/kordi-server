package com.kordi_api.accompaniment;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface AccompanimentProgressRepository extends Repository<AccompanimentProgress, Long> {

  List<AccompanimentProgress> findAllByUserId(Long userId);

  AccompanimentProgress findByUserIdAndLessonAndMode(Long userId, String lesson, String mode);

  /** Concurrent plays in the same mode cannot overwrite a higher result. */
  @Modifying
  @Query(
      value =
          """
          INSERT INTO accompaniment_progress
            (user_id, lesson, mode, best_matched, best_on_time, last_practiced_at)
          VALUES (:userId, :lesson, :mode, :matched, :onTime, :at)
          ON DUPLICATE KEY UPDATE
            best_matched = GREATEST(best_matched, :matched),
            best_on_time = GREATEST(best_on_time, :onTime),
            last_practiced_at = GREATEST(last_practiced_at, :at)
          """,
      nativeQuery = true)
  void record(Long userId, String lesson, String mode, int matched, int onTime, Instant at);
}
