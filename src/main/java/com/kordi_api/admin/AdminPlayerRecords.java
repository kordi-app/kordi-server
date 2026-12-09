package com.kordi_api.admin;

import com.kordi_api.accompaniment.AccompanimentProgressResponse;
import com.kordi_api.accompaniment.AccompanimentProgressService;
import com.kordi_api.accompaniment.PopReadingController.Outcome;
import com.kordi_api.accompaniment.PopReadingController.Stage;
import com.kordi_api.accompaniment.PopReadingService;
import com.kordi_api.adventure.repository.AdventureRecordRepository;
import com.kordi_api.course.entity.Course;
import com.kordi_api.course.repository.CourseRecordRepository;
import com.kordi_api.quiz.entity.Difficulty;
import com.kordi_api.review.repository.ChordReviewRepository;
import com.kordi_api.score.repository.QuizBestScoreRepository;
import com.kordi_api.score.repository.ScoreRepository;
import com.kordi_api.world.warp.WarpStoneService;
import jakarta.annotation.Nullable;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdminPlayerRecords {
  private final QuizBestScoreRepository quiz;
  private final AdventureRecordRepository adventure;
  private final CourseRecordRepository courses;
  private final AccompanimentProgressService accompaniment;
  private final PopReadingService reading;
  private final ChordReviewRepository reviews;
  private final ScoreRepository scores;
  private final WarpStoneService warp;
  private final Clock clock;

  // Called only from the authorized player detail query, inside its read-only transaction.
  PlayerRecords find(Long id) {
    var quizBest =
        quiz.findAllByUserId(id).stream()
            .map(
                r ->
                    new QuizBest(
                        r.getDifficulty(),
                        r.getTotalScore(),
                        r.getCorrectCount(),
                        r.getTotalCount(),
                        r.getAchievedAt()))
            .sorted(Comparator.comparing(QuizBest::difficulty))
            .toList();
    var adventureBest =
        adventure
            .findByUserId(id)
            .map(
                r ->
                    new AdventureBest(
                        r.getScore(), r.getDefeated(), r.getDurationMs(), r.getAchievedAt()))
            .orElse(null);
    var courseBest =
        courses.findAllByUserId(id).stream()
            .map(r -> new CourseBest(r.getCourse(), r.getTimeMs(), r.getAchievedAt()))
            .sorted(Comparator.comparing(CourseBest::course))
            .toList();
    var practice =
        accompaniment.findAll(id).stream()
            .sorted(
                Comparator.comparing(AccompanimentProgressResponse::lastPracticedAt)
                    .reversed()
                    .thenComparing(AccompanimentProgressResponse::lesson)
                    .thenComparing(AccompanimentProgressResponse::mode))
            .toList();
    var checks =
        reading.list(id).stream()
            .map(
                r -> {
                  var results = r.results();
                  return new ReadingCheck(
                      r.stage(),
                      Instant.ofEpochMilli(r.startedAt()),
                      results != null,
                      results == null
                          ? 0
                          : (int) results.stream().filter(o -> o == Outcome.onTime).count(),
                      results == null ? 0 : results.size());
                })
            .toList();
    var recentQuiz =
        scores.findByUserIdOrderByCreatedAtDesc(id, Limit.of(5)).stream()
            .map(
                r ->
                    new QuizAttempt(
                        r.getDifficulty(),
                        r.getTotalScore(),
                        r.getCorrectCount(),
                        r.getTotalCount(),
                        r.getCreatedAt()))
            .toList();
    var summary = reviews.summarize(id, clock.instant());
    var review =
        new ReviewProgress(summary.getTracked(), summary.getDue(), summary.getLastSeenAt());
    return new PlayerRecords(
        quizBest, adventureBest, courseBest, practice, checks, recentQuiz, review, warp.awake(id));
  }

  public record PlayerRecords(
      List<QuizBest> quiz,
      @Nullable AdventureBest adventure,
      List<CourseBest> courses,
      List<AccompanimentProgressResponse> accompaniment,
      List<ReadingCheck> reading,
      List<QuizAttempt> recentQuiz,
      ReviewProgress review,
      List<String> awakeWarpStones) {}

  public record QuizBest(
      Difficulty difficulty, int score, int correct, int questions, Instant achievedAt) {}

  public record QuizAttempt(
      Difficulty difficulty,
      int score,
      int correct,
      int questions,
      @Nullable Instant attemptedAt) {}

  public record ReviewProgress(long tracked, long due, @Nullable Instant lastSeenAt) {}

  public record AdventureBest(int score, int defeated, long durationMs, Instant achievedAt) {}

  public record CourseBest(Course course, long timeMs, Instant achievedAt) {}

  public record ReadingCheck(
      Stage stage, Instant startedAt, boolean completed, int onTime, int measures) {}
}
