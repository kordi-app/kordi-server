package com.kordi_api.accompaniment;

import java.time.Instant;

public record AccompanimentProgressResponse(
    String lesson, String mode, int bestMatched, int bestOnTime, Instant lastPracticedAt) {

  static AccompanimentProgressResponse from(AccompanimentProgress progress) {
    return new AccompanimentProgressResponse(
        progress.getLesson(),
        progress.getMode(),
        progress.getBestMatched(),
        progress.getBestOnTime(),
        progress.getLastPracticedAt());
  }
}
