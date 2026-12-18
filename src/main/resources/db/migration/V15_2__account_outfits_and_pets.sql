-- Base hat/accessory and tailor headwear/trinket are separate layers. Removing a
-- tailor piece reveals the previous choice. Keep the old records for verification.
INSERT INTO items (code, kind, sellable) VALUES
    ('ribbon', 'HAT', 0), ('beret', 'HAT', 0), ('headphones', 'HAT', 0), ('flower', 'HAT', 0),
    ('scarf', 'ACCESSORY', 0), ('bowtie', 'ACCESSORY', 0), ('glasses', 'ACCESSORY', 0),
    ('crown', 'HAT', 0), ('star-crown', 'HAT', 0), ('flame-crown', 'HAT', 0),
    ('tide-crown', 'HAT', 0), ('chrono-crown', 'HAT', 0), ('maestro-crown', 'HAT', 0),
    ('gold-necklace', 'ACCESSORY', 0), ('musicbox-brooch', 'ACCESSORY', 0),
    ('moon-whale', 'PET', 0),
    ('tide-sailor', 'GARMENT', 0), ('apricot-frock', 'GARMENT', 0),
    ('kelp-haori', 'GARMENT', 0), ('rain-slicker', 'GARMENT', 0),
    ('velvet-maestro', 'GARMENT', 0), ('cloud-cape', 'GARMENT', 0),
    ('lantern-kimono', 'GARMENT', 0), ('aurora-mantle', 'GARMENT', 0),
    ('shell-bonnet', 'HEADWEAR', 0), ('buoy-cap', 'HEADWEAR', 0),
    ('koi-comb', 'HEADWEAR', 0), ('brass-visor', 'HEADWEAR', 0),
    ('orchid-fascinator', 'HEADWEAR', 0), ('orrery-halo', 'HEADWEAR', 0),
    ('pearl-collar', 'TRINKET', 0), ('courier-satchel', 'TRINKET', 0),
    ('tide-lantern', 'TRINKET', 0), ('moth-wings', 'TRINKET', 0),
    ('compass-pin', 'TRINKET', 0), ('comet-ribbon', 'TRINKET', 0);

-- Resolve a code through the catalogue before importing it. One row per
-- account/code even if the same hat occurs in all three legacy records.
INSERT INTO user_items (user_id, item_code, quantity, acquired_at)
SELECT u.id, i.code, 1, COALESCE(c.achieved_at, r.created_at, UTC_TIMESTAMP(6))
FROM users u
JOIN items i ON i.kind IN ('HAT','ACCESSORY','PET')
LEFT JOIN character_appearances a ON a.user_id = u.id
LEFT JOIN character_unlocks r ON r.user_id = u.id AND r.item = i.code
LEFT JOIN course_records c ON c.user_id = u.id AND c.course = CASE i.code
    WHEN 'crown' THEN 'CLOUDS'
    WHEN 'star-crown' THEN 'NIGHT'
    WHEN 'flame-crown' THEN 'RUINS'
    WHEN 'tide-crown' THEN 'LAGOON'
    WHEN 'chrono-crown' THEN 'CLOCKWORK'
    WHEN 'maestro-crown' THEN 'SYMPHONY'
END
WHERE i.code IN ('ribbon','beret','headphones','flower','scarf','bowtie','glasses')
   OR c.id IS NOT NULL OR r.id IS NOT NULL
   OR i.code = CASE i.kind WHEN 'HAT' THEN a.hat WHEN 'ACCESSORY' THEN a.accessory WHEN 'PET' THEN a.pet END;

-- Include an equipped piece even when a legacy account lost its ownership entry.
-- Restrict each look key to the right kind, never infer ownership from unrelated JSON.
INSERT INTO user_items (user_id, item_code, quantity, acquired_at)
SELECT h.user_id, i.code, 1, UTC_TIMESTAMP(6)
FROM harbor_ledgers h
JOIN items i ON i.kind IN ('GARMENT','HEADWEAR','TRINKET')
WHERE JSON_CONTAINS(h.ledger, JSON_QUOTE(i.code), '$.wardrobe.owned')
   OR JSON_CONTAINS(h.ledger, JSON_QUOTE(i.code), CONCAT('$.wardrobe.look.', LOWER(i.kind)));

INSERT INTO user_equipment (user_id, slot, user_item_id)
SELECT b.user_id, i.kind, b.id
FROM user_items b
JOIN items i ON i.code = b.item_code AND i.kind IN ('HAT','ACCESSORY','PET')
JOIN character_appearances a ON a.user_id = b.user_id
WHERE i.code = CASE i.kind WHEN 'HAT' THEN a.hat WHEN 'ACCESSORY' THEN a.accessory WHEN 'PET' THEN a.pet END;

INSERT INTO user_equipment (user_id, slot, user_item_id)
SELECT b.user_id, i.kind, b.id
FROM user_items b
JOIN items i ON i.code = b.item_code AND i.kind IN ('GARMENT','HEADWEAR','TRINKET')
JOIN harbor_ledgers h ON h.user_id = b.user_id
WHERE JSON_CONTAINS(h.ledger, JSON_QUOTE(i.code), CONCAT('$.wardrobe.look.', LOWER(i.kind)));

INSERT INTO item_history (user_id, item_code, event_key, reason, quantity_delta, created_at)
SELECT b.user_id, b.item_code, CONCAT('gear:', b.item_code),
       IF(b.item_code IN ('ribbon','beret','headphones','flower','scarf','bowtie','glasses'),
          'STARTER','MIGRATION'), 1, b.acquired_at
FROM user_items b JOIN items i ON i.code = b.item_code
WHERE i.kind IN ('HAT','ACCESSORY','PET','GARMENT','HEADWEAR','TRINKET');
