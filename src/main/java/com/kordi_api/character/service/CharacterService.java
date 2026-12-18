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
import com.kordi_api.inventory.GearInventory;
import com.kordi_api.inventory.GearInventory.Layer;
import com.kordi_api.inventory.GearInventory.Snapshot;
import com.kordi_api.inventory.GearInventory.Source;
import com.kordi_api.inventory.WeaponInventory;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.repository.UserRepository;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 회원의 장비는 계정 인벤토리에서 읽는다. 외형과 해금 기록은 구버전 호환용으로 유지한다. */
@Service
@RequiredArgsConstructor
public class CharacterService {

  private final CharacterAppearanceRepository appearanceRepository;
  private final CharacterUnlockRepository unlockRepository;
  private final CourseRecordRepository courseRecordRepository;
  private final UserRepository userRepository;
  private final ApplicationEventPublisher events;
  private final RecordWriter recordWriter;
  private final WeaponInventory inventory;
  private final GearInventory gear;

  /** A read-only snapshot for the world socket and the operations console. */
  public record Profile(AppearanceDto appearance, List<String> unlocked) {}

  @Transactional(readOnly = true)
  public Profile get(Long userId) {
    return profile(userId, false);
  }

  private Profile profile(Long userId, boolean initialize) {
    User user = findUser(userId);
    var appearance =
        appearanceRepository
            .findByUserId(userId)
            .orElseGet(() -> CharacterAppearance.defaultFor(user));
    var bag = loadGear(userId, appearance, initialize);
    var equipped = bag.equipped();
    return new Profile(
        new AppearanceDto(
            appearance.getBody(),
            equipped.get("hat"),
            appearance.getFace(),
            equipped.get("accessory"),
            equipped.get("pet")),
        bag.rewards());
  }

  @Transactional
  public CharacterResponse getMine(Long userId) {
    var profile = profile(userId, true);
    return new CharacterResponse(
        profile.appearance(), profile.unlocked(), inventory.forCharacter(userId));
  }

  /** Only accounts created during a rolling deployment can lack all seven basic pieces. */
  private Snapshot loadGear(Long id, CharacterAppearance appearance, boolean initialize) {
    var bag = gear.read(id, Layer.CHARACTER);
    if (!bag.owned().isEmpty()) return bag;

    var owned = new HashSet<>(CharacterCatalog.BASIC_GEAR);
    for (Course course : courseRecordRepository.findCoursesByUserId(id))
      CharacterCatalog.rewardHatOf(course).ifPresent(owned::add);
    unlockRepository.findItemsByUserId(id).stream()
        .filter(CharacterCatalog::isReward)
        .forEach(owned::add);
    var look = slots(toDto(appearance));
    look.entrySet()
        .removeIf(
            entry ->
                !switch (entry.getKey()) {
                  case "hat" -> CharacterCatalog.HATS.contains(entry.getValue());
                  case "accessory" -> CharacterCatalog.ACCESSORIES.contains(entry.getValue());
                  case "pet" -> CharacterCatalog.PETS.contains(entry.getValue());
                  default -> false;
                });
    owned.addAll(look.values());
    if (initialize) {
      gear.grantBasics(id);
      gear.grant(id, owned.stream().filter(CharacterCatalog::isReward).toList(), Source.MIGRATION);
      gear.restore(id, Layer.CHARACTER, look);
    }
    return new Snapshot(owned, look);
  }

  private static Map<String, String> slots(AppearanceDto dto) {
    var look = new HashMap<String, String>();
    if (dto.hat() != null) look.put("hat", dto.hat());
    if (dto.accessory() != null) look.put("accessory", dto.accessory());
    if (dto.pet() != null) look.put("pet", dto.pet());
    return look;
  }

  private CharacterAppearance forUpdate(User user) {
    return appearanceRepository
        .findForUpdate(user.getId())
        .orElseGet(() -> appearanceRepository.saveAndFlush(CharacterAppearance.defaultFor(user)));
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
    var appearance = forUpdate(user);
    var bag = loadGear(userId, appearance, true);
    var unlocked = bag.rewards();
    validate(request, unlocked);
    gear.change(userId, Layer.CHARACTER, bag.equipped(), slots(request));
    appearance.change(
        request.body(), request.hat(), request.face(), request.accessory(), request.pet());
    events.publishEvent(new AppearanceChanged(userId, toDto(appearance)));
    return new CharacterResponse(toDto(appearance), unlocked, inventory.forCharacter(userId));
  }

  /** 처음 획득한 보상만 저장하고 바로 착용한다. */
  public boolean grantReward(Long userId, String item) {
    if (!CharacterCatalog.isReward(item))
      throw new IllegalArgumentException("unknown reward: " + item);
    return recordWriter.write(
        () -> {
          var user = findUser(userId);
          var appearance = forUpdate(user);
          var bag = loadGear(userId, appearance, true);
          if (bag.owned().contains(item)) return false;
          String slot =
              CharacterCatalog.PETS.contains(item)
                  ? "pet"
                  : CharacterCatalog.REWARD_HATS.containsKey(item) ? "hat" : "accessory";
          gear.grant(userId, Set.of(item), Source.REWARD);
          var look = new HashMap<>(bag.equipped());
          look.put(slot, item);
          gear.change(userId, Layer.CHARACTER, bag.equipped(), look);

          // Keep a rollback-compatible projection, never use it to re-equip an earned reward.
          unlockRepository.saveAndFlush(CharacterUnlock.of(user, item));
          appearance.change(
              appearance.getBody(),
              look.get("hat"),
              appearance.getFace(),
              look.get("accessory"),
              look.get("pet"));
          events.publishEvent(new AppearanceChanged(userId, toDto(appearance)));
          return true;
        });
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
