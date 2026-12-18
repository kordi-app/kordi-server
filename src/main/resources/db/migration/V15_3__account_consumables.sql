-- Quantities only. The existing per-account request version stays in the locked
-- harbor ledger, including when all three stacks are empty.
INSERT INTO items (code, kind, sellable) VALUES
    ('health-potion', 'CONSUMABLE', 0),
    ('focus-potion', 'CONSUMABLE', 0),
    ('revival-stone', 'CONSUMABLE', 0);

INSERT INTO user_items (user_id, item_code, quantity, acquired_at)
WITH stock AS (
    SELECT h.user_id, i.code,
           CASE i.code
               WHEN 'health-potion' THEN JSON_VALUE(h.ledger, '$.potions.health' RETURNING SIGNED ERROR ON ERROR)
               WHEN 'focus-potion' THEN JSON_VALUE(h.ledger, '$.potions.focus' RETURNING SIGNED ERROR ON ERROR)
               WHEN 'revival-stone' THEN JSON_VALUE(h.ledger, '$.potions.revival' RETURNING SIGNED ERROR ON ERROR)
           END AS amount
    FROM harbor_ledgers h
    JOIN items i ON i.kind = 'CONSUMABLE'
)
SELECT user_id, code, amount, UTC_TIMESTAMP(6)
FROM stock WHERE amount > 0;

-- Import the opening balance once. Missing legacy fields and zero stock need no row.
INSERT INTO item_history (user_id, item_code, event_key, reason, quantity_delta, created_at)
SELECT b.user_id, b.item_code, CONCAT('migration:stock:', b.item_code),
       'MIGRATION', b.quantity, b.acquired_at
FROM user_items b JOIN items i ON i.code = b.item_code
WHERE i.kind = 'CONSUMABLE';
