package com.kordi_api.admin;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

final class StudioGlbFixture {
  static final String SCENE =
      """
      {"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],
      "meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}],
      "accessors":[{"type":"VEC3","componentType":5126,"count":3,"bufferView":0,"min":[0,0,0],"max":[1,1,0]}],
      "bufferViews":[{"buffer":0,"byteLength":36}],"buffers":[{"byteLength":36}]}
      """
          .trim();

  static final byte[] VERTICES =
      ByteBuffer.allocate(36)
          .order(ByteOrder.LITTLE_ENDIAN)
          .putFloat(0)
          .putFloat(0)
          .putFloat(0)
          .putFloat(1)
          .putFloat(0)
          .putFloat(0)
          .putFloat(0)
          .putFloat(1)
          .putFloat(0)
          .array();

  static byte[] triangle() {
    return pack(SCENE, VERTICES);
  }

  static byte[] triangleWithExternalImage() {
    return pack(
        SCENE.replace(
            "\"asset\":", "\"images\":[{\"uri\":\"https://example.test/image.png\"}],\"asset\":"),
        VERTICES);
  }

  static List<byte[]> invalidModels() {
    return List.of(
        pack("{\"asset\":{\"version\":\"2.0\"},\"meshes\":[{}]}", null),
        pack(
            SCENE.replace(
                "\"primitives\":[{\"attributes\":{\"POSITION\":0}}]", "\"primitives\":[]"),
            VERTICES),
        pack(SCENE.replace("\"POSITION\":0", "\"POSITION\":7"), VERTICES),
        pack(SCENE, null),
        pack(SCENE.replace("\"count\":3", "\"count\":4"), VERTICES));
  }

  static byte[] pack(String source, byte[] bin) {
    byte[] json = source.getBytes(StandardCharsets.UTF_8);
    int padded = (json.length + 3) & ~3;
    int size = 20 + padded + (bin == null ? 0 : 8 + bin.length);
    var file = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    file.putInt(0x46546c67).putInt(2).putInt(size).putInt(padded).putInt(0x4e4f534a).put(json);
    while (file.position() < 20 + padded) file.put((byte) ' ');
    if (bin != null) file.putInt(bin.length).putInt(0x004e4942).put(bin);
    return file.array();
  }
}
