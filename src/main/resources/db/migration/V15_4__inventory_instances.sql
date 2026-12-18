-- The single API process runs this migration before accepting traffic.
-- Verify legacy assumptions before any persistent DDL. Fail closed rather than
-- guessing an instance's provenance or silently changing a player's loadout.
CREATE TEMPORARY TABLE inventory_preflight (invalid_rows BIGINT NOT NULL CHECK (invalid_rows = 0));
INSERT INTO inventory_preflight
SELECT COUNT(*) FROM user_items b JOIN items i ON i.code=b.item_code
LEFT JOIN item_history h ON h.user_id=b.user_id AND h.item_code=b.item_code AND h.event_key='starter:cadence'
WHERE (i.kind NOT IN ('CONSUMABLE','MATERIAL') AND b.quantity <> 1)
   OR (i.kind='WEAPON' AND (i.code <> 'cadence' OR h.id IS NULL))
UNION ALL
SELECT COUNT(*) FROM user_equipment e JOIN user_items b ON b.id=e.user_item_id
JOIN items i ON i.code=b.item_code WHERE e.slot<>i.kind OR e.user_id<>b.user_id;
DROP TEMPORARY TABLE inventory_preflight;

-- Classify the existing catalogue before adding the new ownership keys.
ALTER TABLE items ADD storage_kind VARCHAR(12) NULL;
UPDATE items SET storage_kind = CASE kind
    WHEN 'WEAPON' THEN 'INSTANCE'
    WHEN 'CONSUMABLE' THEN 'STACK'
    WHEN 'MATERIAL' THEN 'STACK'
    ELSE 'UNLOCK' END;
ALTER TABLE items
    MODIFY storage_kind VARCHAR(12) NOT NULL,
    ADD CONSTRAINT ck_item_storage CHECK (storage_kind IN ('INSTANCE','STACK','UNLOCK')),
    ADD CONSTRAINT ck_item_kind CHECK (
        (kind <> 'WEAPON' OR storage_kind = 'INSTANCE') AND
        (kind NOT IN ('CONSUMABLE','MATERIAL') OR storage_kind = 'STACK') AND
        (kind <> 'PET' OR storage_kind = 'UNLOCK')),
    ADD UNIQUE KEY uk_item_storage (code, storage_kind),
    ADD UNIQUE KEY uk_item_slot (code, kind);

ALTER TABLE user_items
    ADD storage_kind VARCHAR(12) NULL,
    ADD place VARCHAR(12) NOT NULL DEFAULT 'BAG',
    ADD grant_key VARCHAR(100) NULL,
    ADD enhancement INT NOT NULL DEFAULT 0,
    ADD affixes JSON NULL,
    ADD revision BIGINT NOT NULL DEFAULT 0;

-- Never replace the original primary key. Existing equipment references it.
UPDATE user_items b JOIN items i ON i.code = b.item_code
SET b.storage_kind = i.storage_kind,
    b.grant_key = CASE WHEN i.code = 'cadence' THEN 'starter:cadence' END;
ALTER TABLE user_items
    MODIFY storage_kind VARCHAR(12) NOT NULL,
    ADD CONSTRAINT fk_owned_storage FOREIGN KEY (item_code, storage_kind)
        REFERENCES items (code, storage_kind),
    ADD CONSTRAINT ck_inventory_state CHECK (
        (storage_kind = 'INSTANCE' AND grant_key IS NOT NULL AND CHAR_LENGTH(grant_key) > 0 AND
            ((place IN ('BAG','VAULT') AND quantity = 1) OR
             (place = 'RETIRED' AND quantity = 0))) OR
        (storage_kind = 'STACK' AND grant_key IS NULL AND place IN ('BAG','VAULT') AND quantity > 0) OR
        (storage_kind = 'UNLOCK' AND grant_key IS NULL AND place = 'BAG' AND quantity = 1)),
    ADD CONSTRAINT ck_instance_values CHECK (
        enhancement >= 0 AND revision >= 0 AND
        (storage_kind = 'INSTANCE' OR (enhancement = 0 AND affixes IS NULL)) AND
        (affixes IS NULL OR JSON_TYPE(affixes) = 'ARRAY')),
    ADD CONSTRAINT ck_initial_weapon CHECK (
        grant_key IS NULL OR grant_key <> 'starter:cadence' OR
        item_code = 'cadence'),
    ADD UNIQUE KEY uk_grant (user_id, grant_key),
    ADD UNIQUE KEY uk_owned_code (id, user_id, item_code),
    ADD UNIQUE KEY uk_owned_place (id, user_id, item_code, place),
    ADD KEY ix_inventory_list (user_id, place, id),
    ADD merge_place VARCHAR(12) GENERATED ALWAYS AS
        (CASE WHEN storage_kind <> 'INSTANCE' THEN place END) VIRTUAL,
    ADD UNIQUE KEY uk_stack_by_place (user_id, item_code, merge_place);
