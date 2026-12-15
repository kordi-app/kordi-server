package com.kordi_api.world;

/**
 * 클라이언트가 보내는 이동 메시지.
 *
 * @param x 바닥 좌표 x
 * @param y 높이 (점프·점프맵용, 생략 시 0)
 * @param z 바닥 좌표 z
 * @param h 바라보는 방향(라디안)
 * @param m 밟고 있는 건반의 MIDI 번호, 건반 밖이면 null
 * @param e 감정 표현, 없으면 null (허용 목록 밖의 값은 null로 취급)
 */
public record WorldMove(Double x, Double y, Double z, Double h, Integer m, String e, Long ride) {
  public WorldMove(Double x, Double y, Double z, Double h, Integer m, String e) {
    this(x, y, z, h, m, e, null);
  }
}
