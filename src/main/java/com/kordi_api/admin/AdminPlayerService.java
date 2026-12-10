package com.kordi_api.admin;

import com.kordi_api.character.dto.AppearanceDto;
import com.kordi_api.character.service.CharacterService;
import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.harbor.HarborService;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.entity.UserRole;
import com.kordi_api.user.repository.UserRepository;
import com.kordi_api.world.GuestWorldVisits;
import jakarta.annotation.Nullable;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminPlayerService {
  private static final int LIMIT = 20;
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private final UserRepository users;
  private final HarborService harbor;
  private final CharacterService characters;
  private final AdminPlayerRecords records;
  private final Clock clock;
  private final GuestWorldVisits guestVisits;

  public Operator session(Long actorId) {
    requireRoot(actorId);
    return new Operator(actorId.toString(), "루트 관리자");
  }

  public Dashboard dashboard(Long actorId) {
    var operator = session(actorId);
    var asOf = clock.instant();
    var today = LocalDate.ofInstant(asOf, SEOUL);
    var todayStart = today.atStartOfDay(SEOUL).toInstant();
    var weekStart = today.minusDays(6).atStartOfDay(SEOUL).toInstant();
    var counts = users.countForAdmin(todayStart, weekStart, asOf);
    var overview =
        new Overview(
            counts.getTotalPlayers(),
            counts.getJoinedToday(),
            counts.getJoinedLastSevenDays(),
            asOf,
            guestVisits.counts(todayStart, weekStart, asOf),
            guestVisits.recent());
    return new Dashboard(operator, overview, page(null, null, PlayerOrder.RECENT));
  }

  public List<GuestWorldVisits.VisitSummary> olderGuestVisits(Long actorId, java.util.UUID before) {
    requireRoot(actorId);
    return guestVisits.older(before);
  }

  public GuestWorldVisits.ActivityPage guestActivity(
      Long actorId, java.util.UUID visit, long after) {
    requireRoot(actorId);
    if (after < 0) throw new CoreException(CoreExceptionCode.INVALID_REQUEST);
    return guestVisits.activity(visit, after);
  }

  public PlayerSearch browse(
      Long actorId, @Nullable String name, @Nullable Long cursor, PlayerOrder order) {
    requireRoot(actorId);
    var term = name == null ? "" : name.strip();
    if (term.length() > 100 || (cursor != null && cursor <= 0)) {
      throw new CoreException(CoreExceptionCode.INVALID_REQUEST);
    }
    if (term.startsWith("#")) {
      long id;
      try {
        if (cursor != null || !term.matches("#[1-9]\\d{0,18}")) throw new NumberFormatException();
        id = Long.parseLong(term.substring(1));
      } catch (NumberFormatException invalidId) {
        throw new CoreException(CoreExceptionCode.INVALID_REQUEST);
      }
      return new PlayerSearch(users.findById(id).map(Player::from).stream().toList(), false);
    }
    return page(term.isEmpty() ? null : term, cursor, order);
  }

  private PlayerSearch page(@Nullable String prefix, @Nullable Long cursor, PlayerOrder order) {
    // Escape LIKE metacharacters so search always means a literal nickname prefix.
    var pattern =
        prefix == null
            ? null
            : prefix.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    var oldest = order == PlayerOrder.OLDEST;
    var sort = Sort.by(oldest ? Sort.Direction.ASC : Sort.Direction.DESC, "id");
    var matches =
        users.findAdminPage(
            pattern,
            oldest ? cursor : null,
            oldest ? null : cursor,
            PageRequest.of(0, LIMIT + 1, sort));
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
        character.appearance(),
        records.find(playerId));
  }

  private void requireRoot(Long actorId) {
    // Spring's admin filter resolves this principal only after verifying the active credential.
    if (actorId == null || actorId != AdminCredentials.ROOT_ID) {
      throw new CoreException(CoreExceptionCode.FORBIDDEN);
    }
  }

  public record Operator(String id, String nickname) {}

  public record Dashboard(Operator operator, Overview overview, PlayerSearch players) {}

  public record Overview(
      long totalPlayers,
      long joinedToday,
      long joinedLastSevenDays,
      Instant asOf,
      GuestWorldVisits.GuestWorldVisitCounts guestWorldVisits,
      List<GuestWorldVisits.VisitSummary> recentGuestVisits) {}

  public enum PlayerOrder {
    RECENT,
    OLDEST
  }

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
      AppearanceDto appearance,
      AdminPlayerRecords.PlayerRecords records) {}
}
