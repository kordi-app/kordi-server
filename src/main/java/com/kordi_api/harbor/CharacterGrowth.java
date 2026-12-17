package com.kordi_api.harbor;

import com.kordi_api.global.exception.CoreException;
import com.kordi_api.global.exception.CoreExceptionCode;

/** One point per level earned after Lv. 1. Never trust a submitted balance or level. */
public record CharacterGrowth(int level, Attributes attributes) {
  static final CharacterGrowth INITIAL = new CharacterGrowth(1, new Attributes(0, 0, 0, 0, 0));

  public record Attributes(int vigor, int mind, int strength, int dexterity, int intelligence) {
    long used() {
      return (long) vigor + mind + strength + dexterity + intelligence;
    }
  }

  /** Submit absolute totals so a retry cannot spend a second point. */
  CharacterGrowth allocate(Attributes next) {
    if (next == null
        || next.vigor < attributes.vigor
        || next.mind < attributes.mind
        || next.strength < attributes.strength
        || next.dexterity < attributes.dexterity
        || next.intelligence < attributes.intelligence
        || next.used() > level - 1L) throw new CoreException(CoreExceptionCode.DATA_CONFLICT);
    return new CharacterGrowth(level, next);
  }
}
