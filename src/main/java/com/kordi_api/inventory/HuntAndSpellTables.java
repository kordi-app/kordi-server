package com.kordi_api.inventory;

import com.kordi_api.user.entity.User;
import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

// JDBC owns the inventory writes. Mappings keep Hibernate validation and the independent
// DDL comparison in SchemaMigrationTest covering the inventory constraints as well.
@Entity
@Table(
    name = "hunt_kills",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_hunt_spawn",
          columnNames = {"user_id", "hunt_id", "spawn_serial"}),
      @UniqueConstraint(
          name = "uk_kill_owner",
          columnNames = {"id", "user_id"}),
      @UniqueConstraint(
          name = "uk_kill_event",
          columnNames = {"user_id", "event_key"})
    })
class HuntKill {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  Long id;

  @Column(name = "user_id", nullable = false)
  long userId;

  @Column(nullable = false, columnDefinition = "binary(16)")
  byte[] huntId;

  @Column(nullable = false, columnDefinition = "bigint unsigned")
  long spawnSerial;

  @Column(nullable = false)
  Instant killedAt;

  @Column(length = 40, nullable = false)
  String regionCode;

  @Column(length = 64, nullable = false)
  String monsterCode;

  @Column(length = 64, nullable = false)
  String rulesVersion;

  @Column(name = "event_key", length = 100, nullable = false)
  String eventKey;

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
      foreignKey = @ForeignKey(name = "fk_kill_event"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  InventoryOperation operation;
}

@Entity
@Table(
    name = "field_drops",
    check = {
      @CheckConstraint(
          name = "ck_drop_contents",
          constraint =
              """
drop_no > 0 AND quantity > 0 AND
        (storage_kind = 'STACK' OR quantity = 1) AND
        (affixes IS NULL OR (storage_kind = 'INSTANCE' AND JSON_TYPE(affixes) = 'ARRAY'))
"""),
      @CheckConstraint(
          name = "ck_drop_claim",
          constraint =
              """
(picked_at IS NULL AND picked_by IS NULL AND pickup_key IS NULL) OR
        (picked_at IS NOT NULL AND picked_by IS NOT NULL AND picked_by IN ('PLAYER','PET') AND
         pickup_key IS NOT NULL AND (expires_at IS NULL OR picked_at < expires_at))
""")
    },
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_pickup_event",
          columnNames = {"user_id", "pickup_key"})
    },
    indexes = @Index(name = "ix_pending_drops", columnList = "user_id,picked_at,expires_at"))
@IdClass(FieldDrop.Key.class)
class FieldDrop {
  record Key(long killId, int ordinal) {}

  @Id
  @Column(name = "kill_id")
  long killId;

  @Id
  @Column(name = "drop_no", columnDefinition = "smallint unsigned")
  int ordinal;

  @Column(name = "user_id", nullable = false)
  long userId;

  int quantity;

  @Column(name = "pos_x", nullable = false)
  double posX;

  @Column(name = "pos_y", nullable = false)
  double posY;

  @Column(name = "pos_z", nullable = false)
  double posZ;

  Instant expiresAt;
  Instant pickedAt;

  @Column(name = "item_code", length = 64, nullable = false)
  String itemCode;

  @Column(name = "storage_kind", length = 12, nullable = false)
  String storageKind;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "json")
  String affixes;

  @Column(length = 8)
  String pickedBy;

  @Column(name = "pickup_key", length = 100)
  String pickupKey;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "kill_id",
            referencedColumnName = "id",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "user_id",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_drop_kill"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  HuntKill kill;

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
      foreignKey = @ForeignKey(name = "fk_drop_item"))
  ItemDefinition definition;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "user_id",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "pickup_key",
            referencedColumnName = "event_key",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_pickup_event"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  InventoryOperation pickup;
}

@Entity
@Table(name = "learned_spells")
@IdClass(LearnedSpell.Key.class)
class LearnedSpell {
  record Key(long accountId, String spellCode) {}

  @Id
  @Column(name = "user_id", nullable = false)
  long accountId;

  @Id
  @Column(name = "spell_code", length = 64, nullable = false)
  String spellCode;

  @Column(nullable = false)
  Instant learnedAt;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "id",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_spell_owner"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  User owner;
}

@Entity
@Table(
    name = "spell_memory",
    check = {
      @CheckConstraint(
          name = "ck_memory_slot",
          constraint =
              """
slot_no > 0
""")
    })
@IdClass(SpellMemory.Key.class)
class SpellMemory {
  record Key(long accountId, int slotNo) {}

  @Id
  @Column(name = "user_id", nullable = false)
  long accountId;

  @Id
  @Column(nullable = false, columnDefinition = "smallint unsigned")
  int slotNo;

  @Column(name = "spell_code", length = 64, nullable = false)
  String spellCode;

  @ManyToOne
  @JoinColumns(
      value = {
        @JoinColumn(
            name = "user_id",
            referencedColumnName = "user_id",
            insertable = false,
            updatable = false),
        @JoinColumn(
            name = "spell_code",
            referencedColumnName = "spell_code",
            insertable = false,
            updatable = false)
      },
      foreignKey = @ForeignKey(name = "fk_memory_learned"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  LearnedSpell spell;
}
