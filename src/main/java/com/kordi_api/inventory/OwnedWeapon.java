package com.kordi_api.inventory;

import tools.jackson.databind.JsonNode;

/** id selects the existing weapon model. userItemId identifies one copy without JS number loss. */
public record OwnedWeapon(
    String id,
    String weaponType,
    String speed,
    String lightAction,
    String heavyAction,
    int lightFp,
    int heavyFp,
    boolean equipped,
    String userItemId,
    int enhancement,
    long revision,
    JsonNode affixes) {}
