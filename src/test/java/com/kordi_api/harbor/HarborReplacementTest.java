package com.kordi_api.harbor;

import static org.assertj.core.api.Assertions.assertThat;

import com.kordi_api.world.HallFishingWater.Point;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

class HarborReplacementTest {
  private static final long GOLD = 1768357800000L;
  private final Random ordinary =
      new Random(0) {
        @Override
        public double nextDouble() {
          return .6;
        }
      };

  private HarborLedger.Cast hook(HarborLedger ledger, int x, int z, long at) {
    var home = HarborSchools.cell(x, z);
    int generation = HarborSchools.generation(home, at, ledger.replacements);
    var fish = HarborSchools.species("front", x, z, at, generation);
    var profile = FishingEncounters.CATALOG.species().get(fish.id());
    var pose =
        HarborSchools.oceanPose(
            "front",
            home,
            at + 860,
            profile,
            HarborSchools.chase("front", home, profile, at, ledger.replacements));
    var point =
        new Point(
            pose.point().x() + .12 * Math.sin(pose.facing()),
            pose.point().z() + .12 * Math.cos(pose.facing()));
    String id = UUID.randomUUID().toString();
    ledger.apply(
        new HarborLedger.Action("cast", "front", id, null, null, point, true, false, null, true),
        at,
        ordinary);
    ledger.apply(new HarborLedger.Action("search", "front", id, null, null), at + 860, ordinary);
    return ledger.cast;
  }

  private HarborLedger.Action pull(HarborLedger.Cast cast, String command) {
    return new HarborLedger.Action(command, "front", cast.id(), null, null);
  }

  @ParameterizedTest
  @CsvSource({"reel,caught", "reel,early", "reel,late", "retract,retracted"})
  void sameNextDrawAfterLandingOrLosingAGoldFish(String command, String outcome) {
    var ledger = new HarborLedger();
    var line = hook(ledger, -3, 14, GOLD);
    assertThat(line.encounter().fish()).isEqualTo("yellowTang");
    long at =
        switch (outcome) {
          case "early" -> line.bite() - 1;
          case "late" -> line.end() + 1;
          default -> line.bite() + 100;
        };
    var action = pull(line, command);
    assertThat(ledger.apply(action, at, ordinary).type()).isEqualTo(outcome);
    if (outcome.equals("caught")) {
      assertThat(ledger.records.get("yellowTang").last().color()).isEqualTo("gold");
    } else {
      assertThat(ledger.basket).isEmpty();
      assertThat(ledger.records).isEmpty();
    }
    assertThat(ledger.apply(action, at, ordinary).type()).isEqualTo("stale");
    assertThat(ledger.shy).containsEntry("-3:14", at + 48000);
    var json = JsonMapper.builder().build();
    var loaded = json.readValue(json.writeValueAsString(ledger), HarborLedger.class);
    assertThat(loaded.replacements).containsOnlyKeys("-3:14");
    assertThat(hook(loaded, -3, 14, at + 49000).shadow()).isEqualTo("-3:14");
    var second = loaded.cast;
    assertThat(second.encounter().generation()).isEqualTo(1);
    assertThat(second.encounter().fish()).isEqualTo("royalGramma");
    loaded.apply(pull(second, "reel"), second.bite(), ordinary);
    var sample = loaded.records.get("royalGramma").last();
    assertThat(sample.mm()).isEqualTo(60);
    assertThat(sample.grams()).isEqualTo(4);
    assertThat(loaded.replacements.get("-3:14").generation()).isEqualTo(2);
    assertThat(
            HarborSchools.generation(HarborSchools.cell(-3, 14), at + 3600000, loaded.replacements))
        .isZero();
  }

  @Test
  void expiredLineIsRetiredOnRecastAndSameSpeciesCanWinAgain() {
    var ledger = new HarborLedger();
    long at = 1767231000000L;
    var first = hook(ledger, 0, 14, at);
    assertThat(first.encounter().fish()).isEqualTo("needlefish");
    var next = hook(ledger, 0, 14, at + 60000);
    assertThat(next.shadow()).isEqualTo(first.shadow());
    assertThat(next.encounter().fish()).isEqualTo("needlefish");
    assertThat(next.encounter().generation()).isOne();
    assertThat(ledger.shy).isEmpty();
    assertThat(ledger.records).isEmpty();
    ledger.apply(pull(next, "reel"), next.bite(), ordinary);
    assertThat(ledger.records.get("needlefish").last().mm()).isEqualTo(576);
  }

  @Test
  void existingAccountAndUnfinishedLineDefaultToTheOriginalSchool() {
    var json = JsonMapper.builder().build();
    var ledger = new HarborLedger();
    hook(ledger, -3, 14, GOLD);
    var saved = json.valueToTree(ledger);
    ((tools.jackson.databind.node.ObjectNode) saved).remove("replacements");
    ((tools.jackson.databind.node.ObjectNode) saved.path("cast").path("encounter"))
        .remove("generation");
    var restored = json.treeToValue(saved, HarborLedger.class);
    assertThat(restored.replacements).isEmpty();
    assertThat(restored.cast.encounter().generation()).isZero();
  }
}
