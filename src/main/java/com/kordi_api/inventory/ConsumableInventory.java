package com.kordi_api.inventory;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Stackable items. The caller holds the account's harbor lock through settlement. */
@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class ConsumableInventory {
  private final NamedParameterJdbcTemplate sql;

  public Map<String, Integer> read(long owner, Collection<String> codes) {
    var stock = new HashMap<String, Integer>();
    sql.query(
        "SELECT item_code, quantity FROM user_items WHERE user_id=:owner AND item_code IN (:codes)",
        Map.of("owner", owner, "codes", codes),
        row -> {
          stock.put(row.getString("item_code"), row.getInt("quantity"));
        });
    return stock;
  }

  /** An empty stack has no ownership row. Its receipts survive depletion and repurchase. */
  public void settle(long owner, String code, int before, int after, String eventKey) {
    if (before < 0 || after < 0 || before == after)
      throw new IllegalArgumentException("Invalid stock change");
    var params =
        Map.of(
            "owner",
            owner,
            "code",
            code,
            "before",
            before,
            "after",
            after,
            "event",
            eventKey,
            "reason",
            after > before ? "SHOP" : "USE",
            "delta",
            after - before);
    String change;
    if (before == 0) {
      change =
          """
          INSERT INTO user_items(user_id, item_code, quantity, acquired_at)
          VALUES (:owner, :code, :after, UTC_TIMESTAMP(6))
          """;
    } else if (after == 0) {
      change =
          """
          DELETE FROM user_items WHERE user_id=:owner AND item_code=:code AND quantity=:before
          """;
    } else {
      change =
          """
          UPDATE user_items SET quantity=:after
          WHERE user_id=:owner AND item_code=:code AND quantity=:before
          """;
    }
    if (sql.update(change, params) != 1) throw new CoreException(CoreExceptionCode.DATA_CONFLICT);
    sql.update(
        """
        INSERT INTO item_history(user_id, item_code, event_key, reason, quantity_delta, created_at)
        VALUES (:owner, :code, :event, :reason, :delta, UTC_TIMESTAMP(6))
        """,
        params);
  }
}
