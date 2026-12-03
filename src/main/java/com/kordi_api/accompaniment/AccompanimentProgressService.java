package com.kordi_api.accompaniment;

import com.kordi_api.accompaniment.AccompanimentProgressRequest.BarResult;
import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class AccompanimentProgressService {

  private static final Map<String, Integer> BAR_COUNTS =
      Map.of("pop", 4, "jazz", 3, "rnb", 4, "pop8", 8, "jazz2", 4);

  private final AccompanimentProgressRepository repository;
  private final Clock clock;

  @Transactional(readOnly = true)
  List<AccompanimentProgressResponse> findAll(Long userId) {
    return repository.findAllByUserId(userId).stream()
        .map(AccompanimentProgressResponse::from)
        .toList();
  }

  @Transactional
  AccompanimentProgressResponse record(Long userId, AccompanimentProgressRequest request) {
    List<BarResult> results = request.results();
    if (BAR_COUNTS.getOrDefault(request.lesson(), 0) != results.size()) {
      throw new CoreException(CoreExceptionCode.INVALID_REQUEST);
    }

    int matched = (int) results.stream().filter(result -> result != BarResult.MISSED).count();
    int onTime = (int) results.stream().filter(result -> result == BarResult.ON_TIME).count();
    repository.record(userId, request.lesson(), request.mode(), matched, onTime, clock.instant());
    return AccompanimentProgressResponse.from(
        repository.findByUserIdAndLessonAndMode(userId, request.lesson(), request.mode()));
  }
}
