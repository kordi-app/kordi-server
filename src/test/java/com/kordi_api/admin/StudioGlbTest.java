package com.kordi_api.admin;

import static com.kordi_api.admin.StudioGlbFixture.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class StudioGlbTest {
  private final JsonMapper mapper = JsonMapper.builder().build();

  @Test
  void acceptsBinOrEmbeddedDataAndTraversesTheActiveScene() {
    String uri =
        "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(VERTICES);
    String embedded = SCENE.replace("\"buffers\":[{", "\"buffers\":[{\"uri\":\"" + uri + "\",");
    assertThat(StudioGlb.isPublishable(pack(embedded, null), mapper)).isTrue();
    assertThat(
            StudioGlb.isPublishable(
                pack(embedded.replace(uri, "data:application/octet-stream;base64,AA=="), null),
                mapper))
        .isFalse();
    assertThat(
            StudioGlb.isPublishable(
                pack(
                    SCENE.replace("[{\"mesh\":0}]", "[{\"children\":[1]},{\"mesh\":0}]"), VERTICES),
                mapper))
        .isTrue();
    assertThat(
            StudioGlb.isPublishable(
                pack(SCENE.replace("\"nodes\":[0]", "\"nodes\":[]"), VERTICES), mapper))
        .isFalse();
  }

  @Test
  void checksTheLastVertexInAnInterleavedBuffer() {
    String interleaved =
        SCENE
            .replace("\"byteLength\":36", "\"byteLength\":48")
            .replace("\"buffer\":0", "\"buffer\":0,\"byteStride\":16")
            .replace("\"bufferView\":0", "\"bufferView\":0,\"byteOffset\":4");
    byte[] bin = new byte[48];
    for (int i = 0; i < 3; i++) System.arraycopy(VERTICES, i * 12, bin, i * 16 + 4, 12);
    assertThat(StudioGlb.isPublishable(pack(interleaved, bin), mapper)).isTrue();
    assertThat(
            StudioGlb.isPublishable(
                pack(interleaved.replace("\"byteOffset\":4", "\"byteOffset\":8"), bin), mapper))
        .isFalse();
  }

  @Test
  void checksIndicesAgainstThePositionCount() {
    var scene = (ObjectNode) mapper.readTree(SCENE);
    ((ObjectNode) scene.at("/meshes/0/primitives/0")).put("indices", 1);
    ((ArrayNode) scene.get("accessors"))
        .addObject()
        .put("bufferView", 1)
        .put("type", "SCALAR")
        .put("componentType", 5121)
        .put("count", 3);
    ((ArrayNode) scene.get("bufferViews"))
        .addObject()
        .put("buffer", 0)
        .put("byteOffset", 36)
        .put("byteLength", 3);
    ((ObjectNode) scene.at("/buffers/0")).put("byteLength", 39);
    String indexed = scene.toString();
    byte[] bytes = Arrays.copyOf(VERTICES, 40);
    bytes[37] = 1;
    bytes[38] = 2;
    assertThat(StudioGlb.isPublishable(pack(indexed, bytes), mapper)).isTrue();
    bytes[38] = 3;
    assertThat(StudioGlb.isPublishable(pack(indexed, bytes), mapper)).isFalse();
  }

  @Test
  void readsSparsePositionsWithoutABaseView() {
    var scene = (ObjectNode) mapper.readTree(SCENE);
    var position = (ObjectNode) scene.at("/accessors/0");
    position.remove("bufferView");
    var patches = position.putObject("sparse").put("count", 2);
    patches.putObject("indices").put("bufferView", 0).put("componentType", 5121);
    patches.putObject("values").put("bufferView", 1);
    ((ObjectNode) scene.at("/bufferViews/0")).put("byteLength", 2);
    ((ArrayNode) scene.get("bufferViews"))
        .addObject()
        .put("buffer", 0)
        .put("byteOffset", 4)
        .put("byteLength", 24);
    ((ObjectNode) scene.at("/buffers/0")).put("byteLength", 28);
    String sparse = scene.toString();
    byte[] bin = new byte[28];
    bin[0] = 1;
    bin[1] = 2;
    System.arraycopy(VERTICES, 12, bin, 4, 24);
    assertThat(StudioGlb.isPublishable(pack(sparse, bin), mapper)).isTrue();
    bin[1] = 3;
    assertThat(StudioGlb.isPublishable(pack(sparse, bin), mapper)).isFalse();
  }
}
