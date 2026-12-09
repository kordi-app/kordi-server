package com.kordi_api.admin;

import com.kordi_api.global.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/admin/studio/preview")
@RequiredArgsConstructor
public class AdminStudioController {
  static final int MAX_BYTES = 4 * 1024 * 1024;
  private static final String GLB = "model/gltf-binary";
  private static final Pattern FILENAME =
      Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} ._()-]{0,95}\\.glb", Pattern.CASE_INSENSITIVE);
  private static final Pattern REVISION =
      Pattern.compile("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}");
  private final JdbcTemplate jdbc;
  private final JsonMapper json;
  private final Clock clock;

  @GetMapping
  public ResponseEntity<ApiResponse<StudioState>> latest(Authentication authentication) {
    var preview =
        jdbc
            .query(
                """
                select revision, filename, octet_length(glb) as bytes, published_at
                from studio_preview where id = 1
                """,
                (row, index) ->
                    new Preview(
                        row.getString("revision"),
                        row.getString("filename"),
                        row.getInt("bytes"),
                        row.getTimestamp("published_at").toInstant()))
            .stream()
            .findFirst()
            .orElse(null);
    boolean root =
        authentication.getAuthorities().stream()
            .anyMatch(authority -> AdminSessions.ROOT_AUTHORITY.equals(authority.getAuthority()));
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(new StudioState(preview, root)));
  }

  @PostMapping(consumes = GLB)
  public ResponseEntity<ApiResponse<Preview>> upload(
      @RequestParam String file, HttpServletRequest request) throws IOException {
    if (!FILENAME.matcher(file).matches()) return ResponseEntity.badRequest().build();
    if (request.getContentLengthLong() > MAX_BYTES) {
      return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
    }
    byte[] bytes = request.getInputStream().readNBytes(MAX_BYTES + 1);
    if (bytes.length > MAX_BYTES)
      return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
    if (!isEmbeddedGlb(bytes, json)) return ResponseEntity.badRequest().build();

    String revision = UUID.randomUUID().toString();
    Instant published = clock.instant();
    jdbc.update(
        """
        insert into studio_preview (id, revision, filename, glb, published_at)
        values (1, ?, ?, ?, ?) as incoming
        on duplicate key update revision = incoming.revision, filename = incoming.filename,
          glb = incoming.glb, published_at = incoming.published_at
        """,
        revision,
        file,
        bytes,
        Timestamp.from(published));
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(new Preview(revision, file, bytes.length, published)));
  }

  @GetMapping("/{revision}")
  public ResponseEntity<byte[]> model(@PathVariable String revision) {
    if (!REVISION.matcher(revision).matches()) {
      return ResponseEntity.notFound().cacheControl(CacheControl.noStore()).build();
    }
    return jdbc
        .query(
            "select filename, glb from studio_preview where id = 1 and revision = ?",
            (row, index) ->
                ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.parseMediaType(GLB))
                    .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                            .filename(row.getString("filename"), StandardCharsets.UTF_8)
                            .build()
                            .toString())
                    .body(row.getBytes("glb")),
            revision)
        .stream()
        .findFirst()
        .orElseGet(() -> ResponseEntity.notFound().cacheControl(CacheControl.noStore()).build());
  }

  static boolean isEmbeddedGlb(byte[] bytes, JsonMapper json) {
    if (bytes.length < 20 || bytes.length > MAX_BYTES) return false;
    var header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    if (header.getInt() != 0x46546c67 || header.getInt() != 2 || header.getInt() != bytes.length) {
      return false;
    }
    int size = header.getInt();
    if (header.getInt() != 0x4e4f534a || size <= 0 || size % 4 != 0 || size > bytes.length - 20) {
      return false;
    }
    try {
      var scene = json.readTree(new String(bytes, 20, size, StandardCharsets.UTF_8));
      if (!"2.0".equals(scene.path("asset").path("version").asText())
          || !scene.path("meshes").isArray()
          || scene.path("meshes").isEmpty()) return false;
      for (String field : new String[] {"buffers", "images"}) {
        var values = scene.path(field);
        if (!values.isMissingNode() && !values.isArray()) return false;
        for (var item : values) {
          var uri = item.get("uri");
          if (uri != null && (!uri.isTextual() || !uri.asText().startsWith("data:"))) return false;
        }
      }
      return true;
    } catch (JacksonException error) {
      return false;
    }
  }

  public record Preview(String revision, String file, int bytes, Instant publishedAt) {}

  public record StudioState(Preview snapshot, boolean root) {}
}
