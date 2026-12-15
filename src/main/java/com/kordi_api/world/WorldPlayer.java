package com.kordi_api.world;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;

/**
 * 접속 중인 플레이어의 현재 상태. 클라이언트에 그대로 직렬화된다.
 *
 * @param e 진행 중인 감정 표현(wave/clap/dance/sit), 없으면 null
 * @param look 꾸민 모습 (로그인을 밝힌 회원만), 없으면 null
 */
public record WorldPlayer(
    String id,
    String name,
    double x,
    double y,
    double z,
    double h,
    Integer m,
    String e,
    WorldLook look,
    Map<String, String> tailoring,
    @JsonInclude(JsonInclude.Include.NON_NULL) Long ride) {

  public WorldPlayer {
    tailoring = tailoring == null ? Map.of() : Map.copyOf(tailoring);
  }

  public WorldPlayer(
      String id,
      String name,
      double x,
      double y,
      double z,
      double h,
      Integer m,
      String e,
      WorldLook look) {
    this(id, name, x, y, z, h, m, e, look, Map.of(), null);
  }

  public WorldPlayer moved(double x, double y, double z, double h, Integer m, String e) {
    return moved(x, y, z, h, m, e, null);
  }

  WorldPlayer moved(double x, double y, double z, double h, Integer m, String e, Long ride) {
    return new WorldPlayer(id, name, x, y, z, h, m, e, look, tailoring, ride);
  }

  public WorldPlayer named(String name) {
    return new WorldPlayer(id, name, x, y, z, h, m, e, look, tailoring, ride);
  }

  public WorldPlayer dressed(WorldLook look) {
    return new WorldPlayer(id, name, x, y, z, h, m, e, look, tailoring, ride);
  }

  String equippedHeadwear() {
    return tailoring.getOrDefault("headwear", look == null ? null : look.hat());
  }

  public WorldPlayer tailored(Map<String, String> next) {
    return new WorldPlayer(id, name, x, y, z, h, m, e, look, next, ride);
  }
}
