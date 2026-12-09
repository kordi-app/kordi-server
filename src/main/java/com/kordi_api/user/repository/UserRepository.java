package com.kordi_api.user.repository;

import com.kordi_api.user.entity.OAuthProvider;
import com.kordi_api.user.entity.User;
import jakarta.annotation.Nullable;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Long> {

  Optional<User> findByOauthProviderAndOauthId(OAuthProvider oauthProvider, String oauthId);

  boolean existsByNickname(String nickname);

  boolean existsByNicknameAndIdNot(String nickname, Long id);

  Optional<User> findByNickname(String nickname);

  @Query(
      """
      select u from User u
      where (:nicknamePattern is null or u.nickname like :nicknamePattern escape '!')
        and (:aboveId is null or u.id > :aboveId)
        and (:belowId is null or u.id < :belowId)
      """)
  List<User> findAdminPage(
      @Nullable String nicknamePattern,
      @Nullable Long aboveId,
      @Nullable Long belowId,
      Pageable page);

  @Query(
      """
select count(u) as totalPlayers,
  coalesce(sum(case when u.createdAt >= :today and u.createdAt <= :asOf then 1 else 0 end), 0) as joinedToday,
  coalesce(sum(case when u.createdAt >= :weekStart and u.createdAt <= :asOf then 1 else 0 end), 0) as joinedLastSevenDays
from User u
""")
  AdminPlayerCounts countForAdmin(Instant today, Instant weekStart, Instant asOf);

  interface AdminPlayerCounts {
    long getTotalPlayers();

    long getJoinedToday();

    long getJoinedLastSevenDays();
  }
}
