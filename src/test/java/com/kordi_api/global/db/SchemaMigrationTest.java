package com.kordi_api.global.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.kordi_api.quiz.entity.Difficulty;
import com.kordi_api.score.dto.ScoreResponse;
import com.kordi_api.support.MySqlContainerConfig;
import com.kordi_api.user.entity.OAuthProvider;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.repository.UserRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Flyway가 만든 스키마가 엔티티와 맞는지 본다. validate는 컬럼 존재·타입만 보므로, 같은 엔티티로 Hibernate가 직접 만들 DDL을 빈 DB에 올려
 * 테이블마다 SHOW CREATE TABLE(인덱스·유니크·FK·이름까지)을 비교한다. 시간 컬럼이 UTC로 저장되고 JSON에 Z가 붙는지도 함께 본다.
 */
@SpringBootTest(
    properties = {
      "jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      "spring.security.oauth2.client.registration.google.client-id=test",
      "spring.security.oauth2.client.registration.google.client-secret=test",
      // Hibernate writes the DDL it would create from the entities (no database action)
      "spring.jpa.properties.jakarta.persistence.schema-generation.scripts.action=create",
      "spring.jpa.properties.jakarta.persistence.schema-generation.scripts.create-target="
          + SchemaMigrationTest.HIBERNATE_DDL,
      // Keep composite primary keys in mapping order (owner/slot and kill/drop).
      // Hibernate's default storage-size sort reverses these MySQL index prefixes.
      "spring.jpa.properties.hibernate.column_ordering_strategy=legacy",
      "spring.jpa.properties.hibernate.hbm2ddl.delimiter=;",
      "spring.jpa.properties.hibernate.format_sql=false"
    })
@Import(MySqlContainerConfig.class)
class SchemaMigrationTest {

  static final String HIBERNATE_DDL = "build/hibernate-create.sql";
  private static final String REFERENCE_DB = "hibernate_reference";

