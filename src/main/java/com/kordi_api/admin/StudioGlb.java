package com.kordi_api.admin;

import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Checks that the active scene has geometry backed by data in the uploaded file. */
final class StudioGlb {
  private static final int JSON = 0x4e4f534a;
  private static final int BIN = 0x004e4942;

  static boolean isPublishable(byte[] bytes, JsonMapper mapper) {
    if (bytes.length < 20 || bytes.length > AdminStudioController.MAX_BYTES) return false;
    var file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    if (file.getInt() != 0x46546c67 || file.getInt() != 2 || file.getInt() != bytes.length)
      return false;
    int size = file.getInt();
    if (file.getInt() != JSON || size <= 0 || size % 4 != 0 || size > file.remaining())
      return false;
    file.position(file.position() + size);
    ByteBuffer binary = null;
    while (file.hasRemaining()) {
      if (file.remaining() < 8) return false;
      int length = file.getInt();
      int type = file.getInt();
      if (length < 0 || length % 4 != 0 || length > file.remaining() || type == JSON) return false;
      if (type == BIN) {
        if (file.position() != 28 + size) return false;
        binary = file.slice(file.position(), length);
      }
      file.position(file.position() + length);
    }

    try {
      JsonNode doc = mapper.readTree(bytes, 20, size);
      if (doc == null || !"2.0".equals(doc.path("asset").path("version").asText())) return false;
      ByteBuffer[] buffers = readBuffers(doc.path("buffers"), binary);
      if (buffers == null || !embeddedImages(doc.path("images"))) return false;
      var geometry = new Geometry(doc, buffers);
      return geometry.meshesValid() && hasSceneMesh(doc);
    } catch (JacksonException | IllegalArgumentException invalid) {
      return false;
    }
  }

  private static boolean embeddedImages(JsonNode images) {
    if (images.isMissingNode()) return true;
    if (!images.isArray()) return false;
    for (var image : images) {
      if (image.has("uri") && !image.path("uri").asText("").startsWith("data:")) return false;
    }
    return true;
  }

  private static ByteBuffer[] readBuffers(JsonNode buffers, ByteBuffer binary) {
    if (!buffers.isArray() || buffers.isEmpty()) return null;
    ByteBuffer[] result = new ByteBuffer[buffers.size()];
    for (int i = 0; i < result.length; i++) {
      var buffer = buffers.get(i);
      int declared = number(buffer.path("byteLength"));
      if (declared <= 0) return null;
      ByteBuffer content;
      if (buffer.has("uri")) {
        String uri = buffer.path("uri").asText("");
        int comma = uri.indexOf(',');
        if (!uri.startsWith("data:") || comma < 5) return null;
        String data =
            URLDecoder.decode(
                uri.substring(comma + 1).replace("+", "%2B"), StandardCharsets.ISO_8859_1);
        content =
            ByteBuffer.wrap(
                uri.substring(0, comma).endsWith(";base64")
                    ? Base64.getDecoder().decode(data)
                    : data.getBytes(StandardCharsets.ISO_8859_1));
      } else {
        if (i != 0 || binary == null || binary.limit() - declared > 3) return null;
        content = binary;
      }
      if (declared > content.limit()) return null;
      result[i] = content.slice(0, declared).order(ByteOrder.LITTLE_ENDIAN);
    }
    return result;
  }

  private static int number(JsonNode node) {
    return node.isIntegralNumber() && node.canConvertToInt() ? node.intValue() : -1;
  }

  private static int optional(JsonNode parent, String key, int fallback) {
    return parent.has(key) ? number(parent.path(key)) : fallback;
  }

  private static boolean hasSceneMesh(JsonNode doc) {
    var scenes = doc.path("scenes");
    var nodes = doc.path("nodes");
    if (!scenes.isArray() || !nodes.isArray()) return false;
    var roots = scenes.path(optional(doc, "scene", 0)).path("nodes");
    if (!roots.isArray()) return false;
    var pending = new ArrayDeque<Integer>();
    for (var root : roots) pending.add(number(root));
    boolean[] visited = new boolean[nodes.size()];
    boolean found = false;
    while (!pending.isEmpty()) {
      int index = pending.removeLast();
      if (index < 0 || index >= nodes.size() || visited[index]) return false;
      visited[index] = true;
      var node = nodes.get(index);
      if (node.has("mesh")) {
        int mesh = number(node.path("mesh"));
        if (mesh < 0 || mesh >= doc.path("meshes").size()) return false;
        found = true;
      }
      var children = node.path("children");
      if (!children.isMissingNode() && !children.isArray()) return false;
      for (var child : children) pending.add(number(child));
    }
    return found;
  }

  private static final class Geometry {
    private final JsonNode doc;
    private final ByteBuffer[] buffers;
    private final Map<Integer, Long> largestIndex = new HashMap<>();

    Geometry(JsonNode doc, ByteBuffer[] buffers) {
      this.doc = doc;
      this.buffers = buffers;
    }

    boolean meshesValid() {
      var meshes = doc.path("meshes");
      if (!meshes.isArray()
          || meshes.isEmpty()
          || !doc.path("accessors").isArray()
          || !doc.path("bufferViews").isArray()) return false;
      for (var mesh : meshes) {
        var primitives = mesh.path("primitives");
        if (!primitives.isArray() || primitives.isEmpty()) return false;
        for (var primitive : primitives) if (!primitiveValid(primitive)) return false;
      }
      return true;
    }

