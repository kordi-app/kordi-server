-- Stable codes are shared with the client's localized text, models and animation registry.
CREATE TABLE items (
    code VARCHAR(64) PRIMARY KEY,
    kind VARCHAR(24) NOT NULL,
    sellable BIT NOT NULL
) ENGINE=InnoDB;

CREATE TABLE weapon_definitions (
    item_code VARCHAR(64) PRIMARY KEY,
    weapon_type VARCHAR(32) NOT NULL,
    attack_speed VARCHAR(16) NOT NULL,
    light_action VARCHAR(64) NOT NULL,
    heavy_action VARCHAR(64) NOT NULL,
    light_fp INT NOT NULL,
    heavy_fp INT NOT NULL,
    CONSTRAINT ck_weapon_fp CHECK (light_fp >= 0 AND heavy_fp >= 0),
    CONSTRAINT fk_weapon_item FOREIGN KEY (item_code) REFERENCES items(code)
) ENGINE=InnoDB;

-- One stack per account and code. A weapon occupies one stack with quantity 1.
CREATE TABLE user_items (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    item_code VARCHAR(64) NOT NULL,
    quantity INT NOT NULL,
    acquired_at DATETIME(6) NOT NULL,
    CONSTRAINT ck_inventory_quantity CHECK (quantity > 0),
    UNIQUE KEY uk_inventory_code (user_id, item_code),
    UNIQUE KEY uk_inventory_owner (id, user_id),
    CONSTRAINT fk_inventory_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_inventory_item FOREIGN KEY (item_code) REFERENCES items(code)
) ENGINE=InnoDB;

-- The composite FK rejects an instance belonging to another account, even on direct SQL writes.
CREATE TABLE user_equipment (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    slot VARCHAR(24) NOT NULL,
    user_item_id BIGINT NOT NULL,
    UNIQUE KEY uk_equipment_slot (user_id, slot),
    UNIQUE KEY uk_equipment_item (user_item_id, user_id),
    CONSTRAINT fk_equipment_owner FOREIGN KEY (user_item_id, user_id)
        REFERENCES user_items(id, user_id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- History survives removal of an item from the bag. An event key is scoped to its owner.
CREATE TABLE item_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    item_code VARCHAR(64) NOT NULL,
    event_key VARCHAR(100) NOT NULL,
    reason VARCHAR(32) NOT NULL,
    quantity_delta INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_item_history_event (user_id, event_key),
    CONSTRAINT fk_history_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_history_item FOREIGN KEY (item_code) REFERENCES items(code)
) ENGINE=InnoDB;

INSERT INTO items(code, kind, sellable) VALUES ('cadence', 'WEAPON', 0);
INSERT INTO weapon_definitions(item_code, weapon_type, attack_speed, light_action, heavy_action, light_fp, heavy_fp)
VALUES ('cadence', 'oneHandedSword', 'normal', 'cadence_combo', 'chord_slash', 0, 12);

-- Include accounts that have never customized their appearance or entered the harbor.
INSERT INTO user_items(user_id, item_code, quantity, acquired_at)
SELECT id, 'cadence', 1, UTC_TIMESTAMP(6) FROM users;

INSERT INTO item_history(user_id, item_code, event_key, reason, quantity_delta, created_at)
SELECT user_id, item_code, 'starter:cadence', 'STARTER', 1, acquired_at
FROM user_items WHERE item_code = 'cadence';

INSERT INTO user_equipment(user_id, slot, user_item_id)
SELECT user_id, 'WEAPON', id FROM user_items WHERE item_code = 'cadence';
