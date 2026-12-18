package com.kordi_api.inventory;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class WeaponInventory {
  private final JdbcTemplate jdbc;
  private final JsonMapper json;

  /**
   * The first insert locks the account's Cadence row until all writes commit. Retrying a grant
   * never increases quantity, adds a second receipt or replaces the user's later selection.
   */
  @Transactional
  public void grantStarter(long userId) {
    jdbc.update(
        """
        INSERT INTO user_items(user_id, item_code, storage_kind, grant_key, quantity, acquired_at)
        VALUES (?, 'cadence', 'INSTANCE', 'starter:cadence', 1, UTC_TIMESTAMP(6))
        ON DUPLICATE KEY UPDATE quantity = quantity
        """,
        userId);
    jdbc.update(
        """
        INSERT INTO inventory_operations(user_id, event_key, reason, note_delta, created_at)
        SELECT user_id, grant_key, 'STARTER', 0, acquired_at
        FROM user_items WHERE user_id = ? AND grant_key = 'starter:cadence'
        ON DUPLICATE KEY UPDATE event_key = event_key
        """,
        userId);
    jdbc.update(
        """
        INSERT INTO item_history(user_id, item_code, event_key, reason, quantity_delta, user_item_id, to_place, created_at)
        SELECT user_id, item_code, grant_key, 'STARTER', 1, id, 'BAG', acquired_at
        FROM user_items WHERE user_id = ? AND grant_key = 'starter:cadence'
        ON DUPLICATE KEY UPDATE event_key = event_key
        """,
        userId);
    jdbc.update(
        """
        INSERT INTO user_equipment(user_id, slot, user_item_id, item_code)
        SELECT user_id, 'WEAPON', id, item_code FROM user_items
        WHERE user_id = ? AND grant_key = 'starter:cadence' AND place='BAG'
        ON DUPLICATE KEY UPDATE slot = slot
        """,
        userId);
  }

  @Transactional
  public List<OwnedWeapon> forCharacter(long userId) {
    var weapons = read(userId, false);
    // Covers accounts created by an older server while the migration was rolling out.
    if (weapons.isEmpty()
        && Boolean.FALSE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM user_items WHERE user_id=? AND grant_key='starter:cadence')",
                Boolean.class,
                userId))) {
      grantStarter(userId);
      // A racing tab may have committed after our REPEATABLE READ snapshot. The upserts
      // then changed nothing, so a second plain SELECT could still see an empty inventory.
      return read(userId, true);
    }
    return weapons;
  }

  private List<OwnedWeapon> read(long userId, boolean latest) {
    return jdbc.query(
        """
        SELECT i.id, i.enhancement, i.revision, COALESCE(i.affixes, JSON_ARRAY()) AS affixes,
               w.item_code, w.weapon_type, w.attack_speed, w.light_action, w.heavy_action,
               w.light_fp, w.heavy_fp, e.id IS NOT NULL AS equipped
        FROM user_items i
        JOIN weapon_definitions w ON w.item_code = i.item_code
        LEFT JOIN user_equipment e ON e.user_id = i.user_id AND e.user_item_id = i.id AND e.slot = 'WEAPON'
        WHERE i.user_id = ? AND i.place='BAG' AND i.storage_kind='INSTANCE'
        ORDER BY i.id
        """
            + (latest ? " FOR SHARE" : ""),
        (row, index) ->
            new OwnedWeapon(
                row.getString("item_code"),
                row.getString("weapon_type"),
                row.getString("attack_speed"),
                row.getString("light_action"),
                row.getString("heavy_action"),
                row.getInt("light_fp"),
                row.getInt("heavy_fp"),
                row.getBoolean("equipped"),
                row.getString("id"),
                row.getInt("enhancement"),
                row.getLong("revision"),
                json.readTree(row.getString("affixes"))),
        userId);
  }
}