  static {
    // Hibernate appends to the script target: start from an empty file on every run
    try {
      Files.deleteIfExists(Path.of(HIBERNATE_DDL));
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  @Autowired JdbcTemplate jdbc;
  @Autowired MySQLContainer mysql;
  @Autowired UserRepository userRepository;
  @Autowired JsonMapper jsonMapper;

  @Test
  void migrationsRunOnEmptyDatabase() {
    List<String> applied =
        jdbc.queryForList(
            "select version from flyway_schema_history where success = 1 order by installed_rank",
            String.class);
    assertThat(applied).startsWith("1", "2", "3");
    assertThat(jdbc.queryForObject("select count(*) from quiz_chords", Long.class)).isEqualTo(576L);
  }

  @Test
  void flywaySchemaEqualsWhatHibernateWouldCreate() throws Exception {
    try (Connection root = rootConnection();
        Statement st = root.createStatement()) {
      st.execute("drop database if exists " + REFERENCE_DB);
      st.execute("create database " + REFERENCE_DB);
      st.execute("use " + REFERENCE_DB);
      for (String sql : Files.readString(Path.of(HIBERNATE_DDL)).split(";")) {
        if (!sql.isBlank()) {
          st.execute(sql);
        }
      }
      Map<String, String> expected = showCreateTables(st, REFERENCE_DB);
      Map<String, String> actual = showCreateTables(st, mysql.getDatabaseName());
      actual.remove("flyway_schema_history");
      assertThat(actual).isEqualTo(expected);
    }
  }

  /**
   * 운영처럼 테이블은 있고 flyway_schema_history는 없는 DB: V1은 건너뛰고(baseline 1) V2부터 돈다. 운영 스키마는 V1 그대로이므로 V1
   * 파일로 만든다. V3가 시도 기록(scores)에서 유저·난이도별 최고 기록을 옮기는지도 본다.
   */
  @Test
  void existingDatabaseIsBaselinedAtVersionOne() throws Exception {
    String legacy = "legacy_prod_like";
    try (Connection root = rootConnection();
        Statement st = root.createStatement()) {
      st.execute("drop database if exists " + legacy);
      st.execute("create database " + legacy);
      st.execute("use " + legacy);
      String v1 =
          Files.readString(Path.of("src/main/resources/db/migration/V1__init_schema.sql"))
              .replaceAll("(?m)^--.*$", "");
      for (String sql : v1.split(";")) {
        if (!sql.isBlank()) {
          st.execute(sql);
        }
      }
      st.execute(
          "insert into quiz_chords (chord_key, chord_type, name, notes, difficulty)"
              + " values ('C', 'MAJOR', 'C', 'C,E,G', 'EASY')");
      st.execute(
          "insert into users (id, email, nickname, oauth_id, oauth_provider, role) values"
              + " (1, 'a@example.com', 'a', 'a', 'GOOGLE', 'USER'),"
              + " (2, 'b@example.com', 'b', 'b', 'GOOGLE', 'USER')");
      st.execute(
          "insert into scores"
              + " (id, created_at, user_id, difficulty, total_score, correct_count, total_count)"
              + " values"
              // user 1, EASY: best 300 reached twice -> the earlier one (id 2) counts
              + " (1, '2026-01-01 00:00:01', 1, 'EASY', 100, 1, 10),"
              + " (2, '2026-01-01 00:00:02', 1, 'EASY', 300, 2, 10),"
              + " (3, '2026-01-01 00:00:03', 1, 'EASY', 300, 3, 10),"
              // user 1, MEDIUM: only empty games -> not on the board
              + " (4, '2026-01-01 00:00:04', 1, 'MEDIUM', 0, 0, 10),"
              // user 2, EASY and HARD
              + " (5, '2026-01-01 00:00:05', 2, 'EASY', 250, 2, 10),"
              + " (6, '2026-01-01 00:00:06', 2, 'HARD', 50, 1, 10),"
              + " (7, '2026-01-01 00:00:07', 2, 'HARD', 180, 1, 10)");
    }
    String url = "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306) + "/" + legacy;
    Flyway.configure()
        .dataSource(url, "root", mysql.getPassword())
        .baselineOnMigrate(true)
        .baselineVersion("1")
        .load()
        .migrate();
    try (Connection root = rootConnection();
        Statement st = root.createStatement();
        ResultSet rs =
            st.executeQuery(
                "select version, type from "
                    + legacy
                    + ".flyway_schema_history order by installed_rank")) {
      List<String> history = new ArrayList<>();
      while (rs.next()) {
        history.add(rs.getString(1) + ":" + rs.getString(2));
      }
      assertThat(history).startsWith("1:BASELINE", "2:SQL", "3:SQL");
    }
    // Neither legacy user has a character appearance or harbor ledger.
    try (Connection root = rootConnection();
        Statement st = root.createStatement()) {
      st.execute("use " + legacy);
      try (ResultSet rs =
          st.executeQuery(
              """
          SELECT i.user_id FROM user_items i
          JOIN user_equipment e ON e.user_id = i.user_id AND e.user_item_id = i.id
          JOIN item_history h ON h.user_id = i.user_id AND h.item_code = i.item_code
          WHERE i.item_code = 'cadence' AND i.quantity = 1 AND e.slot = 'WEAPON'
            AND h.event_key = 'starter:cadence' AND h.quantity_delta = 1
          ORDER BY i.user_id
          """)) {
        List<Long> owners = new ArrayList<>();
        while (rs.next()) owners.add(rs.getLong(1));
        assertThat(owners).containsExactly(1L, 2L);
      }
    }
    try (Connection root = rootConnection();
        Statement st = root.createStatement();
        ResultSet rs = st.executeQuery("select count(*) from " + legacy + ".quiz_chords")) {
      rs.next();
      assertThat(rs.getLong(1)).isEqualTo(576L); // the existing row was kept, not duplicated
    }
    try (Connection root = rootConnection();
        Statement st = root.createStatement();
        ResultSet rs =
            st.executeQuery(
                "select user_id, difficulty, total_score, correct_count, total_count, achieved_at"
                    + " from "
                    + legacy
                    + ".quiz_best_scores order by difficulty, total_score desc, achieved_at")) {
      List<String> best = new ArrayList<>();
      while (rs.next()) {
        best.add(
            rs.getLong(1)
                + " "
                + rs.getString(2)
                + " "
                + rs.getInt(3)
                + " "
                + rs.getInt(4)
                + "/"
                + rs.getInt(5)
                + " "
                + rs.getObject(6, LocalDateTime.class));
      }
      assertThat(best)
          .containsExactly(
              "1 EASY 300 2/10 2026-01-01T00:00:02",
              "2 EASY 250 2/10 2026-01-01T00:00:05",
              "2 HARD 180 1/10 2026-01-01T00:00:07");
    }
    try (Connection root = rootConnection();
        Statement st = root.createStatement();
        ResultSet rs = st.executeQuery("select count(*) from " + legacy + ".scores")) {
      rs.next();
      assertThat(rs.getLong(1)).isEqualTo(7L); // the attempt history stays as it was
    }
  }

  @Test
  void timestampsAreStoredAsUtcAndSerializedWithZ() {
    User user =
        userRepository.saveAndFlush(
            User.builder()
                .email("utc@example.com")
                .nickname("utc-check")
                .oauthProvider(OAuthProvider.GOOGLE)
                .oauthId("utc-check")
                .build());
    Instant createdAt = user.getCreatedAt();
    LocalDateTime stored =
        jdbc.queryForObject(
            "select created_at from users where id = ?", LocalDateTime.class, user.getId());
    // the column holds the UTC wall-clock, whatever the JVM's zone is. MySQL rounds the
    // fraction to microseconds (it doesn't truncate), so allow one microsecond either way —
    // a wrong zone would be off by hours, not micros
    assertThat(stored)
        .isCloseTo(
            LocalDateTime.ofInstant(createdAt, ZoneOffset.UTC), within(1, ChronoUnit.MICROS));
    assertThat(userRepository.findById(user.getId()).orElseThrow().getCreatedAt())
        .isCloseTo(createdAt, within(1, ChronoUnit.MICROS));

    String json =
        jsonMapper.writeValueAsString(
            new ScoreResponse(
                1L, Difficulty.EASY, 0, 0, 0, Instant.parse("2026-11-23T03:04:05.123456Z")));
    assertThat(json).contains("\"createdAt\":\"2026-11-23T03:04:05.123456Z\"");
  }

  @Test
  void migratesOwnedAndWornGearWithoutDuplicatingOrReEquippingIt() throws Exception {
    String database = "pre_gear";
    String url =
        "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306) + "/" + database;
    try (Connection root = rootConnection();
        Statement st = root.createStatement()) {
      st.execute("drop database if exists " + database);
      st.execute("create database " + database);
      st.execute("use " + database);
      Flyway.configure().dataSource(url, "root", mysql.getPassword()).target("15").load().migrate();
      st.execute(
          """
          INSERT INTO users (id,email,nickname,oauth_id,oauth_provider,role) VALUES
          (1,'one@example.test','one','one','GOOGLE','USER'),
          (2,'two@example.test','two','two','GOOGLE','USER'),
          (3,'three@example.test','three','three','GOOGLE','USER'),
          (4,'four@example.test','four','four','GOOGLE','USER')
          """);
      Flyway.configure()
          .dataSource(url, "root", mysql.getPassword())
          .target("15.1")
          .load()
          .migrate();
      st.execute(
          """
          INSERT INTO course_records(user_id,course,achieved_at,time_ms)
          VALUES (1,'NIGHT',UTC_TIMESTAMP(),1000), (1,'RUINS',UTC_TIMESTAMP(),1200)
          """);
      st.execute(
          """
          INSERT INTO character_unlocks(user_id,item) VALUES
          (1,'star-crown'),(1,'gold-necklace'),(1,'moon-whale'),(2,'moon-whale'),(2,'unknown')
          """);
      st.execute(
          """
          INSERT INTO character_appearances(user_id,body,face,hat,accessory,pet)
          VALUES (1,'cream','smile','star-crown','gold-necklace','moon-whale'),
                 (3,'mint','default','beret',null,'moon-whale')
          """);
      st.execute(
          """
          INSERT INTO harbor_ledgers (user_id,ledger) VALUES
          (1,'{"coins":71,"basket":{"clownfish":2},"wardrobe":{"owned":["tide-sailor","buoy-cap","pearl-collar","kelp-haori","unknown"],"look":{"garment":"tide-sailor","headwear":"buoy-cap","trinket":"pearl-collar"}}}'),
          (2,'{"wardrobe":{"owned":["tide-sailor"],"look":{}}}'),
          (3,'{"wardrobe":{"look":{"headwear":"tide-sailor","garment":"cloud-cape"}}}')
          """);
      var flyway =
          Flyway.configure().dataSource(url, "root", mysql.getPassword()).target("15.2").load();
      flyway.migrate();
      assertThat(flyway.migrate().migrationsExecuted).isZero();
      Map<Integer, List<String>> bags = new TreeMap<>(), wear = new TreeMap<>();
      try (ResultSet rs =
          st.executeQuery(
              """
          SELECT b.user_id, b.item_code, b.quantity, e.slot, h.quantity_delta, i.kind
          FROM user_items b
          JOIN items i ON i.code=b.item_code
          LEFT JOIN user_equipment e ON e.user_id=b.user_id AND e.user_item_id=b.id
          LEFT JOIN item_history h ON h.user_id=b.user_id AND h.item_code=b.item_code
          ORDER BY b.item_code
          """)) {
        while (rs.next()) {
          int user = rs.getInt("user_id");
          String code = rs.getString("item_code");
          assertThat(rs.getInt("quantity")).isOne();
          assertThat(rs.getInt("quantity_delta")).isOne();
          bags.computeIfAbsent(user, k -> new ArrayList<>()).add(code);
          if (rs.getString("slot") != null) {
            assertThat(rs.getString("slot")).isEqualTo(rs.getString("kind"));
            wear.computeIfAbsent(user, k -> new ArrayList<>()).add(code);
          }
        }
      }
      for (var bag : bags.values()) {
        assertThat(bag)
            .contains(
                "cadence", "beret", "headphones", "ribbon", "flower", "scarf", "bowtie", "glasses")
            .doesNotHaveDuplicates()
            .doesNotContain("unknown");
      }
      assertThat(bags.get(1)).hasSize(16).contains("flame-crown", "kelp-haori");
      assertThat(wear.get(1))
          .containsExactlyInAnyOrder(
              "cadence",
              "star-crown",
              "gold-necklace",
              "moon-whale",
              "buoy-cap",
              "pearl-collar",
              "tide-sailor");
      assertThat(bags.get(2)).hasSize(10).contains("moon-whale", "tide-sailor");
      assertThat(wear.get(2)).containsExactly("cadence");
      assertThat(bags.get(3)).hasSize(10).doesNotContain("tide-sailor");
      assertThat(wear.get(3))
          .containsExactlyInAnyOrder("cadence", "moon-whale", "beret", "cloud-cape");
      assertThat(bags.get(4)).hasSize(8);
      assertThat(wear.get(4)).containsExactly("cadence");
      try (var rs = st.executeQuery("SELECT ledger FROM harbor_ledgers WHERE user_id=1")) {
        assertThat(rs.next()).isTrue();
        var ledger = jsonMapper.readTree(rs.getString(1));
        assertThat(ledger.path("coins").asInt()).isEqualTo(71);
        assertThat(ledger.path("basket").path("clownfish").asInt()).isEqualTo(2);
      }
    }
  }

  @Test
  void migratesOnlyPositivePotionBalancesAndPreservesTheSharedVersion() throws Exception {
    String database = "pre_consumables";
    String url =
        "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306) + "/" + database;
    try (Connection root = rootConnection();
        Statement st = root.createStatement()) {
      st.execute("drop database if exists " + database);
      st.execute("create database " + database);
      st.execute("use " + database);
      Flyway.configure()
          .dataSource(url, "root", mysql.getPassword())
          .target("15.2")
          .load()
          .migrate();
      st.execute(
          """
          INSERT INTO users (id,email,nickname,oauth_id,oauth_provider,role) VALUES
          (1,'one@example.test','one','one','GOOGLE','USER'),
          (2,'two@example.test','two','two','GOOGLE','USER'),
          (3,'three@example.test','three','three','GOOGLE','USER'),
          (4,'four@example.test','four','four','GOOGLE','USER')
          """);
      st.execute(
          """
          INSERT INTO harbor_ledgers(user_id,ledger) VALUES
          (1,'{"coins":76,"potions":{"health":3,"focus":2,"version":7}}'),
          (2,'{"coins":45,"potions":{"health":0,"focus":0,"revival":9,"version":41}}'),
          (3,'{"basket":{"clownfish":2}}')
          """);
      var migrator =
          Flyway.configure().dataSource(url, "root", mysql.getPassword()).target("15.3").load();
      assertThat(migrator.migrate().migrationsExecuted).isOne();
      assertThat(migrator.migrate().migrationsExecuted).isZero();
      var balances = new TreeMap<String, Integer>();
      try (var rows =
          st.executeQuery(
              """
          SELECT b.user_id,b.item_code,b.quantity,h.quantity_delta,h.reason
          FROM user_items b LEFT JOIN item_history h ON b.user_id=h.user_id AND b.item_code=h.item_code
          """)) {
        while (rows.next()) {
          assertThat(rows.getString("reason")).isEqualTo("MIGRATION");
          assertThat(rows.getInt("quantity_delta")).isEqualTo(rows.getInt("quantity"));
          var key = rows.getLong("user_id") + "/" + rows.getString("item_code");
          assertThat(balances.put(key, rows.getInt("quantity"))).isNull();
        }
      }
      assertThat(balances)
          .containsExactlyInAnyOrderEntriesOf(
              Map.of("1/health-potion", 3, "1/focus-potion", 2, "2/revival-stone", 9));
      try (var rows = st.executeQuery("SELECT ledger FROM harbor_ledgers ORDER BY user_id")) {
        assertThat(rows.next()).isTrue();
        var first = jsonMapper.readTree(rows.getString(1));
        assertThat(first.path("potions").path("version").asLong()).isEqualTo(7);
        assertThat(first.path("coins").asInt()).isEqualTo(76);
        assertThat(rows.next()).isTrue();
        assertThat(jsonMapper.readTree(rows.getString(1)).path("potions").path("version").asLong())
            .isEqualTo(41);
        assertThat(rows.next()).isTrue();
        assertThat(jsonMapper.readTree(rows.getString(1)).path("basket").path("clownfish").asInt())
            .isEqualTo(2);
      }
    }
  }

  @Test
  void inventoryCheckComparesBothDirectionsAfterAllThreeMigrations() throws Exception {
    String database = "inventory_rehearsal";
    String url =
        "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306) + "/" + database;
    try (Connection root = rootConnection();
        Statement st = root.createStatement()) {
      st.execute("drop database if exists " + database);
      st.execute("create database " + database);
      st.execute("use " + database);
      Flyway.configure().dataSource(url, "root", mysql.getPassword()).target("15").load().migrate();
      st.execute(
          """
          INSERT INTO users (id,email,nickname,oauth_id,oauth_provider,role) VALUES
          (1,'one@example.test','one','one','GOOGLE','USER'),
          (2,'two@example.test','two','two','GOOGLE','USER'),
          (3,'three@example.test','three','three','GOOGLE','USER')
          """);
      st.execute(
          """
          INSERT INTO character_unlocks(user_id,item) VALUES
          (1,'star-crown'), (1,'moon-whale'), (2,'moon-whale')
          """);
      st.execute(
          """
          INSERT INTO course_records(user_id,course,achieved_at,time_ms) VALUES
          (1,'NIGHT',UTC_TIMESTAMP(),1000), (2,'RUINS',UTC_TIMESTAMP(),1100)
          """);
      st.execute(
          """
          INSERT INTO character_appearances(user_id,body,face,hat,accessory,pet)
          VALUES (1,'cream','smile','star-crown','gold-necklace','moon-whale')
          """);
      st.execute(
          """
          INSERT INTO harbor_ledgers(user_id,ledger) VALUES
          (1,'{"coins":28,"potions":{"health":3,"focus":2,"revival":1,"version":5},
               "wardrobe":{"owned":["buoy-cap","cloud-cape","pearl-collar"],
               "look":{"garment":"cloud-cape","headwear":"buoy-cap","trinket":"pearl-collar"}}}'),
          (2,'{"potions":{"health":0,"focus":2,"version":7},"wardrobe":{"owned":["kelp-haori"]}}')
          """);
      var migrator =
          Flyway.configure().dataSource(url, "root", mysql.getPassword()).target("15.3").load();
      assertThat(migrator.migrate().migrationsExecuted).isEqualTo(3);
      assertThat(inventoryIssues(root)).isEmpty();

      // Simulate loss, mis-equipping, an accidental grant and a damaged receipt in this fixture
      // only.
      st.execute("DELETE FROM user_items WHERE user_id=2 AND item_code='moon-whale'");
      st.execute("DELETE FROM user_equipment WHERE user_id=1 AND slot='HEADWEAR'");
      st.execute("UPDATE user_items SET quantity=2 WHERE user_id=1 AND item_code='revival-stone'");
      st.execute("DELETE FROM item_history WHERE user_id=3 AND item_code='cadence'");
      st.execute(
          "INSERT INTO user_items(user_id,item_code,quantity,acquired_at) VALUES(3,'moon-whale',1,UTC_TIMESTAMP())");
      st.execute("INSERT INTO character_unlocks(user_id,item) VALUES(2,'unknown')");
      st.execute("UPDATE character_appearances SET accessory='beret' WHERE user_id=1");
      assertThat(inventoryIssues(root))
          .containsExactlyInAnyOrder(
              "1/buoy-cap/EQUIPMENT",
              "1/beret/INVALID_LEGACY_SLOT",
              "1/gold-necklace/UNEXPECTED_ITEM",
              "2/moon-whale/MISSING_ITEM",
              "1/revival-stone/QUANTITY",
              "3/cadence/HISTORY",
              "3/moon-whale/UNEXPECTED_ITEM",
              "2/unknown/UNKNOWN_CODE");
    }
  }

  private List<String> inventoryIssues(Connection connection) throws Exception {
    String sql = Files.readString(Path.of("deploy/verify-inventory.sql"));
    List<String> issues = new ArrayList<>();
    connection.setReadOnly(true);
    try (Statement st = connection.createStatement();
        ResultSet rows = st.executeQuery(sql)) {
      while (rows.next()) {
        issues.add(
            rows.getLong("user_id")
                + "/"
                + rows.getString("item_code")
                + "/"
                + rows.getString("issue"));
      }
    } finally {
      connection.setReadOnly(false);
    }
    return issues;
  }

  private Connection rootConnection() throws Exception {
    String url = "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306) + "/";
    return DriverManager.getConnection(url, "root", mysql.getPassword());
  }

  private static Map<String, String> showCreateTables(Statement st, String db) throws Exception {
    List<String> tables = new ArrayList<>();
    try (ResultSet rs = st.executeQuery("show tables from " + db)) {
      while (rs.next()) {
        tables.add(rs.getString(1));
      }
    }
    Map<String, String> out = new TreeMap<>();
    for (String table : tables) {
      try (ResultSet rs = st.executeQuery("show create table " + db + "." + table)) {
        rs.next();
        out.put(table, normalize(rs.getString(2)));
      }
    }
    return out;
  }

  /**
   * Column order is not compared: Hibernate's create script orders columns differently from the
   * update-built tables production has, and the order changes nothing. Every column, key and
   * constraint definition (types, nullability, names) still has to match.
   */
  private static String normalize(String createTable) {
    String[] lines = createTable.replaceAll(" AUTO_INCREMENT=\\d+", "").split("\n");
    List<String> body = new ArrayList<>();
    for (int i = 1; i < lines.length - 1; i++) {
      body.add(lines[i].trim().replaceAll(",$", ""));
    }
    body.sort(null);
    return lines[0] + "\n" + String.join("\n", body) + "\n" + lines[lines.length - 1];
  }
}
