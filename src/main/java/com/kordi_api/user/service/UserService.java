package com.kordi_api.user.service;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import com.kordi_api.inventory.GearInventory;
import com.kordi_api.inventory.WeaponInventory;
import com.kordi_api.user.dto.UserResponse;
import com.kordi_api.user.dto.UserSearchResponse;
import com.kordi_api.user.dto.UserUpdateRequest;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

  private final UserRepository userRepository;
  private final WeaponInventory inventory;
  private final GearInventory gear;

  /** The OAuth callback retries outside this transaction, including on a nickname collision. */
  @Transactional
  public User register(User account) {
    User saved = userRepository.saveAndFlush(account);
    gear.grantBasics(saved.getId());
    inventory.grantStarter(saved.getId());
    return saved;
  }

  public UserResponse getUser(Long userId) {
    return UserResponse.from(getUserOrThrow(userId));
  }

  @Transactional
  public UserResponse updateProfile(Long userId, UserUpdateRequest request) {
    User user = getUserOrThrow(userId);

    // the DB compares nicknames case-insensitively: check others only, so "bob" → "Bob" is allowed
    if (userRepository.existsByNicknameAndIdNot(request.nickname(), userId)) {
      throw new CoreException(CoreExceptionCode.NICKNAME_DUPLICATED);
    }

    user.updateNickname(request.nickname());
    try {
      // flush here so a concurrent rename to the same nickname surfaces as 3002, not 1008
      userRepository.flush();
    } catch (DataIntegrityViolationException e) {
      throw new CoreException(CoreExceptionCode.NICKNAME_DUPLICATED);
    }
    return UserResponse.from(user);
  }

  public boolean isNicknameDuplicated(String nickname) {
    return userRepository.existsByNickname(nickname);
  }

  public UserSearchResponse searchByNickname(String nickname) {
    return userRepository
        .findByNickname(nickname)
        .map(UserSearchResponse::from)
        .orElseThrow(() -> new CoreException(CoreExceptionCode.USER_NOT_FOUND));
  }

  private User getUserOrThrow(Long userId) {
    return userRepository
        .findById(userId)
        .orElseThrow(() -> new CoreException(CoreExceptionCode.USER_NOT_FOUND));
  }
}
