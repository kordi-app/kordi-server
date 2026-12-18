package com.kordi_api.character.entity;

import com.kordi_api.course.entity.Course;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 캐릭터 꾸미기 아이템 목록. 클라이언트 entities/character/model/catalog.ts와 짝.
 *
 * <p>기본 장비와 월드 보상은 계정 소유 목록에서 관리한다. 기존 코스 기록과 해금 내역은 이관 시에만 참조한다.
 */
public final class CharacterCatalog {

  private CharacterCatalog() {}

  public static final String DEFAULT_BODY = "cream";
  public static final String DEFAULT_FACE = "default";

  public static final Set<String> BODIES =
      Set.of("cream", "sky", "pink", "mint", "lemon", "lilac", "cocoa");
  public static final Set<String> HATS =
      Set.of(
          "crown",
          "star-crown",
          "flame-crown",
          "tide-crown",
          "chrono-crown",
          "maestro-crown",
          "ribbon",
          "beret",
          "headphones",
          "flower");
  public static final Set<String> FACES = Set.of("default", "smile", "sparkle", "sleepy");

  /** 우주의 왕관(밤 코스 보상)을 쓰고 들어가야 보이는, 별이 잠든 동굴 제단의 황금 목걸이 */
  public static final String GOLD_NECKLACE = "gold-necklace";

  public static final String MUSICBOX_BROOCH = "musicbox-brooch";

  public static final Set<String> ACCESSORIES =
      Set.of("scarf", "bowtie", "glasses", GOLD_NECKLACE, MUSICBOX_BROOCH);

  /** 얻어야 쓸 수 있는 액세서리 */
  public static final Set<String> REWARD_ACCESSORIES = Set.of(GOLD_NECKLACE, MUSICBOX_BROOCH);

  /** 별이 잠든 동굴을 밝히는 모자: 밤 코스의 보상인 우주의 왕관 */
  public static final String COSMIC_CROWN = "star-crown";

  /** 고양이만 아는 꿈의 바다에서 고래에게 노래를 돌려주면 따라오는 아기 달고래 */
  public static final String MOON_WHALE = "moon-whale";

  public static final Set<String> PETS = Set.of(MOON_WHALE);

  /** 보상 모자: 이 코스를 완주해야 쓸 수 있다 */
  public static final Map<String, Course> REWARD_HATS =
      Map.of(
          "crown",
          Course.CLOUDS,
          "star-crown",
          Course.NIGHT,
          "flame-crown",
          Course.RUINS,
          "tide-crown",
          Course.LAGOON,
          "chrono-crown",
          Course.CLOCKWORK,
          "maestro-crown",
          Course.SYMPHONY);

  public static boolean isReward(String code) {
    return REWARD_HATS.containsKey(code)
        || REWARD_ACCESSORIES.contains(code)
        || PETS.contains(code);
  }

  public static final Set<String> BASIC_GEAR =
      java.util.stream.Stream.concat(HATS.stream(), ACCESSORIES.stream())
          .filter(code -> !isReward(code))
          .collect(java.util.stream.Collectors.toUnmodifiableSet());

  public static Optional<String> rewardHatOf(Course course) {
    return REWARD_HATS.entrySet().stream()
        .filter(e -> e.getValue() == course)
        .map(Map.Entry::getKey)
        .findFirst();
  }
}
