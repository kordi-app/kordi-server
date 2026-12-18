package com.kordi_api.inventory;

import com.kordi_api.user.entity.User;
import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

// JDBC owns the inventory writes. Mappings keep Hibernate validation and the independent
// DDL comparison in SchemaMigrationTest covering the inventory constraints as well.
@Entity
@Table(
    name = "items",
    check = {
      @CheckConstraint(
          name = "ck_item_storage",
          constraint =
              """
storage_kind IN ('INSTANCE','STACK','UNLOCK')
"""),
      @CheckConstraint(
          name = "ck_item_kind",
          constraint =
              """
(kind <> 'WEAPON' OR storage_kind = 'INSTANCE') AND
        (kind NOT IN ('CONSUMABLE','MATERIAL') OR storage_kind = 'STACK') AND
        (kind <> 'PET' OR storage_kind = 'UNLOCK')
""")
    },
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_item_storage",
          columnNames = {"code", "storage_kind"}),
      @UniqueConstraint(
          name = "uk_item_slot",
          columnNames = {"code", "kind"})
    })
class ItemDefinition {
  @Id
  @Column(length = 64)
  String code;

  @Column(length = 24, nullable = false)
  String kind;

  boolean sellable;

  @Column(name = "storage_kind", length = 12, nullable = false)
  String storageKind;
}

@Entity
@Table(
    name = "weapon_definitions",
    check = @CheckConstraint(name = "ck_weapon_fp", constraint = "light_fp >= 0 AND heavy_fp >= 0"))
class WeaponDefinition {
  @Id
  @Column(name = "item_code", length = 64)
  String itemCode;

  @OneToOne
  @MapsId
  @JoinColumn(name = "item_code", foreignKey = @ForeignKey(name = "fk_weapon_item"))
  ItemDefinition item;

  @Column(nullable = false, length = 32)
  String weaponType;

  @Column(nullable = false, length = 16)
  String attackSpeed;

  @Column(nullable = false, length = 64)
  String lightAction;

  @Column(nullable = false, length = 64)
  String heavyAction;

  int lightFp;
  int heavyFp;
}

@Entity
@Table(
    name = "user_items",
    check = {
      @CheckConstraint(
          name = "ck_inventory_state",
          constraint =
              """
(storage_kind = 'INSTANCE' AND grant_key IS NOT NULL AND CHAR_LENGTH(grant_key) > 0 AND
            ((place IN ('BAG','VAULT') AND quantity = 1) OR
             (place = 'RETIRED' AND quantity = 0))) OR
        (storage_kind = 'STACK' AND grant_key IS NULL AND place IN ('BAG','VAULT') AND quantity > 0) OR
        (storage_kind = 'UNLOCK' AND grant_key IS NULL AND place = 'BAG' AND quantity = 1)
"""),
      @CheckConstraint(
          name = "ck_instance_values",
          constraint =
              """
enhancement >= 0 AND revision >= 0 AND
        (storage_kind = 'INSTANCE' OR (enhancement = 0 AND affixes IS NULL)) AND
        (affixes IS NULL OR JSON_TYPE(affixes) = 'ARRAY')
"""),
      @CheckConstraint(
          name = "ck_initial_weapon",
          constraint =
              """
grant_key IS NULL OR grant_key <> 'starter:cadence' OR
        item_code = 'cadence'
""")
    },
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_inventory_owner",
          columnNames = {"id", "user_id"}),
      @UniqueConstraint(
          name = "uk_grant",
          columnNames = {"user_id", "grant_key"}),
      @UniqueConstraint(
          name = "uk_owned_code",
          columnNames = {"id", "user_id", "item_code"}),
      @UniqueConstraint(
          name = "uk_owned_place",
          columnNames = {"id", "user_id", "item_code", "place"}),
      @UniqueConstraint(
          name = "uk_stack_by_place",
          columnNames = {"user_id", "item_code", "merge_place"})
    },
    indexes = @Index(name = "ix_inventory_list", columnList = "user_id,place,id"))
class UserItem {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  Long id;

  @Column(name = "user_id", nullable = false)
  long inventoryOwnerId;

  @Column(name = "item_code", length = 64, nullable = false)
  String itemCode;

  @Column(name = "storage_kind", length = 12, nullable = false)
  String storageKind;

  @ColumnDefault("'BAG'")
  @Column(length = 12, nullable = false)
  String place;

  @Column(length = 100)
  String grantKey;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "json")
  String affixes;

  int quantity;

  @Column(nullable = false)
  Instant acquiredAt;

  @ColumnDefault("0")
  int enhancement;

  @ColumnDefault("0")
  long revision;

  @Column(
      insertable = false,
      updatable = false,
      columnDefinition =
          "varchar(12) GENERATED ALWAYS AS (CASE WHEN storage_kind <> 'INSTANCE' THEN place END) VIRTUAL")
  String mergePlace;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "id",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_inventory_user"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  User owner;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "item_code",
            referencedColumnName = "code",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_inventory_item"))
  ItemDefinition item;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "item_code",
            referencedColumnName = "code",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "storage_kind",
            referencedColumnName = "storage_kind",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_owned_storage"))
  ItemDefinition storage;
}

