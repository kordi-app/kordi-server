package com.kordi_api.guestplay;

import com.kordi_api.adventure.dto.AdventureResult;
import com.kordi_api.adventure.dto.AdventureRunResponse;
import com.kordi_api.global.common.ApiResponse;
import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.global.ratelimit.IpRateLimitKey;
import com.kordi_api.global.ratelimit.TokenBucketRateLimiter;
import com.kordi_api.global.security.LoginUser;
import com.kordi_api.global.store.ExpiringStoreFactory;
import com.kordi_api.quiz.QuizRules;
import com.kordi_api.quiz.session.dto.QuizAnswerRequest;
import com.kordi_api.quiz.session.dto.QuizResultResponse;
import com.kordi_api.quiz.session.dto.QuizSessionResponse;
import com.kordi_api.quiz.session.dto.QuizSessionStartRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/guest-play")
public class GuestPlayController {

  public record QuizFinish(
      @NotNull UUID id,
      @NotNull @Size(max = QuizRules.QUESTIONS_PER_QUIZ)
          List<@NotNull @Valid QuizAnswerRequest> answers) {}

  public record AdventureFinish(@NotNull UUID id, int defeated, int score) {}

  public record ClaimRequest(@NotNull UUID id) {}

  private final GuestPlayService games;
  private final TokenBucketRateLimiter limiter;

  public GuestPlayController(GuestPlayService games, ExpiringStoreFactory stores, Clock clock) {
    this.games = games;
    // Behind the web BFF a source may represent many visitors, so allow a shared burst.
    this.limiter =
        new TokenBucketRateLimiter(stores, clock, "guest-play", 120, Duration.ofMillis(400));
  }

  @PostMapping("/quiz/start")
  public ApiResponse<QuizSessionResponse> startQuiz(
      HttpServletRequest http, @Valid @RequestBody QuizSessionStartRequest request) {
    limit(http);
    return ApiResponse.success(games.startQuiz(request.difficulty()));
  }

  @PostMapping("/quiz/finish")
  public ApiResponse<GuestPlayService.QuizGrade> finishQuiz(
      HttpServletRequest http, @Valid @RequestBody QuizFinish request) {
    limit(http);
    return ApiResponse.success(games.finishQuiz(request.id(), request.answers()));
  }

  @PostMapping("/quiz/claim")
  public ApiResponse<QuizResultResponse> claimQuiz(
      @LoginUser Long userId, @Valid @RequestBody ClaimRequest request) {
    return ApiResponse.success(games.claimQuiz(requireMember(userId), request.id()));
  }

  @PostMapping("/adventure/start")
  public ApiResponse<AdventureRunResponse> startAdventure(HttpServletRequest http) {
    limit(http);
    return ApiResponse.success(games.startAdventure());
  }

  @PostMapping("/adventure/finish")
  public ApiResponse<GuestPlayService.AdventureGrade> finishAdventure(
      HttpServletRequest http, @Valid @RequestBody AdventureFinish request) {
    limit(http);
    return ApiResponse.success(
        games.finishAdventure(request.id(), request.defeated(), request.score()));
  }

  @PostMapping("/adventure/claim")
  public ApiResponse<AdventureResult> claimAdventure(
      @LoginUser Long userId, @Valid @RequestBody ClaimRequest request) {
    return ApiResponse.success(games.claimAdventure(requireMember(userId), request.id()));
  }

  private static long requireMember(Long userId) {
    if (userId == null) throw new CoreException(CoreExceptionCode.LOGIN_REQUIRED);
    return userId;
  }

  private void limit(HttpServletRequest request) {
    if (!limiter.tryAcquire(IpRateLimitKey.from(request.getRemoteAddr()))) {
      throw new CoreException(CoreExceptionCode.TOO_MANY_REQUESTS);
    }
  }
}
