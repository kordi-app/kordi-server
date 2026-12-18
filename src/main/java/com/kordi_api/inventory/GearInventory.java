package com.kordi_api.inventory;

import com.kordi_api.character.entity.CharacterCatalog;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Account-bound cosmetics. The caller owns the character or harbor transaction and row lock. */
@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class GearInventory {
  private final NamedParameterJdbcTemplate sql;

  public enum Layer {
    CHARACTER("HAT", "ACCESSORY", "PET"),
    TAILOR("GARMENT", "HEADWEAR", "TRINKET");

    final Set<String> kinds;

    Layer(String... kinds) {
      this.kinds = Set.of(kinds);
    }
  }

  public enum Source {
    STARTER,
    MIGRATION,
    REWARD,
    SHOP
  }

  public record Snapshot(Set<String> owned, Map<String, String> equipped) {
    public List<String> rewards() {
      return owned.stream().filter(CharacterCatalog::isReward).sorted().toList();
    }
  }

  public Snapshot read(long userId, Layer layer) {
    Set<String> owned = new LinkedHashSet<>();
    Map<String, String> equipped = new HashMap<>();
    sql.query(
        """
        SELECT b.item_code, e.slot
        FROM user_items b
        JOIN items i ON i.code = b.item_code AND i.kind IN (:kinds)
        LEFT JOIN user_equipment e ON e.user_id = b.user_id AND e.user_item_id = b.id AND e.slot = i.kind
        WHERE b.user_id = :owner AND b.place='BAG' AND b.storage_kind='UNLOCK' ORDER BY b.id
        """,
        Map.of("owner", userId, "kinds", layer.kinds),
        row -> {
          var code = row.getString("item_code");
          owned.add(code);
          var slot = row.getString("slot");
          if (slot != null) equipped.put(slot.toLowerCase(Locale.ROOT), code);
        });
    return new Snapshot(owned, equipped);
  }

  public void grantBasics(long userId) {
    // Two tabs may both observe an empty legacy bag. Serialize initialization before
    // either inserts multiple unlocks and their receipts into the new unique indexes.
    sql.queryForObject(
        "SELECT id FROM users WHERE id=:owner FOR UPDATE", Map.of("owner", userId), Long.class);
    grant(userId, CharacterCatalog.BASIC_GEAR, Source.STARTER);
  }

  /** A permanent unlock has one receipt regardless of retries or overlapping legacy sources. */
  public void grant(long userId, Collection<String> codes, Source source) {
    grant(userId, codes, source, 0);
  }

  public void purchase(long userId, String code, long noteDelta) {
    grant(userId, Set.of(code), Source.SHOP, noteDelta);
  }

  private void grant(long userId, Collection<String> codes, Source source, long noteDelta) {
    if (codes.isEmpty()) return;
    var params =
        Map.of("owner", userId, "codes", codes, "source", source.name(), "notes", noteDelta);
    sql.update(
        """
        INSERT INTO user_items(user_id, item_code, storage_kind, quantity, acquired_at)
        SELECT :owner, code, storage_kind, 1, UTC_TIMESTAMP(6) FROM items
        WHERE code IN (:codes) AND storage_kind='UNLOCK'
        ORDER BY code
        ON DUPLICATE KEY UPDATE quantity = quantity
        """,
        params);
    sql.update(
        """
        INSERT INTO inventory_operations(user_id,event_key,reason,note_delta,created_at)
        SELECT user_id, CONCAT('gear:',item_code), :source, :notes, acquired_at
        FROM user_items WHERE user_id=:owner AND item_code IN (:codes) AND storage_kind='UNLOCK'
        ORDER BY item_code
        ON DUPLICATE KEY UPDATE event_key = event_key
        """,
        params);
    sql.update(
        """
        INSERT INTO item_history(user_id,item_code,event_key,reason,quantity_delta,to_place,created_at)
        SELECT user_id, item_code, CONCAT('gear:',item_code), :source, 1, 'BAG', acquired_at
        FROM user_items WHERE user_id=:owner AND item_code IN (:codes) AND storage_kind='UNLOCK'
        ORDER BY item_code
        ON DUPLICATE KEY UPDATE event_key = event_key
        """,
        params);
  }

  /** A late legacy import must not replace a choice already saved by a racing tab. */
  public void restore(long userId, Layer layer, Map<String, String> look) {
    for (String kind : layer.kinds) {
      var code = look.get(kind.toLowerCase(Locale.ROOT));
      if (code != null) assign(userId, kind, code, true);
    }
  }

  /** Replace only changed slots. A missing or mismatched item rolls back the entire action. */
  public void change(
      long userId, Layer layer, Map<String, String> before, Map<String, String> after) {
    for (var kind : layer.kinds) {
      var slot = kind.toLowerCase(Locale.ROOT);
      var next = after.get(slot);
      if (Objects.equals(before.get(slot), next)) continue;
      sql.update(
          "DELETE FROM user_equipment WHERE user_id=:owner AND slot=:slot",
          Map.of("owner", userId, "slot", kind));
      if (next == null) continue;
      assign(userId, kind, next, false);
    }
  }

  private void assign(long userId, String kind, String next, boolean restore) {
    int inserted =
        sql.update(
            """
          INSERT INTO user_equipment(user_id,slot,user_item_id,item_code)
          SELECT b.user_id,i.kind,b.id,b.item_code FROM user_items b
          JOIN items i ON i.code=b.item_code AND i.kind=:slot
          WHERE b.user_id=:owner AND b.item_code=:code AND b.place='BAG' AND b.storage_kind='UNLOCK'
          """
                + (restore ? " ON DUPLICATE KEY UPDATE slot = slot" : ""),
            Map.of("owner", userId, "slot", kind, "code", next));
    if (!restore && inserted != 1)
      throw new IllegalStateException("Invalid owned item for " + kind);
  }
}
