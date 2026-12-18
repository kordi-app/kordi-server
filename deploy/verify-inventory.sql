-- MySQL 8.4, immediately after V15.3 and before gameplay resumes.
-- One read-only statement. Each result is a discrepancy to investigate.
WITH starters AS (
    SELECT code FROM JSON_TABLE(
        '["cadence","ribbon","beret","headphones","flower","scarf","bowtie","glasses"]',
        '$[*]' COLUMNS (code VARCHAR(64) PATH '$')
    ) starter
),
-- Read the original sources independently of the new ownership rows.
legacy (user_id, code, quantity, slot) AS (
    -- JSON_VALUE returns binary text. Compare it with the character columns using the DB collation.
    SELECT u.id, s.code COLLATE utf8mb4_unicode_ci, 1,
           IF(s.code = 'cadence', 'WEAPON', NULL) COLLATE utf8mb4_unicode_ci
    FROM users u CROSS JOIN starters s
    UNION ALL
    SELECT user_id, item, 1, NULL FROM character_unlocks
    UNION ALL
    SELECT user_id, CASE course
        WHEN 'CLOUDS' THEN 'crown' WHEN 'NIGHT' THEN 'star-crown'
        WHEN 'RUINS' THEN 'flame-crown' WHEN 'LAGOON' THEN 'tide-crown'
        WHEN 'CLOCKWORK' THEN 'chrono-crown' WHEN 'SYMPHONY' THEN 'maestro-crown'
    END, 1, NULL FROM course_records
    UNION ALL
    SELECT user_id, hat, 1, 'HAT' FROM character_appearances
    UNION ALL
    SELECT user_id, accessory, 1, 'ACCESSORY' FROM character_appearances
    UNION ALL
    SELECT user_id, pet, 1, 'PET' FROM character_appearances
    UNION ALL
    SELECT h.user_id, w.code, 1, NULL
    FROM harbor_ledgers h JOIN JSON_TABLE(h.ledger, '$.wardrobe.owned[*]'
        COLUMNS (code VARCHAR(64) PATH '$')) w ON TRUE
    UNION ALL
    SELECT user_id, JSON_VALUE(ledger, '$.wardrobe.look.garment'), 1, 'GARMENT' FROM harbor_ledgers
    UNION ALL
    SELECT user_id, JSON_VALUE(ledger, '$.wardrobe.look.headwear'), 1, 'HEADWEAR' FROM harbor_ledgers
    UNION ALL
    SELECT user_id, JSON_VALUE(ledger, '$.wardrobe.look.trinket'), 1, 'TRINKET' FROM harbor_ledgers
    UNION ALL
    SELECT user_id, 'health-potion', JSON_VALUE(ledger, '$.potions.health' RETURNING SIGNED ERROR ON ERROR), NULL FROM harbor_ledgers
    UNION ALL
    SELECT user_id, 'focus-potion', JSON_VALUE(ledger, '$.potions.focus' RETURNING SIGNED ERROR ON ERROR), NULL FROM harbor_ledgers
    UNION ALL
    SELECT user_id, 'revival-stone', JSON_VALUE(ledger, '$.potions.revival' RETURNING SIGNED ERROR ON ERROR), NULL FROM harbor_ledgers
),
-- A reward may have been earned, unlocked and equipped. It is still one item.
expected AS (
    SELECT user_id, code, MAX(quantity) AS qty, MAX(slot) AS slot, COUNT(DISTINCT slot) AS slots
    FROM legacy WHERE code IS NOT NULL AND quantity <> 0 GROUP BY user_id, code
),
receipts AS (
    SELECT user_id, item_code AS code, SUM(quantity_delta) AS qty, COUNT(*) AS entries
    FROM item_history GROUP BY user_id, item_code
),
-- Include extra grants and orphan receipts as well as missing grants.
pairs AS (
    SELECT user_id, code FROM expected
    UNION SELECT user_id, item_code FROM user_items
    UNION SELECT user_id, code FROM receipts
),
comparison AS (
    SELECT p.user_id, p.code AS item_code,
           COALESCE(x.qty, 0) AS expected_qty, COALESCE(b.quantity, 0) AS owned_qty,
           COALESCE(r.qty, 0) AS history_qty, x.slot AS expected_slot, e.slot AS equipped_slot,
           CASE
               WHEN i.code IS NULL THEN 'UNKNOWN_CODE'
               WHEN x.slots > 1 OR x.slot <> i.kind THEN 'INVALID_LEGACY_SLOT'
               WHEN x.qty IS NULL THEN 'UNEXPECTED_ITEM'
               WHEN b.id IS NULL THEN 'MISSING_ITEM'
               WHEN x.qty <> b.quantity THEN 'QUANTITY'
               WHEN NOT (x.slot <=> e.slot) THEN 'EQUIPMENT'
               WHEN r.qty IS NULL OR r.qty <> b.quantity OR r.entries <> 1 THEN 'HISTORY'
           END AS issue
    FROM pairs p
    LEFT JOIN items i ON i.code = p.code
    LEFT JOIN expected x ON x.user_id = p.user_id AND x.code = p.code
    LEFT JOIN user_items b ON b.user_id = p.user_id AND b.item_code = p.code
    LEFT JOIN user_equipment e ON e.user_id = p.user_id AND e.user_item_id = b.id
    LEFT JOIN receipts r ON r.user_id = p.user_id AND r.code = p.code
)
SELECT * FROM comparison WHERE issue IS NOT NULL ORDER BY user_id, item_code;
