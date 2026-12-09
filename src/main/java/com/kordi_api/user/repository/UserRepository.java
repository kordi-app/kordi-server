package com.kordi_api.user.repository;

import com.kordi_api.user.entity.OAuthProvider;
import com.kordi_api.user.entity.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

  Optional<User> findByOauthProviderAndOauthId(OAuthProvider oauthProvider, String oauthId);

  boolean existsByNickname(String nickname);

  boolean existsByNicknameAndIdNot(String nickname, Long id);

  Optional<User> findByNickname(String nickname);

  List<User> findByNicknameStartingWithOrderByNicknameAsc(String nickname, Pageable page);
}