@Entity
@Table(
    name = "user_equipment",
    check = {
      @CheckConstraint(
          name = "ck_equipped_place",
          constraint =
              """
place = 'BAG'
"""),
      @CheckConstraint(
          name = "ck_wearable_slot",
          constraint =
              """
slot IN ('WEAPON','HAT','ACCESSORY','PET','GARMENT','HEADWEAR','TRINKET')
""")
    },
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_equipment_slot",
          columnNames = {"user_id", "slot"}),
      @UniqueConstraint(
          name = "uk_equipment_item",
          columnNames = {"user_item_id", "user_id"})
    })
class EquipmentSlot {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  Long id;

  @Column(name = "user_id", nullable = false)
  long userId;

  @Column(name = "user_item_id", nullable = false)
  long userItemId;

  @Column(length = 24, nullable = false)
  String slot;

  @Column(name = "item_code", length = 64, nullable = false)
  String itemCode;

  @ColumnDefault("'BAG'")
  @Column(length = 12, nullable = false)
  String place;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "item_code",
            referencedColumnName = "code",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "slot",
            referencedColumnName = "kind",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_equipped_kind"))
  ItemDefinition definition;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "user_item_id",
            referencedColumnName = "id",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "user_id",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "item_code",
            referencedColumnName = "item_code",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "place",
            referencedColumnName = "place",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_equipped_bag"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  UserItem owned;
}

@Entity
@Table(
    name = "inventory_operations",
    indexes = @Index(name = "ix_operation_time", columnList = "user_id,created_at"))
@IdClass(InventoryOperation.Key.class)
class InventoryOperation {
  record Key(long accountId, String eventKey) {}

  @Id
  @Column(name = "user_id", nullable = false)
  long accountId;

  @Id
  @Column(name = "event_key", length = 100, nullable = false)
  String eventKey;

  @Column(length = 32, nullable = false)
  String reason;

  @Column(columnDefinition = "binary(32)")
  byte[] requestHash;

  Long noteDelta;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "json")
  String result;

  @Column(nullable = false)
  Instant createdAt;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "id",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_operation_user"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  User owner;
}

@Entity
@Table(
    name = "item_history",
    check = {
      @CheckConstraint(
          name = "ck_line_no",
          constraint =
              """
line_no > 0
"""),
      @CheckConstraint(
          name = "ck_line_places",
          constraint =
              """
(from_place IS NULL OR from_place IN ('BAG','VAULT','RETIRED')) AND
        (to_place IS NULL OR to_place IN ('BAG','VAULT','RETIRED'))
"""),
      @CheckConstraint(
          name = "ck_enhancement_delta",
          constraint =
              """
(old_enhancement IS NULL AND new_enhancement IS NULL) OR
        (user_item_id IS NOT NULL AND old_enhancement IS NOT NULL AND
         new_enhancement IS NOT NULL AND old_enhancement >= 0 AND new_enhancement >= 0)
""")
    },
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_event_line",
          columnNames = {"user_id", "event_key", "line_no"})
    })
class ItemHistory {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  Long id;

  @Column(name = "user_id", nullable = false)
  long userId;

  @Column(name = "user_item_id")
  Long userItemId;

  @Column(name = "item_code", length = 64, nullable = false)
  String itemCode;

  @Column(name = "event_key", length = 100, nullable = false)
  String eventKey;

  @Column(length = 32, nullable = false)
  String reason;

  @ColumnDefault("1")
  @Column(nullable = false, columnDefinition = "smallint unsigned")
  int lineNo;

  int quantityDelta;
  Integer oldEnhancement;
  Integer newEnhancement;

  @Column(length = 12)
  String fromPlace;

  @Column(length = 12)
  String toPlace;

  @Column(nullable = false)
  Instant createdAt;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "id",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_history_user"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  User owner;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "item_code",
            referencedColumnName = "code",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_history_item"))
  ItemDefinition item;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "user_id",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "event_key",
            referencedColumnName = "event_key",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_line_operation"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  InventoryOperation operation;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "user_item_id",
            referencedColumnName = "id",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "user_id",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "item_code",
            referencedColumnName = "item_code",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_line_instance"))
  @OnDelete(action = OnDeleteAction.RESTRICT)
  UserItem instance;
}

@Entity
@Table(name = "inventory_expansions")
class InventoryExpansion {
  @Id
  @Column(name = "user_id", nullable = false)
  long accountId;

  @Column(nullable = false, columnDefinition = "int unsigned")
  int extraBagSlots;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "id",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_expansion_user"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  User owner;
}
