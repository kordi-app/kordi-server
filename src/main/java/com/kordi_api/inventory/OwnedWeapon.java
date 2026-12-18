package com.kordi_api.inventory;

/** Per-account slot state and definition, returned together in the character snapshot. */
public record OwnedWeapon(
    String id,
    String weaponType,
    String speed,
    String lightAction,
    String heavyAction,
    int lightFp,
    int heavyFp,
    boolean equipped) {}