    private boolean primitiveValid(JsonNode primitive) {
      var attributes = primitive.path("attributes");
      var position = accessor(attributes.path("POSITION"));
      if (!"VEC3".equals(position.path("type").asText())) return false;
      int count = number(position.path("count"));
      for (var attribute : attributes.properties()) {
        var a = accessor(attribute.getValue());
        if (number(a.path("count")) != count || !hasData(a)) return false;
      }
      if (primitive.has("indices")) {
        var indices = accessor(primitive.path("indices"));
        if (!"SCALAR".equals(indices.path("type").asText())
            || indexBytes(indices) == 0
            || !hasData(indices)
            || largestIndex.computeIfAbsent(
                    number(primitive.path("indices")), ignored -> maxIndex(indices))
                >= count) return false;
        count = number(indices.path("count"));
      }
      return switch (optional(primitive, "mode", 4)) {
        case 0 -> count >= 1;
        case 1 -> count >= 2 && count % 2 == 0;
        case 2, 3 -> count >= 2;
        case 4 -> count >= 3 && count % 3 == 0;
        case 5, 6 -> count >= 3;
        default -> false;
      };
    }

    private JsonNode accessor(JsonNode index) {
      return doc.path("accessors").path(number(index));
    }

    private static int indexBytes(JsonNode field) {
      return switch (number(field.path("componentType"))) {
        case 5121 -> 1;
        case 5123 -> 2;
        case 5125 -> 4;
        default -> 0;
      };
    }

    private record IndexData(ByteBuffer bytes, int offset, int stride, int width) {
      long at(int i) {
        int pos = offset + i * stride;
        return switch (width) {
          case 1 -> Byte.toUnsignedInt(bytes.get(pos));
          case 2 -> Short.toUnsignedInt(bytes.getShort(pos));
          default -> Integer.toUnsignedLong(bytes.getInt(pos));
        };
      }
    }

    private IndexData indexData(JsonNode source, int width) {
      var view = doc.path("bufferViews").get(number(source.path("bufferView")));
      return new IndexData(
          buffers[number(view.path("buffer"))],
          optional(view, "byteOffset", 0) + optional(source, "byteOffset", 0),
          optional(view, "byteStride", width),
          width);
    }

    // Inspect stored indices only. A sparse accessor can omit its all-zero base.
    private long maxIndex(JsonNode accessor) {
      int count = number(accessor.path("count")), width = indexBytes(accessor);
      var sparse = accessor.path("sparse");
      int patches = optional(sparse, "count", 0);
      var keys = sparse.path("indices");
      var values = patches == 0 ? null : indexData(sparse.path("values"), width);
      var patchIndices = patches == 0 ? null : indexData(keys, indexBytes(keys));
      long maximum = 0;
      for (int i = 0; i < patches; i++) maximum = Math.max(maximum, values.at(i));
      if (accessor.has("bufferView")) {
        var base = indexData(accessor, width);
        int patch = 0;
        for (int i = 0; i < count; i++) {
          if (patch < patches && i == patchIndices.at(patch)) patch++;
          else maximum = Math.max(maximum, base.at(i));
        }
      }
      return maximum;
    }

    private boolean hasData(JsonNode a) {
      int lanes =
          switch (a.path("type").asText("")) {
            case "SCALAR" -> 1;
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4" -> 4;
            default -> 0;
          };
      int bytes =
          switch (number(a.path("componentType"))) {
            case 5120, 5121 -> 1;
            case 5122, 5123 -> 2;
            case 5125, 5126 -> 4;
            default -> 0;
          };
      int width = lanes * bytes;
      int count = number(a.path("count"));
      if (count < 1 || width == 0) return false;
      if (a.has("bufferView") && !fits(a, count, width, bytes, true)) return false;
      if (!a.has("sparse")) return a.has("bufferView");
      var sparse = a.path("sparse");
      int patches = number(sparse.path("count"));
      var indices = sparse.path("indices");
      if (patches < 1
          || patches > count
          || !fits(indices, patches, indexBytes(indices), indexBytes(indices), false)
          || !fits(sparse.path("values"), patches, width, bytes, false)) return false;
      var keys = indexData(indices, indexBytes(indices));
      long previous = -1;
      for (int i = 0; i < patches; i++) {
        long index = keys.at(i);
        if (index <= previous || index >= count) return false;
        previous = index;
      }
      return true;
    }

    private boolean fits(
        JsonNode source, int count, int width, int alignment, boolean interleaved) {
      var view = doc.path("bufferViews").path(number(source.path("bufferView")));
      int buffer = number(view.path("buffer"));
      int start = optional(view, "byteOffset", 0);
      int length = number(view.path("byteLength"));
      if (width < 1
          || buffer < 0
          || buffer >= buffers.length
          || start < 0
          || length <= 0
          || (long) start + length > buffers[buffer].limit()) return false;
      int offset = optional(source, "byteOffset", 0);
      int stride = optional(view, "byteStride", width);
      if (view.has("byteStride") && (!interleaved || stride < 4 || stride > 252 || stride % 4 != 0))
        return false;
      return offset >= 0
          && offset % alignment == 0
          && ((long) start + offset) % alignment == 0
          && stride >= width
          && offset + (long) (count - 1) * stride + width <= length;
    }
  }
}
