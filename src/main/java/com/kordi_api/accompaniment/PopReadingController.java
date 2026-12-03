package com.kordi_api.accompaniment;

import com.kordi_api.global.common.ApiResponse;
import com.kordi_api.global.security.LoginUser;
import jakarta.annotation.Nullable;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/accompaniment/pop-reading")
@RequiredArgsConstructor
public class PopReadingController {
  private final PopReadingService service;

  public enum Stage {
    before,
    practice,
    after,
    followup
  }

  public enum Outcome {
    onTime,
    late,
    tryAgain
  }

  public record PopReadingAttempt(
      Stage stage,
      UUID attemptId,
      long startedAt,
      long reviewAt,
      @Nullable List<Outcome> results) {}

  public record PopReadingCommand(
      @NotNull Stage stage,
      @NotNull UUID attemptId,
      @NotBlank @Size(max = 80) String timeZone,
      @Nullable @Size(max = 8) List<@NotNull Outcome> results) {}

  @GetMapping
  public ApiResponse<List<PopReadingAttempt>> getPopReading(@LoginUser Long userId) {
    return ApiResponse.success(service.list(userId));
  }

  @PutMapping
  public ApiResponse<List<PopReadingAttempt>> updatePopReading(
      @LoginUser Long userId, @Valid @RequestBody PopReadingCommand command) {
    return ApiResponse.success(service.update(userId, command));
  }
}
