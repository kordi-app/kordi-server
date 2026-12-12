package com.kordi_api.world;

import com.kordi_api.character.entity.CharacterCatalog;
import com.kordi_api.character.service.CharacterService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** 월드 활동이 완료되면 회원 보상을 지급하거나 코스 기록을 처리한다. */
@Slf4j
@Component
@RequiredArgsConstructor
class WorldProgress {

  private static final long WHALE_MIN_STAY_MS = WorldContract.RULES.whale().minStayMs();

  private final WorldLobby lobby;
  private final CharacterService characters;

  enum WhaleClaim {
    UNAVAILABLE,
    OWNED,
    GRANTED
  }

  record NecklaceClaim(CaveClaim result, boolean fresh) {}

  WhaleClaim claimWhale(String playerId, Long userId, Long connectedAt, long now) {
    if (userId == null
        || connectedAt == null
        || now - connectedAt < WHALE_MIN_STAY_MS
        || !lobby.atWhaleSummit(playerId)) {
      return WhaleClaim.UNAVAILABLE;
    }
    try {
      return characters.grantReward(userId, CharacterCatalog.MOON_WHALE)
          ? WhaleClaim.GRANTED
          : WhaleClaim.OWNED;
    } catch (RuntimeException e) {
      log.warn("[World] pet grant failed: {}", e.getMessage());
      return WhaleClaim.UNAVAILABLE;
    }
  }

  enum BroochClaim {
    GRANTED,
    OWNED,
    TUNE,
    MOVEMENT,
    REGION,
    GUEST,
    ERROR;

    boolean ok() {
      return this == GRANTED || this == OWNED;
    }

    boolean retryable() {
      return this == TUNE || this == ERROR || this == GUEST;
    }
  }

  BroochClaim claimBrooch(String playerId, Long userId) {
    if (userId == null) return BroochClaim.GUEST;
    if (lobby
        .channelOf(playerId)
        .map(WorldLobby.ChannelKey::region)
        .filter(WorldLobby.MUSICBOX_REGION::equals)
        .isEmpty()) return BroochClaim.REGION;
    if (!lobby.journeyClean(playerId)) return BroochClaim.MOVEMENT;
    if (!lobby.finishedMusicBox(playerId)) return BroochClaim.TUNE;
    try {
      return characters.grantReward(userId, CharacterCatalog.MUSICBOX_BROOCH)
          ? BroochClaim.GRANTED
          : BroochClaim.OWNED;
    } catch (RuntimeException e) {
      log.warn("[World] music box brooch grant failed: {}", e.getMessage());
      return BroochClaim.ERROR;
    }
  }

  NecklaceClaim claimNecklace(String playerId, Long userId) {
    if (userId == null) {
      return new NecklaceClaim(CaveClaim.GUEST, false);
    }
    CaveClaim where = lobby.checkAltar(playerId);
    if (where != CaveClaim.OK) {
      return new NecklaceClaim(where, false);
    }
    try {
      boolean fresh = characters.grantReward(userId, CharacterCatalog.GOLD_NECKLACE);
      return new NecklaceClaim(CaveClaim.OK, fresh);
    } catch (RuntimeException e) {
      log.warn("[World] necklace grant failed: {}", e.getMessage());
      return new NecklaceClaim(CaveClaim.ERROR, false);
    }
  }

  Optional<String> finishCourse(Long userId, CourseTimer.Finish finish) {
    if (userId == null) return Optional.empty();
    try {
      return CharacterCatalog.rewardHatOf(finish.course())
          .filter(hat -> characters.grantReward(userId, hat));
    } catch (RuntimeException e) {
      log.warn("[World] course reward failed: {}", e.getMessage());
      return Optional.empty();
    }
  }
}
