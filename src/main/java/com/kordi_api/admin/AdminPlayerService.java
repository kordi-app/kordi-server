package com.kordi_api.admin;

import com.kordi_api.character.dto.AppearanceDto;
import com.kordi_api.character.service.CharacterService;
import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.harbor.HarborService;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.entity.UserRole;
import com.kordi_api.user.repository.UserRepository;
import jakarta.annotation.Nullable;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminPlayerService {
  private static final int LIMIT = 20;
  private final UserRepository users;
  private final HarborService harbor;
  private final CharacterService characters;

  public Operator session(Long actorId) {
    requireRoot(actorId);
    return new Operator(actorId.toString(), "루트 관리자");
  }

  public PlayerSearch search(Long actorId, String name) {
    requireRoot(actorId);
    String term = name.strip();
    if (term.isEmpty() || term.length() > 100) {
      throw new CoreException(CoreExceptionCode.INVALID_REQUEST);
    }
    if (term.startsWith("#")) {
      long id;
      try {
        id = Long.parseLong(term.substring(1));
        if (id <= 0) throw new NumberFormatException();
      } catch (NumberFormatException invalidId) {
        throw new CoreException(CoreExceptionCode.INVALID_REQUEST);
      }
      return new PlayerSearch(users.findById(id).map(Player::from).stream().toList(), false);
    }
    var matches =
        users.findByNicknameStartingWithOrderByNicknameAsc(term, PageRequest.of(0, LIMIT + 1));
    return new PlayerSearch(
        matches.stream().limit(LIMIT).map(Player::from).toList(), matches.size() > LIMIT);
  }

  public PlayerDetail detail(Long actorId, Long playerId) {
    requireRoot(actorId);
    var player =
        users
            .findById(playerId)
            .orElseThrow(() -> new CoreException(CoreExceptionCode.USER_NOT_FOUND));
    var ledger = harbor.get(playerId).ledger();
    var character = characters.get(playerId);
    var species = new TreeSet<>(ledger.basket.keySet());
    species.addAll(ledger.discovered.keySet());
    species.addAll(ledger.donated);
    species.addAll(ledger.models);
    var fish =
        species.stream()
            .map(
                id ->
                    new FishStock(
                        id,
                        ledger.basket.getOrDefault(id, 0),
                        ledger.discovered.getOrDefault(id, 0),
                        ledger.donated.contains(id),
                        ledger.models.contains(id)))
            .toList();
    return new PlayerDetail(
        Player.from(player),
        Long.toString(ledger.coins),
        ledger.bait,
        fish,
        ledger.wardrobe.owned.stream().sorted().toList(),
        Map.copyOf(ledger.wardrobe.look),
        character.unlocked(),
        character.appearance());
  }

  private void requireRoot(Long actorId) {
    // Spring's admin filter resolves this principal only after verifying the active credential.
    if (actorId == null || actorId != AdminCredentials.ROOT_ID) {
      throw new CoreException(CoreExceptionCode.FORBIDDEN);
    }
  }

  public record Operator(String id, String nickname) {}

  public record Player(String id, String nickname, UserRole role, @Nullable Instant createdAt) {
    private static Player from(User user) {
      return new Player(
          user.getId().toString(), user.getNickname(), user.getRole(), user.getCreatedAt());
    }
  }

  public record PlayerSearch(List<Player> players, boolean hasMore) {}

  public record FishStock(String id, int held, int caught, boolean donated, boolean model) {}

  public record PlayerDetail(
      Player player,
      String coins,
      int bait,
      List<FishStock> fish,
      List<String> wardrobe,
      Map<String, String> equippedFashion,
      List<String> unlocked,
      AppearanceDto appearance) {}
}
