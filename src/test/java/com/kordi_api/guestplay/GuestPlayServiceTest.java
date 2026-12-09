package com.kordi_api.guestplay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.kordi_api.adventure.dto.AdventureRecordRequest;
import com.kordi_api.adventure.dto.AdventureResult;
import com.kordi_api.adventure.service.AdventureRecordService;
import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.store.InMemoryExpiringStoreFactory;
import com.kordi_api.quiz.dto.QuizChordResponse;
import com.kordi_api.quiz.entity.ChordType;
import com.kordi_api.quiz.entity.Difficulty;
import com.kordi_api.quiz.service.QuizService;
import com.kordi_api.quiz.session.QuizGrader;
import com.kordi_api.quiz.session.QuizSessionService;
import com.kordi_api.quiz.session.dto.QuizAnswerRequest;
import com.kordi_api.quiz.session.dto.QuizResultResponse;
import com.kordi_api.support.MutableClock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GuestPlayServiceTest {

  private final MutableClock clock = new MutableClock();
  private final QuizService questions = mock(QuizService.class);
  private final QuizSessionService quizRecords = mock(QuizSessionService.class);
  private final AdventureRecordService adventureRecords = mock(AdventureRecordService.class);
  private final GuestPlayService games =
      new GuestPlayService(
          new InMemoryExpiringStoreFactory(clock), clock, questions, quizRecords, adventureRecords);

  @Test
  void guestQuizIsGradedWithoutWritingUntilOneAccountClaimsIt() {
    when(questions.getQuizChords(Difficulty.EASY))
        .thenReturn(
            List.of(
                new QuizChordResponse(19L, "C", ChordType.MAJOR, "C", "C,E,G", Difficulty.EASY)));
    UUID id = UUID.fromString(games.startQuiz(Difficulty.EASY).sessionId());
    assertThatThrownBy(() -> games.claimQuiz(7, id)).isInstanceOf(CoreException.class);
    clock.set(4_100);
    var answers = List.of(new QuizAnswerRequest(List.of(60, 64, 67), 1_000));
    var grade = games.finishQuiz(id, answers);
    assertThat(grade.correctCount()).isEqualTo(1);
    assertThat(games.finishQuiz(id, answers)).isEqualTo(grade);
    assertThatThrownBy(() -> games.finishQuiz(id, List.of(new QuizAnswerRequest(List.of(), 1_000))))
        .isInstanceOf(CoreException.class);
    verifyNoInteractions(quizRecords);

    when(quizRecords.recordGraded(eq(7L), eq(Difficulty.EASY), eq(List.of(19L)), any()))
        .thenAnswer(
            call -> {
              QuizGrader.Graded record = call.getArgument(3);
              return new QuizResultResponse(
                  record.totalScore(),
                  record.correctCount(),
                  1,
                  record.results(),
                  record.totalScore(),
                  1,
                  true);
            });
    var saved = games.claimQuiz(7, id);
    assertThat(saved.totalScore()).isEqualTo(grade.totalScore());
    assertThat(games.claimQuiz(7, id)).isEqualTo(saved);
    assertThatThrownBy(() -> games.claimQuiz(8, id)).isInstanceOf(CoreException.class);
    verify(quizRecords).recordGraded(eq(7L), eq(Difficulty.EASY), eq(List.of(19L)), any());
    verifyNoMoreInteractions(quizRecords);
  }

  @Test
  void adventureDoesNotCountTimeSpentSigningInAndCanRetryAnInterruptedSave() {
    UUID id = UUID.fromString(games.startAdventure().runId());
    clock.set(8_000);
    assertThat(games.finishAdventure(id, 2, 400).score()).isEqualTo(400);
    verifyNoInteractions(adventureRecords);
    assertThatThrownBy(() -> games.finishAdventure(id, 2, 500)).isInstanceOf(CoreException.class);

    clock.set(60_000);
    var record = new AdventureRecordRequest(id.toString(), 2, 400);
    var saved = new AdventureResult(400, 2, 400, 1, true);
    when(adventureRecords.recordRun(7L, record, 8_000L))
        .thenThrow(new IllegalStateException("temporary storage failure"))
        .thenReturn(saved);
    assertThatThrownBy(() -> games.claimAdventure(7, id)).isInstanceOf(IllegalStateException.class);
    assertThat(games.claimAdventure(7, id)).isEqualTo(saved);
    assertThat(games.claimAdventure(7, id)).isEqualTo(saved);
    assertThatThrownBy(() -> games.claimAdventure(8, id)).isInstanceOf(CoreException.class);
    verify(adventureRecords, times(2)).recordRun(7L, record, 8_000L);
  }

  @Test
  void guestResultsExpireAndUnfinishedRoundsCannotBeSaved() {
    UUID id = UUID.fromString(games.startAdventure().runId());
    assertThatThrownBy(() -> games.claimAdventure(7, id)).isInstanceOf(CoreException.class);
    clock.set(8_000);
    games.finishAdventure(id, 1, 200);
    clock.set(8_001 + GuestPlayService.FINISHED_TTL.toMillis());
    assertThatThrownBy(() -> games.claimAdventure(7, id)).isInstanceOf(CoreException.class);
    verifyNoInteractions(adventureRecords);
  }
}
