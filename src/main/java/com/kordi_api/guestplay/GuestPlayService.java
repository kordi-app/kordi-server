package com.kordi_api.guestplay;

import com.kordi_api.adventure.dto.AdventureRecordRequest;
import com.kordi_api.adventure.dto.AdventureResult;
import com.kordi_api.adventure.dto.AdventureRunResponse;
import com.kordi_api.adventure.service.AdventureRecordService;
import com.kordi_api.adventure.service.AdventureRunService;
import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.global.store.ExpiringStore;
import com.kordi_api.global.store.ExpiringStoreFactory;
import com.kordi_api.quiz.QuizRules;
import com.kordi_api.quiz.dto.QuizChordResponse;
import com.kordi_api.quiz.entity.Difficulty;
import com.kordi_api.quiz.service.QuizService;
import com.kordi_api.quiz.session.QuizGrader;
import com.kordi_api.quiz.session.QuizSessionService;
import com.kordi_api.quiz.session.dto.QuizAnswerRequest;
import com.kordi_api.quiz.session.dto.QuizQuestionResult;
import com.kordi_api.quiz.session.dto.QuizResultResponse;
import com.kordi_api.quiz.session.dto.QuizSessionResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * Guest rounds use private, random identifiers. A result is frozen before OAuth and can be attached
 * to only one account.
 */
@Service
public class GuestPlayService {

  static final Duration FINISHED_TTL = Duration.ofMinutes(30);

  public record QuizGrade(
      int totalScore, int correctCount, int totalCount, List<QuizQuestionResult> results) {}

  public record AdventureGrade(int score, int defeated) {}

  private record QuizRound(
      Difficulty difficulty, List<Long> questionIds, List<String> names, long issuedAt) {}

  private record AdventureRound(long issuedAt) {}

  private record FinishedQuiz(
      QuizRound round, List<QuizAnswerRequest> answers, QuizGrader.Graded grade) {
    QuizGrade result() {
      return new QuizGrade(
          grade.totalScore(), grade.correctCount(), round.names().size(), grade.results());
    }
  }

  private record FinishedRun(AdventureRecordRequest request, long durationMs) {
    AdventureGrade result() {
      return new AdventureGrade(request.score(), request.defeated());
    }
  }

  private record Claim(
      long userId, UUID attempt, QuizResultResponse quiz, AdventureResult adventure) {}

  private final Clock clock;
  private final QuizService quizService;
  private final QuizSessionService quizRecords;
  private final AdventureRecordService adventureRecords;
  private final ExpiringStore<QuizRound> quizzes;
  private final ExpiringStore<AdventureRound> adventures;
  private final ExpiringStore<FinishedQuiz> quizResults;
  private final ExpiringStore<FinishedRun> adventureResults;
  private final ExpiringStore<Claim> claims;

  public GuestPlayService(
      ExpiringStoreFactory stores,
      Clock clock,
      QuizService quizService,
      QuizSessionService quizRecords,
      AdventureRecordService adventureRecords) {
    this.clock = clock;
    this.quizService = quizService;
    this.quizRecords = quizRecords;
    this.adventureRecords = adventureRecords;
    this.quizzes = stores.create("guest-quiz", QuizRound.class);
    this.adventures = stores.create("guest-adventure", AdventureRound.class);
    this.quizResults = stores.create("guest-quiz-result", FinishedQuiz.class);
    this.adventureResults = stores.create("guest-adventure-result", FinishedRun.class);
    this.claims = stores.create("guest-record-claim", Claim.class);
  }

  public QuizSessionResponse startQuiz(Difficulty difficulty) {
    List<QuizChordResponse> questions = quizService.getQuizChords(difficulty);
    if (questions.isEmpty()) throw new CoreException(CoreExceptionCode.NOT_FOUND);
    String id = UUID.randomUUID().toString();
    quizzes.put(
        id,
        new QuizRound(
            difficulty,
            questions.stream().map(QuizChordResponse::id).toList(),
            questions.stream().map(QuizChordResponse::name).toList(),
            clock.millis()),
        QuizRules.SESSION_TTL);
    return QuizSessionResponse.of(id, questions);
  }

  public QuizGrade finishQuiz(UUID id, List<QuizAnswerRequest> answers) {
    String key = id.toString();
    var round = quizzes.take(key);
    if (round.isEmpty()) {
      return quizResults
          .get(key)
          .filter(f -> f.answers().equals(answers))
          .map(FinishedQuiz::result)
          .orElseThrow(GuestPlayService::missingRound);
    }
    QuizRound opened = round.get();
    var graded = QuizGrader.grade(opened.names(), answers, clock.millis() - opened.issuedAt());
    var finished = new FinishedQuiz(opened, List.copyOf(answers), graded);
    quizResults.put(key, finished, FINISHED_TTL);
    return finished.result();
  }

  public AdventureRunResponse startAdventure() {
    String id = UUID.randomUUID().toString();
    adventures.put(id, new AdventureRound(clock.millis()), AdventureRunService.MAX_RUN);
    return new AdventureRunResponse(id);
  }

  public AdventureGrade finishAdventure(UUID id, int defeated, int score) {
    String key = id.toString();
    var request = new AdventureRecordRequest(key, defeated, score);
    var round = adventures.take(key);
    if (round.isEmpty()) {
      return adventureResults
          .get(key)
          .filter(f -> f.request().equals(request))
          .map(FinishedRun::result)
          .orElseThrow(GuestPlayService::missingRound);
    }
    long elapsed = clock.millis() - round.get().issuedAt();
    if (elapsed <= 0 || elapsed > AdventureRunService.MAX_RUN.toMillis()) throw missingRound();
    request.validate(elapsed);
    var finished = new FinishedRun(request, elapsed);
    adventureResults.put(key, finished, FINISHED_TTL);
    return finished.result();
  }

  public QuizResultResponse claimQuiz(long userId, UUID id) {
    FinishedQuiz finished =
        quizResults.get(id.toString()).orElseThrow(GuestPlayService::missingRound);
    return claim(
        "quiz:" + id,
        userId,
        Claim::quiz,
        () ->
            quizRecords.recordGraded(
                userId,
                finished.round().difficulty(),
                finished.round().questionIds(),
                finished.grade()),
        saved -> new Claim(userId, null, saved, null));
  }

  public AdventureResult claimAdventure(long userId, UUID id) {
    FinishedRun finished =
        adventureResults.get(id.toString()).orElseThrow(GuestPlayService::missingRound);
    return claim(
        "adventure:" + id,
        userId,
        Claim::adventure,
        () -> adventureRecords.recordRun(userId, finished.request(), finished.durationMs()),
        saved -> new Claim(userId, null, null, saved));
  }

  private <R> R claim(
      String key,
      long userId,
      Function<Claim, R> result,
      Supplier<R> persist,
      Function<R, Claim> completed) {
    var attempt = new Claim(userId, UUID.randomUUID(), null, null);
    Claim current =
        claims
            .compute(key, existing -> existing != null ? existing : attempt, FINISHED_TTL)
            .orElseThrow();
    if (!current.equals(attempt)) {
      if (current.userId() == userId && result.apply(current) != null) return result.apply(current);
      throw new CoreException(CoreExceptionCode.DATA_CONFLICT);
    }
    try {
      R saved = persist.get();
      claims.put(key, completed.apply(saved), FINISHED_TTL);
      return saved;
    } catch (RuntimeException e) {
      claims.remove(key, attempt);
      throw e;
    }
  }

  private static CoreException missingRound() {
    return new CoreException(CoreExceptionCode.INVALID_REQUEST, "no matching guest round");
  }
}
