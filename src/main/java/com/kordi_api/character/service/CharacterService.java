package com.kordi_api.character.service;

import com.kordi_api.character.dto.AppearanceDto;
import com.kordi_api.character.dto.CharacterResponse;
import com.kordi_api.character.entity.CharacterAppearance;
import com.kordi_api.character.entity.CharacterCatalog;
import com.kordi_api.character.entity.CharacterUnlock;
import com.kordi_api.character.repository.CharacterAppearanceRepository;
import com.kordi_api.character.repository.CharacterUnlockRepository;
import com.kordi_api.course.entity.Course;
import com.kordi_api.course.repository.CourseRecordRepository;
import com.kordi_api.global.common.RecordWriter;
import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.repository.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 기존 코스 기록과 character_unlocks 양쪽에서 보상 소유 여부를 판정한다. */
@Service
@RequiredArgsConstructor
public class CharacterService {

  private final CharacterAppearanceRepository appearanceRepository;
  private final CharacterUnlockRepository unlockRepository;
  private final CourseRecordRepository courseRecordRepository;
  private final UserRepository userRepository;
  private final ApplicationEventPublisher events;
  private final RecordWriter recordWriter;

  @Transactional(readOnly = true)
  public CharacterResponse get(Long userId) {
    User user = findUser(userId);
    CharacterAppearance appearance =
        appearanceRepository
            .findByUserId(userId)
            .orElseGet(() -> CharacterAppearance.defaultFor(user));
    return new CharacterResponse(toDto(appearance), unlocked(userId));
  }

  /**
   * Two first saves racing (two tabs) are settled by {@link RecordWriter}: the loser retries as an
   * update.
   */
  public CharacterResponse update(Long userId, AppearanceDto request) {
    return recordWriter.write(() -> applyUpdate(userId, request));
  }

  private CharacterResponse applyUpdate(Long userId, AppearanceDto request) {
    User user = findUser(userId);
    List<String> unlocked = unlocked(userId);
    validate(request, unlocked);
    CharacterAppearance appearance =
        appearanceRepository
            .findForUpdate(userId)
            .orElseGet(() -> appearanceRepository.save(CharacterAppearance.defaultFor(user)));
    appearance.change(
        request.body(), request.hat(), request.face(), request.accessory(), request.pet());
    events.publishEvent(new AppearanceChanged(userId, toDto(appearance)));
    return new CharacterResponse(toDto(appearance), unlocked);
  }

  /** 처음 획득한 보상만 저장하고 바로 착용한다. */
  public boolean grantReward(Long userId, String item) {
    boolean pet = CharacterCatalog.PETS.contains(item);
    Course course = CharacterCatalog.REWARD_HATS.get(item);
    if (course == null && !pet && !CharacterCatalog.REWARD_ACCESSORIES.contains(item)) {
      throw new IllegalArgumentException("unknown reward: " + item);
    }
    return recordWriter.write(
        () -> {
          // 이전 버전에서 획득한 왕관도 다시 씌우지 않는다.
          if (unlockRepository.existsByUserIdAndItem(userId, item)
              || (course != null
                  && courseRecordRepository.findCoursesByUserId(userId).contains(course))) {
            return false;
          }
          User user = findUser(userId);
          unlockRepository.saveAndFlush(CharacterUnlock.of(user, item));
          CharacterAppearance appearance =
              appearanceRepository
                  .findForUpdate(userId)
                  .orElseGet(() -> appearanceRepository.save(CharacterAppearance.defaultFor(user)));
          if (pet) {
            appearance.adopt(item);
          } else if (course != null) {
            appearance.wear(item);
          } else {
            appearance.wearAccessory(item);
          }
          events.publishEvent(new AppearanceChanged(userId, toDto(appearance)));
          return true;
        });
  }

  private List<String> unlocked(Long userId) {
    var finished = Set.copyOf(courseRecordRepository.findCoursesByUserId(userId));
    Stream<String> hats =
        CharacterCatalog.REWARD_HATS.entrySet().stream()
            .filter(e -> finished.contains(e.getValue()))
            .map(Map.Entry::getKey);
    return Stream.concat(hats, unlockRepository.findItemsByUserId(userId).stream())
        .distinct()
        .sorted()
        .toList();
  }

  static void validate(AppearanceDto request, List<String> unlocked) {
    boolean valid =
        CharacterCatalog.BODIES.contains(request.body())
            && CharacterCatalog.FACES.contains(request.face())
            && oneOf(request.hat(), CharacterCatalog.HATS)
            && oneOf(request.accessory(), CharacterCatalog.ACCESSORIES)
            && oneOf(request.pet(), CharacterCatalog.PETS);
    if (!valid) {
      throw new CoreException(CoreExceptionCode.INVALID_REQUEST);
    }
    if (request.hat() != null
        && CharacterCatalog.REWARD_HATS.containsKey(request.hat())
        && !unlocked.contains(request.hat())) {
      throw new CoreException(CoreExceptionCode.FORBIDDEN); // 아직 얻지 못한 보상
    }
    if (request.pet() != null && !unlocked.contains(request.pet())) {
      throw new CoreException(CoreExceptionCode.FORBIDDEN); // 펫은 모두 보상
    }
    if (request.accessory() != null
        && CharacterCatalog.REWARD_ACCESSORIES.contains(request.accessory())
        && !unlocked.contains(request.accessory())) {
      throw new CoreException(CoreExceptionCode.FORBIDDEN); // 아직 찾지 못한 보상 액세서리
    }
  }

  private static boolean oneOf(String value, Set<String> allowed) {
    return value == null || allowed.contains(value);
  }

  private User findUser(Long userId) {
    return userRepository
        .findById(userId)
        .orElseThrow(() -> new CoreException(CoreExceptionCode.USER_NOT_FOUND));
  }

  private static AppearanceDto toDto(CharacterAppearance a) {
    return new AppearanceDto(a.getBody(), a.getHat(), a.getFace(), a.getAccessory(), a.getPet());
  }
}