-- MySQL allows repeated NULL parts in unique indexes. Instances are deliberately
-- excluded from stack merging. Replace the old index only after backfill.
ALTER TABLE user_items
    DROP INDEX uk_inventory_code,
    DROP CHECK ck_inventory_quantity;

-- The equipped row must belong to this account, match its slot and be in the bag.
ALTER TABLE user_equipment
    ADD item_code VARCHAR(64) NULL,
    ADD place VARCHAR(12) NOT NULL DEFAULT 'BAG';
UPDATE user_equipment e JOIN user_items b ON b.id = e.user_item_id AND b.user_id = e.user_id
SET e.item_code = b.item_code;
ALTER TABLE user_equipment
    MODIFY item_code VARCHAR(64) NOT NULL,
    ADD CONSTRAINT ck_equipped_place CHECK (place = 'BAG'),
    ADD CONSTRAINT ck_wearable_slot CHECK (
        slot IN ('WEAPON','HAT','ACCESSORY','PET','GARMENT','HEADWEAR','TRINKET')),
    ADD CONSTRAINT fk_equipped_kind FOREIGN KEY (item_code, slot) REFERENCES items(code, kind),
    ADD CONSTRAINT fk_equipped_bag FOREIGN KEY (user_item_id, user_id, item_code, place)
        REFERENCES user_items (id, user_id, item_code, place) ON DELETE CASCADE;

ALTER TABLE user_equipment DROP FOREIGN KEY fk_equipment_owner;

-- One account operation can affect several items plus the existing note wallet.
CREATE TABLE inventory_operations (
    user_id BIGINT NOT NULL,
    event_key VARCHAR(100) NOT NULL,
    reason VARCHAR(32) NOT NULL,
    request_hash BINARY(32) NULL,
    note_delta BIGINT NULL,
    result JSON NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, event_key),
    KEY ix_operation_time (user_id, created_at),
    CONSTRAINT fk_operation_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- An old receipt does not prove the price actually paid. Never invent wallet deltas.
INSERT INTO inventory_operations (user_id, event_key, reason, created_at)
SELECT user_id, event_key, reason, created_at FROM item_history;

ALTER TABLE item_history
    ADD line_no SMALLINT UNSIGNED NOT NULL DEFAULT 1,
    ADD user_item_id BIGINT NULL,
    ADD from_place VARCHAR(12) NULL,
    ADD to_place VARCHAR(12) NULL,
    ADD old_enhancement INT NULL,
    ADD new_enhancement INT NULL;
UPDATE item_history h JOIN user_items b
    ON b.user_id = h.user_id AND b.item_code = h.item_code AND b.grant_key = h.event_key
SET h.user_item_id = b.id;
ALTER TABLE item_history
    ADD UNIQUE KEY uk_event_line (user_id, event_key, line_no),
    ADD CONSTRAINT ck_line_no CHECK (line_no > 0),
    ADD CONSTRAINT ck_line_places CHECK (
        (from_place IS NULL OR from_place IN ('BAG','VAULT','RETIRED')) AND
        (to_place IS NULL OR to_place IN ('BAG','VAULT','RETIRED'))),
    ADD CONSTRAINT ck_enhancement_delta CHECK (
        (old_enhancement IS NULL AND new_enhancement IS NULL) OR
        (user_item_id IS NOT NULL AND old_enhancement IS NOT NULL AND
         new_enhancement IS NOT NULL AND old_enhancement >= 0 AND new_enhancement >= 0)),
    ADD CONSTRAINT fk_line_operation FOREIGN KEY (user_id, event_key)
        REFERENCES inventory_operations(user_id, event_key) ON DELETE CASCADE,
    ADD CONSTRAINT fk_line_instance FOREIGN KEY (user_item_id, user_id, item_code)
        REFERENCES user_items(id, user_id, item_code) ON DELETE RESTRICT;
