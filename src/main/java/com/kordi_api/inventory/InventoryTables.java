package com.kordi_api.inventory;

import com.kordi_api.user.entity.User;
import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

// Schema mappings for the JDBC inventory queries. Flyway and Hibernate DDL are compared in CI.
@Entity
@Table(name = "items")
class ItemDefinition {
  @Id
  @Column(length = 64)
  String code;

  @Column(nullable = false, length = 24)
  String kind;

  boolean sellable;
}

@Entity
@Table(
    name = "weapon_definitions",
    check = @CheckConstraint(name = "ck_weapon_fp", constraint = "light_fp >= 0 AND heavy_fp >= 0"))
class WeaponDefinition {
  @Id
  @Column(length = 64)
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
    check = @CheckConstraint(name = "ck_inventory_quantity", constraint = "quantity > 0"),
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_inventory_code",
          columnNames = {"user_id", "item_code"}),
      @UniqueConstraint(
          name = "uk_inventory_owner",
          columnNames = {"id", "user_id"})
    })
class UserItem {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  Long id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "user_id", foreignKey = @ForeignKey(name = "fk_inventory_user"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  User user;

  @ManyToOne(optional = false)
  @JoinColumn(name = "item_code", foreignKey = @ForeignKey(name = "fk_inventory_item"))
  ItemDefinition item;

  int quantity;

  @Column(nullable = false)
  Instant acquiredAt;
}

@Entity
@Table(
    name = "user_equipment",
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

  @Column(nullable = false, length = 24)
  String slot;

  @ManyToOne(optional = false)
  @JoinColumns(
      value = {
        @JoinColumn(name = "user_id", referencedColumnName = "user_id"),
        @JoinColumn(name = "user_item_id", referencedColumnName = "id")
      },
      foreignKey = @ForeignKey(name = "fk_equipment_owner"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  UserItem owned;
}

@Entity
@Table(
    name = "item_history",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_item_history_event",
            columnNames = {"user_id", "event_key"}))
class ItemHistory {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  Long id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "user_id", foreignKey = @ForeignKey(name = "fk_history_user"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  User user;

  @ManyToOne(optional = false)
  @JoinColumn(name = "item_code", foreignKey = @ForeignKey(name = "fk_history_item"))
  ItemDefinition item;

  @Column(nullable = false, length = 100)
  String eventKey;

  @Column(nullable = false, length = 32)
  String reason;

  int quantityDelta;

  @Column(nullable = false)
  Instant createdAt;
}
