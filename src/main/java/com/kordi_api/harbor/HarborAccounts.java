package com.kordi_api.harbor;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface HarborAccounts extends JpaRepository<HarborAccount, Long> {
  /** The no-op update serializes two first purchases even before an account row exists. */
  @Modifying
  @Query(
      value =
          "insert into harbor_ledgers(user_id,ledger) values (:owner, :initial) on duplicate key update user_id = user_id",
      nativeQuery = true)
  void createIfMissing(@Param("owner") Long owner, @Param("initial") String initial);

  /** Written in the same transaction as the wallet and life change, under the harbor row lock. */
  @Modifying
  @Query(
      value =
          """
          INSERT INTO inventory_operations (user_id, event_key, reason, note_delta, created_at)
          VALUES (:owner, :eventKey, 'HUNT_DEFEAT', :delta, UTC_TIMESTAMP(6))
          """,
      nativeQuery = true)
  void recordDefeatLoss(
      @Param("owner") Long owner, @Param("eventKey") String eventKey, @Param("delta") long delta);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from HarborAccount a where a.userId = :owner")
  Optional<HarborAccount> forUpdate(@Param("owner") Long owner);
}
