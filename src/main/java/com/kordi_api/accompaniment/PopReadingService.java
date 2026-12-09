package com.kordi_api.accompaniment;

import com.kordi_api.accompaniment.PopReadingController.*;
import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.user.entity.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.*;
import java.util.EnumMap;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PopReadingService {
  private final PopReadingRepository repository;
  private final EntityManager entities;
  private final Clock clock;

  @Transactional(readOnly = true)
  public List<PopReadingAttempt> list(long userId) {
    return repository.findAllByUserIdOrderByStartedAtAsc(userId).stream()
        .map(PopReadingRecord::view)
        .toList();
  }

  @Transactional
  List<PopReadingAttempt> update(long userId, PopReadingCommand command) {
    // Two devices may open the very first chart concurrently, before an attempt row exists.
    User learner = entities.find(User.class, userId, LockModeType.PESSIMISTIC_WRITE);
    if (learner == null) throw new CoreException(CoreExceptionCode.USER_NOT_FOUND);
    var records = new EnumMap<Stage, PopReadingRecord>(Stage.class);
    repository
        .findAllByUserIdOrderByStartedAtAsc(userId)
        .forEach(r -> records.put(r.view().stage(), r));
    Stage stage = command.stage();
    var results = command.results();
    if (stage == Stage.practice && (results == null || results.size() != 2))
      throw new CoreException(CoreExceptionCode.INVALID_REQUEST);
    Instant now = clock.instant();
    long reviewAt;
    try {
      ZoneId zone = ZoneId.of(command.timeZone());
      reviewAt =
          now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
    } catch (DateTimeException e) {
      throw new CoreException(CoreExceptionCode.INVALID_REQUEST);
    }
    var existing = records.get(stage);
    if (existing != null) {
      var prior = existing.view();
      if (stage != Stage.practice) {
        if (!prior.attemptId().equals(command.attemptId())) throw conflict();
        if (results != null && !results.equals(prior.results())) {
          if (prior.results() != null) throw conflict();
          existing.finish(results, reviewAt);
        }
      }
    } else {
      if (stage != Stage.practice && results != null) throw conflict();
      Stage required =
          switch (stage) {
            case before -> null;
            case practice -> Stage.before;
            case after -> Stage.practice;
            case followup -> Stage.after;
          };
      if (required != null) {
        var previous = records.get(required);
        if (previous == null || previous.view().results() == null) throw conflict();
        if (stage == Stage.followup && now.toEpochMilli() < previous.view().reviewAt())
          throw conflict();
      }
      repository.save(new PopReadingRecord(learner, command, now.toEpochMilli(), reviewAt));
    }
    return list(userId);
  }

  private static CoreException conflict() {
    return new CoreException(CoreExceptionCode.DATA_CONFLICT);
  }
}