ALTER TABLE item_history DROP INDEX uk_item_history_event;

-- An absent row means zero additional slots. Base capacity belongs to game rules.
CREATE TABLE inventory_expansions (
    user_id BIGINT PRIMARY KEY,
    extra_bag_slots INT UNSIGNED NOT NULL,
    CONSTRAINT fk_expansion_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Only a server-verified death gets a row. One serial per spawn, including respawns.
CREATE TABLE hunt_kills (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    hunt_id BINARY(16) NOT NULL,
    spawn_serial BIGINT UNSIGNED NOT NULL,
    region_code VARCHAR(40) NOT NULL,
    monster_code VARCHAR(64) NOT NULL,
    rules_version VARCHAR(64) NOT NULL,
    event_key VARCHAR(100) NOT NULL,
    killed_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_hunt_spawn (user_id, hunt_id, spawn_serial),
    UNIQUE KEY uk_kill_owner (id, user_id),
    UNIQUE KEY uk_kill_event (user_id, event_key),
    CONSTRAINT fk_kill_event FOREIGN KEY (user_id, event_key)
        REFERENCES inventory_operations(user_id, event_key) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE field_drops (
    kill_id BIGINT NOT NULL,
    drop_no SMALLINT UNSIGNED NOT NULL,
    user_id BIGINT NOT NULL,
    item_code VARCHAR(64) NOT NULL,
    storage_kind VARCHAR(12) NOT NULL,
    quantity INT NOT NULL,
    affixes JSON NULL,
    pos_x DOUBLE NOT NULL, pos_y DOUBLE NOT NULL, pos_z DOUBLE NOT NULL,
    expires_at DATETIME(6) NULL,
    picked_at DATETIME(6) NULL,
    picked_by VARCHAR(8) NULL,
    pickup_key VARCHAR(100) NULL,
    PRIMARY KEY (kill_id, drop_no),
    UNIQUE KEY uk_pickup_event (user_id, pickup_key),
    KEY ix_pending_drops (user_id, picked_at, expires_at),
    CONSTRAINT fk_drop_kill FOREIGN KEY (kill_id, user_id)
        REFERENCES hunt_kills(id, user_id) ON DELETE CASCADE,
    CONSTRAINT fk_drop_item FOREIGN KEY (item_code, storage_kind)
        REFERENCES items(code, storage_kind),
    CONSTRAINT fk_pickup_event FOREIGN KEY (user_id, pickup_key)
        REFERENCES inventory_operations(user_id, event_key) ON DELETE CASCADE,
    CONSTRAINT ck_drop_contents CHECK (drop_no > 0 AND quantity > 0 AND
        (storage_kind = 'STACK' OR quantity = 1) AND
        (affixes IS NULL OR (storage_kind = 'INSTANCE' AND JSON_TYPE(affixes) = 'ARRAY'))),
    CONSTRAINT ck_drop_claim CHECK (
        (picked_at IS NULL AND picked_by IS NULL AND pickup_key IS NULL) OR
        (picked_at IS NOT NULL AND picked_by IS NOT NULL AND picked_by IN ('PLAYER','PET') AND
         pickup_key IS NOT NULL AND (expires_at IS NULL OR picked_at < expires_at)))
) ENGINE=InnoDB;

-- Spell definitions, costs and slot counts live in the versioned rules catalogue.
CREATE TABLE learned_spells (
    user_id BIGINT NOT NULL,
    spell_code VARCHAR(64) NOT NULL,
    learned_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, spell_code),
    CONSTRAINT fk_spell_owner FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE spell_memory (
    user_id BIGINT NOT NULL,
    slot_no SMALLINT UNSIGNED NOT NULL,
    spell_code VARCHAR(64) NOT NULL,
    PRIMARY KEY (user_id, slot_no),
    CONSTRAINT ck_memory_slot CHECK (slot_no > 0),
    CONSTRAINT fk_memory_learned FOREIGN KEY (user_id, spell_code)
        REFERENCES learned_spells(user_id, spell_code) ON DELETE CASCADE
) ENGINE=InnoDB;
