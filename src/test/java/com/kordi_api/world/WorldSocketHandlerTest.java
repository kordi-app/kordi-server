package com.kordi_api.world;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.kordi_api.character.dto.AppearanceDto;
import com.kordi_api.character.entity.CharacterCatalog;
import com.kordi_api.character.service.CharacterService;
import com.kordi_api.global.store.InMemoryExpiringStoreFactory;
import com.kordi_api.harbor.HarborLookChanged;
import com.kordi_api.harbor.HarborService;
import com.kordi_api.user.entity.User;
import com.kordi_api.user.repository.UserRepository;
import java.net.InetSocketAddress;
import java.net.URI;
import java.security.Principal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketExtension;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.SessionLimitExceededException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 실제 네트워크 없이 가짜 소켓으로 핸들러의 보내기·닫기·정리 동작을 확인한다. */
class WorldSocketHandlerTest {

  private final JsonMapper json = JsonMapper.builder().build();
  private final WorldLobby lobby = new WorldLobby();
  private final ConnectionLimiter limiter = new ConnectionLimiter();
  private final WorldTicketService tickets =
      new WorldTicketService(new InMemoryExpiringStoreFactory(Clock.systemUTC()));
  private final CharacterService characterService = mock(CharacterService.class);
  private final HarborService harborService = mock(HarborService.class);
  private final UserRepository userRepository = mock(UserRepository.class);
  private final GuestWorldVisits guestVisits = mock(GuestWorldVisits.class);
  private WorldSocketHandler handler;

  @BeforeEach
  void setUp() {
    handler =
        new WorldSocketHandler(
            lobby,
            new CourseTimer(),
            tickets,
            new WorldProgress(lobby, characterService),
            characterService,
            limiter,
            json,
            userRepository,
            harborService,
            guestVisits);
    handler.useSendExecutor(Runnable::run); // 보내기를 부른 자리에서 바로 (결정적)
    handler.start();
  }

  @Test
  void guestVisitIsRecordedOncePerAdmittedSocketAndIgnoredAfterAuthentication() throws Exception {
    var guest = connect("1.1.1.1", "guest");
    var member = connect("2.2.2.2", "member");
    var visit = java.util.UUID.randomUUID();
    var packet =
        new TextMessage(json.writeValueAsString(Map.of("t", "guestVisit", "visitId", visit)));
    assertThat(guest.last("welcome").path("guestVisits").asBoolean()).isTrue();
    handler.handleTextMessage(guest, new TextMessage("{\"t\":\"guestVisit\",\"visitId\":\"bad\"}"));
    handler.handleTextMessage(guest, packet);
    handler.handleTextMessage(guest, packet);
    handler.handleTextMessage(
        member,
        new TextMessage(
            json.writeValueAsString(Map.of("t", "auth", "ticket", tickets.issue(27L)))));
    handler.handleTextMessage(member, packet);
    var action = new TextMessage("{\"t\":\"guestAction\",\"kind\":\"cast\",\"detail\":\"north\"}");
    handler.handleTextMessage(guest, action);
    handler.handleTextMessage(guest, action);
    handler.handleTextMessage(member, action);
    for (String[] sample :
        new String[][] {
          {"wake", "pipes"}, {"warp", "tower"}, {"catch", "minnow"}, {"catch", "unknown"}
        }) {
      handler.handleTextMessage(
          guest,
          new TextMessage(
              json.writeValueAsString(
                  Map.of("t", "guestAction", "kind", sample[0], "detail", sample[1]))));
    }
    verify(guestVisits).event(visit, "wake", "hall", "pipes");
    verify(guestVisits).event(visit, "warp", "hall", "tower");
    verify(guestVisits).event(visit, "catch", "hall", "minnow");
    verify(guestVisits).enter(visit, "hall");
    verify(guestVisits).event(visit, "cast", "hall", "north");
    verifyNoMoreInteractions(guestVisits);
  }

  @Test
  void harborLookIsVerifiedForMembersAndReachesCurrentAndJoiningPeers() throws Exception {
    FakeSession observer = connect("1.1.1.1", "observer");
    FakeSession member = connect("2.2.2.2", "member");
    var original = Map.of("headwear", "buoy-cap");
    var equipped = Map.of("garment", "tide-sailor", "trinket", "moth-wings");
    given(harborService.look(27L)).willReturn(original);
    handler.handleTextMessage(
        member,
        new TextMessage(
            json.writeValueAsString(Map.of("t", "auth", "ticket", tickets.issue(27L)))));
    assertThat(observer.last("look").path("tailoring").path("headwear").asString())
        .isEqualTo("buoy-cap");

    // An authenticated socket cannot override the committed wardrobe with a guest packet.
    int prior = observer.count("look");
    handler.handleTextMessage(
        member,
        new TextMessage(
            json.writeValueAsString(
                Map.of("t", "tailor", "tailoring", Map.of("headwear", "orrery-halo")))));
    assertThat(observer.count("look")).isEqualTo(prior);

    handler.onHarborLookChanged(new HarborLookChanged(27L, equipped));
    assertThat(observer.last("look").path("tailoring").path("trinket").asString())
        .isEqualTo("moth-wings");
    FakeSession newcomer = connect("3.3.3.3", "new");
    boolean inWelcome = false;
    for (JsonNode peer : newcomer.last("welcome").path("players")) {
      if (peer.path("id").asString().equals(idOf(member))) {
        inWelcome = peer.path("tailoring").path("garment").asString().equals("tide-sailor");
      }
    }
    assertThat(inWelcome).isTrue();
    handler.onHarborLookChanged(new HarborLookChanged(27L, Map.of()));
    assertThat(observer.last("look").path("tailoring").size()).isZero();
  }

  @Test
  void guestFittingsAreNeverPublished() throws Exception {
    FakeSession observer = connect("1.1.1.1", "observer");
    FakeSession guest = connect("2.2.2.2", "guest");
    assertThat(observer.last("welcome").has("tailorSync")).isFalse();
    handler.handleTextMessage(
        guest,
        new TextMessage(
            json.writeValueAsString(
                Map.of("t", "tailor", "tailoring", Map.of("garment", "buoy-cap")))));
    assertThat(observer.count("look")).isZero();
    handler.handleTextMessage(
        guest,
        new TextMessage(
            json.writeValueAsString(
                Map.of("t", "tailor", "tailoring", Map.of("trinket", "pearl-collar")))));
    assertThat(observer.count("look")).isZero();
    handler.afterConnectionClosed(guest, CloseStatus.NORMAL);
    assertThat(connect("2.2.2.2", "guest").last("welcome").path("players").toString())
        .doesNotContain("pearl-collar");
  }

  @AfterEach
  void tearDown() {
    handler.useSendExecutor(Runnable::run);
  }

  @Test
  void 버퍼_한도_초과로_전송이_실패한_소켓만_닫히고_자리와_IP몫이_반납되며_퇴장이_알려진다() throws Exception {
    FakeSession alice = connect("1.1.1.1", "alice");
    FakeSession slow = connect("2.2.2.2", "slow");
    slow.failWith = new SessionLimitExceededException("buffer", CloseStatus.SESSION_NOT_RELIABLE);
    String slowId = idOf(slow);

    // 느린 소켓에게도 가는 방송이 예외를 던지지 않고, 다른 사람은 계속 받는다
    lobby.move(idOf(alice), new WorldMove(1.0, 0.0, 0.0, 0.0, null, null), 1_000);
    handler.flushMoves();

    assertThat(slow.closedWith).isNotNull();
    assertThat(lobby.totalPlayers()).isEqualTo(1);
    assertThat(alice.types()).contains("moves", "leave");
    assertThat(alice.last("leave").path("id").asString()).isEqualTo(slowId);

    // IP 몫이 반납되어 같은 IP로 정원까지 다시 들어올 수 있다
    for (int i = 0; i < ConnectionLimiter.MAX_PER_IP; i++) {
      assertThat(limiter.tryAcquire("2.2.2.2")).isTrue();
    }
    assertThat(limiter.tryAcquire("2.2.2.2")).isFalse();

    // 컨테이너가 나중에 닫힘을 알려도 두 번 정리하지 않는다
    int leaves = alice.count("leave");
    handler.afterConnectionClosed(slow, CloseStatus.SESSION_NOT_RELIABLE);
    assertThat(alice.count("leave")).isEqualTo(leaves);
  }

  @Test
  void 받지_않는_클라이언트가_있어도_이동_묶음_타이머는_막히지_않는다() throws Exception {
    ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    handler.useSendExecutor(executor);
    try {
      FakeSession alice = connect("1.1.1.1", "alice");
      FakeSession stuck = connect("2.2.2.2", "stuck");
      awaitType(alice, "welcome");
      stuck.block = new CountDownLatch(1);

      String a = idOf(alice);
      long started = System.nanoTime();
      for (int i = 0; i < 20; i++) {
        lobby.move(a, new WorldMove((double) i, 0.0, 0.0, 0.0, null, null), 1_000 + i * 100L);
        handler.flushMoves();
      }
      long tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

      assertThat(tookMs).isLessThan(1_000);
      awaitCount(alice, "moves", 20);
      stuck.block.countDown();
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void 너무_많이_밀린_소켓은_닫히고_정리된다() throws Exception {
    FakeSession alice = connect("1.1.1.1", "alice");
    // 보내기 작업이 한 번도 돌지 못한 채(받지 않는 클라이언트) 쌓이기만 하는 상황
    List<Runnable> parked = new CopyOnWriteArrayList<>();
    handler.useSendExecutor(parked::add);
    FakeSession stuck = connect("2.2.2.2", "stuck");

    // 접속자 수 알림(5초마다 모두에게)만으로도 몇 분이면 한도를 넘는다
    for (int i = 0; i < 2_000 && lobby.totalPlayers() == 2; i++) {
      handler.broadcastOnlineCount();
    }
    // 자리는 곧바로 비우고, 닫기(네트워크 쓰기)는 보내기 실행기에 맡겨져 있다
    assertThat(lobby.totalPlayers()).isEqualTo(1);
    parked.forEach(Runnable::run);

    assertThat(stuck.closedWith).isNotNull();
    assertThat(stuck.closedWith.getCode()).isEqualTo(CloseStatus.SESSION_NOT_RELIABLE.getCode());
    assertThat(lobby.totalPlayers()).isEqualTo(1);
    assertThat(alice.closedWith).isNull();
  }

  @Test
  void 입장권으로_로그인을_밝히면_이름이_DB_닉네임으로_바뀌어_채널에_알려진다() throws Exception {
    FakeSession alice = connect("1.1.1.1", "alice");
    FakeSession faker = connect("2.2.2.2", "alice");
    User user = User.builder().nickname("진짜닉네임이아주아주긴이름").build();
    given(userRepository.findById(7L)).willReturn(Optional.of(user));
    given(characterService.get(anyLong()))
        .willReturn(
            new CharacterService.Profile(
                new AppearanceDto("cat", null, "smile", null, null), List.of()));

    String ticket = tickets.issue(7L);
    handler.handleTextMessage(
        faker, new TextMessage("{\"t\":\"auth\",\"ticket\":\"" + ticket + "\"}"));

    JsonNode look = alice.last("look");
    assertThat(look.path("id").asString()).isEqualTo(idOf(faker));
    assertThat(look.path("name").asString()).isEqualTo("진짜닉네임이아주아주긴이");
    assertThat(look.path("look").path("body").asString()).isEqualTo("cat");
    assertThat(faker.last("look").path("name").asString()).isEqualTo("진짜닉네임이아주아주긴이");
    assertThat(lobby.playersIn(new WorldLobby.ChannelKey("hall", 1)))
        .filteredOn(p -> p.id().equals(idOf(faker)))
        .singleElement()
        .extracting(WorldPlayer::name)
        .isEqualTo("진짜닉네임이아주아주긴이");
  }

  @Test
  void verifiedTakeoverRemovesTheOldPlayerBeforeAnnouncingTheNewOne() throws Exception {
    FakeSession observer = connect("1.1.1.1", "same");
    FakeSession desktop = connect("1.1.1.1", "same"); // welcome-first client
    authenticate(desktop, 7L);
    String oldId = idOf(desktop);

    FakeSession phone = awaitingMember("2.2.2.2");
    assertThat(phone.sent).isEmpty();
    assertThat(lobby.totalPlayers()).isEqualTo(2);
    assertThat(observer.count("join")).isOne();
    authenticate(phone, 7L);

    assertThat(desktop.closedWith.getCode()).isEqualTo(1013);
    assertThat(desktop.closedWith.getReason()).isEqualTo("replaced");
    assertThat(observer.types()).containsSubsequence("join", "leave", "join", "look");
    assertThat(observer.last("leave").path("id").asString()).isEqualTo(oldId);
    assertThat(observer.last("join").path("p").path("id").asString()).isEqualTo(idOf(phone));
    assertThat(phone.last("welcome").path("players").size()).isEqualTo(2);
    assertThat(lobby.playersIn(new WorldLobby.ChannelKey("hall", 1)))
        .extracting(WorldPlayer::id)
        .containsExactlyInAnyOrder(idOf(observer), idOf(phone));

    handler.afterConnectionClosed(desktop, CloseStatus.NORMAL);
    handler.handleTextMessage(desktop, new TextMessage("{\"t\":\"ping\"}"));
    assertThat(desktop.count("clock")).isZero();
    assertThat(observer.count("leave")).isOne();
    FakeSession next = connectLounge("3.3.3.3", "same", 3);
    authenticate(next, 7L);
    assertThat(phone.closedWith.getReason()).isEqualTo("replaced");
    assertThat(lobby.playersPerRegion()).containsEntry("hall", 1).containsEntry("lounge", 1);
  }

  @Test
  void onlyValidTicketsForTheSameUserCanTakeOver() throws Exception {
    FakeSession first = connect("1.1.1.1", "same");
    FakeSession second = connect("1.1.1.1", "same");
    authenticate(first, 1L);
    authenticate(second, 2L);
    authenticate(second, 1L); // a live socket cannot change identity
    FakeSession invalid = awaitingMember("1.1.1.1");
    handler.handleTextMessage(invalid, new TextMessage("{\"t\":\"auth\",\"ticket\":\"bad\"}"));
    assertThat(invalid.isOpen()).isFalse();
    assertThat(first.isOpen()).isTrue();
    assertThat(second.isOpen()).isTrue();
    assertThat(lobby.totalPlayers()).isEqualTo(2);
  }

  @Test
  void waitingForATicketDoesNotOccupyASeatOrSurviveTheIdleSweep() throws Exception {
    FakeSession pending = awaitingMember("1.1.1.1");
    pending.getAttributes().put("connectedAt", System.currentTimeMillis() - 60_000);
    handler.handleTextMessage(pending, new TextMessage("{\"t\":\"ping\"}"));
    handler.closeIdleSessions();
    assertThat(pending.isOpen()).isFalse();
    assertThat(pending.getAttributes()).doesNotContainKey("clientIp");
    assertThat(lobby.totalPlayers()).isZero();
  }

  @Test
  void concurrentTicketsLeaveOnlyOnePlayer() throws Exception {
    FakeSession a = awaitingMember("1.1.1.1");
    FakeSession b = awaitingMember("2.2.2.2");
    var start = new CountDownLatch(1);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var first =
          executor.submit(
              () -> {
                start.await();
                authenticate(a, 5L);
                return null;
              });
      var second =
          executor.submit(
              () -> {
                start.await();
                authenticate(b, 5L);
                return null;
              });
      start.countDown();
      first.get(5, TimeUnit.SECONDS);
      second.get(5, TimeUnit.SECONDS);
    }
    assertThat(List.of(a, b)).filteredOn(FakeSession::isOpen).hasSize(1);
    assertThat(lobby.totalPlayers()).isOne();
    assertThat(lobby.playersIn(new WorldLobby.ChannelKey("hall", 1)))
        .extracting(WorldPlayer::id)
        .containsExactly(idOf(a.isOpen() ? a : b));
  }

  private FakeSession awaitingMember(String ip) throws Exception {
    FakeSession session = new FakeSession(ip, "same", 3);
    session.member = true;
    handler.afterConnectionEstablished(session);
    return session;
  }

  private void authenticate(FakeSession session, long userId) {
    handler.handleTextMessage(
        session,
        new TextMessage(
            json.writeValueAsString(Map.of("t", "auth", "ticket", tickets.issue(userId)))));
  }

  @Test
  void 가짜_입장권이면_이름이_바뀌지_않는다() throws Exception {
    FakeSession alice = connect("1.1.1.1", "alice");
    handler.handleTextMessage(alice, new TextMessage("{\"t\":\"auth\",\"ticket\":\"nope\"}"));
    assertThat(alice.types()).doesNotContain("look");
  }

  @Test
  void 핑을_보내면_유휴로_닫히지_않는다() throws Exception {
    FakeSession pinger = connect("1.1.1.1", "pinger");
    FakeSession silent = connect("2.2.2.2", "silent");
    long now = System.currentTimeMillis();
    // 둘 다 접속한 지 한참 지났고 마지막 메시지도 오래전
    for (FakeSession s : List.of(pinger, silent)) {
      s.getAttributes().put("connectedAt", now - 10 * 60_000);
      s.getAttributes().put("lastSeen", now - WorldSocketHandler.IDLE_TIMEOUT_MS - 1_000);
    }
    String silentId = idOf(silent);
    handler.handleTextMessage(pinger, new TextMessage("{\"t\":\"ping\"}"));

    handler.closeIdleSessions();

    assertThat(pinger.closedWith).isNull();
    assertThat(silent.closedWith).isNotNull();
    assertThat(lobby.totalPlayers()).isEqualTo(1);
    assertThat(pinger.last("leave").path("id").asString()).isEqualTo(silentId);
  }

  @Test
  void 멈출_때_모든_소켓을_1001로_닫고_새_접속은_받지_않는다() throws Exception {
    FakeSession alice = connect("1.1.1.1", "alice");
    FakeSession bob = connect("2.2.2.2", "bob");

    handler.stop();

    assertThat(alice.closedWith.getCode()).isEqualTo(CloseStatus.GOING_AWAY.getCode());
    assertThat(bob.closedWith.getCode()).isEqualTo(CloseStatus.GOING_AWAY.getCode());
    FakeSession late = connect("3.3.3.3", "late");
    assertThat(late.closedWith.getCode()).isEqualTo(CloseStatus.GOING_AWAY.getCode());
    assertThat(handler.isRunning()).isFalse();
  }

  @Test
  void liftIsSharedByTheChannelEvenAfterTheRiderLeaves() throws Exception {
    var rider = connect("1.1.1.1", "rider");
    var peer = connect("2.2.2.2", "peer");
    var elsewhere = connectLounge("3.3.3.3", "other", 3);
    assertThat(peer.last("welcome").path("lift").path("toTop").asBoolean()).isTrue();
    assertThat(elsewhere.last("welcome").has("lift")).isFalse();
    var request = new TextMessage("{\"t\":\"lift\",\"startedAt\":0}");
    handler.handleTextMessage(rider, request);
    assertThat(peer.count("lift")).isZero();
    lobby.move(idOf(rider), new WorldMove(-70.0, 15.25, -43.0, 0.0, null, null), 1000);
    handler.handleTextMessage(rider, request);
    var trip = peer.last("lift").path("lift");
    assertThat(trip.path("startedAt").asLong()).isPositive();
    assertThat(trip.path("toTop").asBoolean()).isFalse();
    assertThat(rider.last("lift").path("lift")).isEqualTo(trip);
    assertThat(elsewhere.count("lift")).isZero();
    handler.afterConnectionClosed(rider, CloseStatus.NORMAL);
    handler.afterConnectionClosed(peer, CloseStatus.NORMAL);
    var late = connect("4.4.4.4", "late");
    assertThat(late.last("welcome").path("lift")).isEqualTo(trip);
  }

  @Test
  void 찬_공은_같은_채널에_전해지고_나중에_온_사람은_입장할_때_받는다() throws Exception {
    FakeSession alice = connectLounge("1.1.1.1", "alice", 2);
    FakeSession bob = connectLounge("2.2.2.2", "bob", null);
    handler.handleTextMessage(
        alice, new TextMessage("{\"x\":3,\"y\":0,\"z\":0,\"h\":0,\"m\":null,\"e\":null}"));

    handler.handleTextMessage(
        alice,
        new TextMessage(
            "{\"t\":\"ball\",\"i\":0,\"x\":3.5,\"y\":0.6,\"z\":0.2,\"vx\":4,\"vy\":2,\"vz\":0}"));

    awaitType(bob, "ball");
    JsonNode kick = bob.last("ball");
    assertThat(kick.path("x").asDouble()).isEqualTo(3.5);
    assertThat(kick.path("vx").asDouble()).isEqualTo(4.0);
    assertThat(kick.path("by").asString()).isEqualTo(idOf(alice));
    // 찬 사람도 같은 소식을 받는다: 거의 동시에 찬 공도 모두 서버가 받은 순서대로 맞춘다
    assertThat(alice.last("ball").path("by").asString()).isEqualTo(idOf(alice));

    FakeSession late = connectLounge("3.3.3.3", "late", null);
    JsonNode balls = late.last("welcome").path("balls");
    assertThat(balls).hasSize(1);
    assertThat(balls.get(0).path("x").asDouble()).isEqualTo(3.5);
    assertThat(balls.get(0).has("age")).isTrue();
  }

  @Test
  void 목걸이를_달라는_알림에는_이유와_함께_답한다() throws Exception {
    FakeSession guest = connect("1.1.1.1", "guest");

    handler.handleTextMessage(guest, new TextMessage("{\"t\":\"cave\"}"));

    JsonNode reply = guest.last("cave");
    assertThat(reply.path("ok").asBoolean()).isFalse();
    assertThat(reply.path("reason").asString()).isEqualTo("guest");
    assertThat(reply.path("retry").asBoolean()).isFalse();
  }

  @Test
  void necklaceIsGrantedOnceOnReachingTheAltarWithoutWaiting() throws Exception {
    FakeSession member = new FakeSession("1.1.1.1", "walker", 3);
    member.region = "cave";
    handler.afterConnectionEstablished(member);
    handler.handleTextMessage(
        member,
        new TextMessage(
            json.writeValueAsString(Map.of("t", "auth", "ticket", tickets.issue(19L)))));
    String id = idOf(member);
    lobby.dress(id, new WorldLook("cream", CharacterCatalog.COSMIC_CROWN, "default", null, null));

    // Cover the normal route from the cave entrance through the bridge checkpoint.
    for (int step = 0; step <= 133; step++) {
      double z = 4 - step * 0.4;
      double y = z < -49 ? 0.6 : 0;
      assertThat(lobby.move(id, new WorldMove(0.0, y, z, 0.0, null, null), 100 * step)).isTrue();
    }

    var claim = new TextMessage("{\"t\":\"cave\"}");
    handler.handleTextMessage(member, claim);
    assertThat(member.last("cave").path("reason").asString()).isEqualTo("altar");
    assertThat(member.last("cave").path("retry").asBoolean()).isTrue();
    assertThat(member.count("item")).isZero();

    // The first reach on the next step is enough, even on a newly connected socket.
    assertThat(lobby.move(id, new WorldMove(0.0, 0.9, -49.55, 0.0, null, null), 13_400)).isTrue();
    given(characterService.grantReward(19L, CharacterCatalog.GOLD_NECKLACE)).willReturn(true);
    handler.handleTextMessage(member, claim);
    assertThat(member.last("cave").path("ok").asBoolean()).isTrue();
    assertThat(member.last("item").path("item").asString())
        .isEqualTo(CharacterCatalog.GOLD_NECKLACE);

    handler.handleTextMessage(member, claim);
    assertThat(member.last("cave").path("ok").asBoolean()).isTrue();
    assertThat(member.count("item")).isEqualTo(1);
    verify(characterService).grantReward(19L, CharacterCatalog.GOLD_NECKLACE);
  }

  @Test
  void 버전을_알리지_않은_옛_클라이언트에게는_자기_공_소식을_돌려주지_않는다() throws Exception {
    FakeSession old = connectLounge("1.1.1.1", "old", null);
    FakeSession bob = connectLounge("2.2.2.2", "bob", 2);
    handler.handleTextMessage(
        old, new TextMessage("{\"x\":3,\"y\":0,\"z\":0,\"h\":0,\"m\":null,\"e\":null}"));

    handler.handleTextMessage(
        old,
        new TextMessage(
            "{\"t\":\"ball\",\"i\":0,\"x\":3.5,\"y\":0.6,\"z\":0.2,\"vx\":4,\"vy\":2,\"vz\":0}"));

    awaitType(bob, "ball");
    assertThat(old.count("ball")).isZero();
    assertThat(old.last("welcome").path("v").asInt())
        .isEqualTo(WorldSocketHandler.PROTOCOL_VERSION);
  }

  @Test
  void 알린_버전은_숫자가_아니면_옛_클라이언트로_본다() {
    assertThat(WorldSocketHandler.protocolOf(null)).isEqualTo(1);
    assertThat(WorldSocketHandler.protocolOf("x")).isEqualTo(1);
    assertThat(WorldSocketHandler.protocolOf("2")).isEqualTo(2);
  }

  @Test
  void orderedMusicBoxWalkAndHopGrantOnceAndRepeatConfirmsOwnership() throws Exception {
    FakeSession player = new FakeSession("1.1.1.1", "walker", 3);
    player.region = "musicbox";
    handler.afterConnectionEstablished(player);
    String id = idOf(player);
    var claim = new TextMessage("{\"t\":\"musicbox\"}");
    handler.handleTextMessage(player, claim);
    assertThat(player.last("musicbox").path("reason").asString()).isEqualTo("guest");
    handler.handleTextMessage(
        player,
        new TextMessage(
            json.writeValueAsString(Map.of("t", "auth", "ticket", tickets.issue(19L)))));
    MusicBoxWalk walk = new MusicBoxWalk(lobby, id);
    walk.enter();
    // One note cannot be duplicated by waiting or sending more positions on the same tooth.
    walk.tooth(0);
    walk.tooth(0);
    walk.tooth(1);
    walk.tooth(0); // walk off and back for the repeated first note
    walk.tooth(1);
    walk.tooth(2);
    walk.tooth(3);
    walk.tooth(4);
    walk.tooth(4);
    walk.tooth(5); // neither standing still nor playing the wrong note advances it
    handler.handleTextMessage(player, claim);
    assertThat(player.last("musicbox").path("reason").asString()).isEqualTo("tune");
    walk.tooth(4);
    walk.tooth(5);
    walk.hop(5);
    walk.tooth(4);
    given(characterService.grantReward(19L, CharacterCatalog.MUSICBOX_BROOCH)).willReturn(true);
    handler.handleTextMessage(player, claim);
    assertThat(player.last("musicbox").path("reason").asString()).isEqualTo("granted");
    assertThat(player.last("item").path("item").asString())
        .isEqualTo(CharacterCatalog.MUSICBOX_BROOCH);
    handler.handleTextMessage(player, claim);
    assertThat(player.last("musicbox").path("reason").asString()).isEqualTo("owned");
    assertThat(player.types().stream().filter("item"::equals)).hasSize(1);
    verify(characterService).grantReward(19L, CharacterCatalog.MUSICBOX_BROOCH);
  }

  @Test
  void musicBoxNeedsANormalEntryAndAReachableWalk() {
    String shortcut = lobby.join("musicbox", "shortcut").orElseThrow().player().id();
    MusicBoxWalk walk = new MusicBoxWalk(lobby, shortcut);
    walk.move(0, 0, 7.6);
    walk.tooth(0);
    assertThat(lobby.journeyClean(shortcut)).isFalse();
    String midVisit = lobby.join("musicbox", "reconnect").orElseThrow().player().id();
    new MusicBoxWalk(lobby, midVisit).tooth(0);
    assertThat(lobby.journeyClean(midVisit)).isFalse();
  }

  @Test
  void musicBoxFootprintMatchesGroundedOverlapAndExcludesAirAndBase() {
    var box = WorldContract.RULES.musicBox();
    assertThat(box.toothAt(new WorldPlayer("a", "a", -4.88, 0.5, -4, 0, null, null, null)))
        .isEqualTo(0);
    assertThat(box.toothAt(new WorldPlayer("a", "a", -4.73, 0.5, -4, 0, null, null, null)))
        .isEqualTo(1);
    assertThat(box.toothAt(new WorldPlayer("a", "a", -5.6, 0.28, -4, 0, null, null, null)))
        .isNegative();
    assertThat(box.toothAt(new WorldPlayer("a", "a", -5.6, 1.2, -4, 0, null, null, null)))
        .isNegative();
    assertThat(box.toothAt(new WorldPlayer("a", "a", -5.6, 0.5, -8, 0, null, null, null)))
        .isNegative();
  }

  private static final class MusicBoxWalk {
    final WorldLobby lobby;
    final String id;
    long time;

    MusicBoxWalk(WorldLobby lobby, String id) {
      this.lobby = lobby;
      this.id = id;
    }

    void move(double x, double y, double z) {
      time += 400;
      assertThat(lobby.move(id, new WorldMove(x, y, z, 0.0, null, null), time)).isTrue();
    }

    void enter() {
      move(0, 0, 7.6);
      for (double x = -1.4; x >= -5.6; x -= 1.4) move(x, 0, 7.6);
      for (double z = 6.4; z > -1; z -= 1.4) move(-5.6, 0, z);
      move(-5.6, 0.28, -1.3);
      move(-5.6, 0.45, -2.4);
    }

    void tooth(int i) {
      move((i - 3.5) * 1.6, 0.5, -4);
    }

    void hop(int i) {
      move((i - 3.5) * 1.6, 1.3, -4);
      tooth(i);
    }
  }

  // --- helpers ---

  @Test
  void shorelineCastHasBoundedChannelOnlyEffectsAndReplaysWhileActive() throws Exception {
    FakeSession angler = connect("4.3.2.1", "angler");
    FakeSession observer = connect("4.3.2.2", "observer");
    var cast =
        new TextMessage("{\"t\":\"fishFx\",\"phase\":\"cast\",\"wait\":2500,\"window\":1800}");
    var reel = new TextMessage("{\"t\":\"fishFx\",\"phase\":\"reel\"}");
    handler.handleTextMessage(angler, cast);
    assertThat(observer.count("fishFx")).isZero();
    lobby.move(idOf(angler), new WorldMove(5.0, 0.0, -77.0, Math.PI, null, null), 1000);
    handler.handleTextMessage(angler, reel);
    handler.handleTextMessage(
        angler,
        new TextMessage("{\"t\":\"fishFx\",\"phase\":\"cast\",\"wait\":90000,\"window\":1800}"));
    assertThat(observer.count("fishFx")).isZero();
    handler.handleTextMessage(angler, cast);
    handler.handleTextMessage(angler, cast);
    awaitCount(observer, "fishFx", 1);
    assertThat(observer.last("fishFx").path("id").asString()).isEqualTo(idOf(angler));
    assertThat(observer.last("fishFx").path("window").asInt()).isEqualTo(1800);
    FakeSession newcomer = connect("4.3.2.3", "newcomer");
    awaitType(newcomer, "fishFx");
    assertThat(newcomer.last("fishFx").path("resumed").asBoolean()).isTrue();
    handler.handleTextMessage(angler, reel);
    handler.handleTextMessage(angler, reel);
    awaitCount(observer, "fishFx", 2);
    assertThat(observer.last("fishFx").path("phase").asString()).isEqualTo("reel");
    assertThat(angler.count("fishFx")).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"meadow", "pasture"})
  void huntingFieldsRequireARedeemedTicketBeforeJoining(String region) throws Exception {
    var guest = new FakeSession("1.1.1.1", "guest", 3);
    guest.region = region;
    handler.afterConnectionEstablished(guest);
    assertThat(guest.closedWith.getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
    assertThat(guest.types()).doesNotContain("welcome");

    var invalid = new FakeSession("2.2.2.2", "invalid", 3);
    invalid.region = region;
    invalid.member = true;
    handler.afterConnectionEstablished(invalid);
    handler.handleTextMessage(invalid, new TextMessage("{\"t\":\"auth\",\"ticket\":\"bad\"}"));
    assertThat(invalid.isOpen()).isFalse();
    assertThat(invalid.types()).doesNotContain("welcome");

    var member = new FakeSession("3.3.3.3", "member", 3);
    member.region = region;
    member.member = true;
    handler.afterConnectionEstablished(member);
    assertThat(lobby.totalPlayers()).isZero();
    authenticate(member, 91L);
    assertThat(member.last("welcome").path("region").asString()).isEqualTo(region);
    assertThat(lobby.totalPlayers()).isOne();
  }

  private FakeSession enterRegion(String ip, String region, long userId) throws Exception {
    var socket = new FakeSession(ip, "hunter", WorldContract.RULES.protocol());
    socket.member = true;
    socket.region = region;
    handler.afterConnectionEstablished(socket);
    authenticate(socket, userId);
    return socket;
  }

  @ParameterizedTest
  @ValueSource(strings = {"meadow", "pasture"})
  void twoMembersAtTheSameSpotAreAloneUntilTheyReturnToYeoul(String region) throws Exception {
    var first = enterRegion("1.1.1.1", region, 91L);
    var second = enterRegion("2.2.2.2", region, 92L);
    for (var hunter : List.of(first, second)) {
      var players = hunter.last("welcome").path("players");
      assertThat(players.size()).isOne();
      assertThat(players.get(0).path("id").asString()).isEqualTo(idOf(hunter));
      assertThat(lobby.move(idOf(hunter), new WorldMove(0., 1.66, 4., 0., null, null), 1000))
          .isTrue();
    }
    handler.flushMoves();
    handler.afterConnectionClosed(first, CloseStatus.NORMAL);
    var reconnected = enterRegion("1.1.1.1", region, 91L);
    assertThat(reconnected.last("welcome").path("players").size()).isOne();
    for (var hunter : List.of(first, second, reconnected))
      assertThat(hunter.types()).doesNotContain("join", "leave", "moves", "look");
    handler.afterConnectionClosed(second, CloseStatus.NORMAL);
    handler.afterConnectionClosed(reconnected, CloseStatus.NORMAL);
    var a = enterRegion("1.1.1.1", "yeoul", 91L);
    var b = enterRegion("2.2.2.2", "yeoul", 92L);
    assertThat(b.last("welcome").path("players").size()).isEqualTo(2);
    assertThat(a.types()).contains("join");
    lobby.move(idOf(a), new WorldMove(0., 0.52, 9., 0., null, null), 2000);
    handler.flushMoves();
    assertThat(b.types()).contains("moves");
  }

  @Test
  void yeoulGuestsSeeEachOtherWithoutLeakingMovementToTheHall() throws Exception {
    var hall = connect("1.1.1.1", "hall");
    var guide = new FakeSession("2.2.2.2", "guide", WorldContract.RULES.protocol());
    var guest = new FakeSession("3.3.3.3", "guest", WorldContract.RULES.protocol());
    guide.region = "yeoul";
    guest.region = "yeoul";
    handler.afterConnectionEstablished(guide);
    handler.afterConnectionEstablished(guest);

    var welcome = guest.last("welcome");
    assertThat(welcome.path("region").asString()).isEqualTo("yeoul");
    assertThat(welcome.has("lift")).isFalse();
    assertThat(guide.types()).contains("join");
    lobby.move(idOf(guide), new WorldMove(0., 0.52, 9., 0., null, null), 1_000);
    handler.flushMoves();
    assertThat(guest.types()).contains("moves");
    assertThat(hall.types()).doesNotContain("join", "moves");
  }

  private FakeSession connectLounge(String ip, String name, Integer version) throws Exception {
    FakeSession session = new FakeSession(ip, name, version);
    session.region = "lounge";
    handler.afterConnectionEstablished(session);
    return session;
  }

  private FakeSession connect(String ip, String name) throws Exception {
    return connect(ip, name, null);
  }

  /**
   * @param version the protocol version the client announces (?v=), or null for an old client
   */
  private FakeSession connect(String ip, String name, Integer version) throws Exception {
    FakeSession session = new FakeSession(ip, name, version);
    handler.afterConnectionEstablished(session);
    return session;
  }

  private static String idOf(FakeSession session) {
    return (String) session.getAttributes().get("playerId");
  }

  private static void awaitType(FakeSession s, String type) throws InterruptedException {
    awaitCount(s, type, 1);
  }

  private static void awaitCount(FakeSession s, String type, int n) throws InterruptedException {
    long deadline = System.currentTimeMillis() + 5_000;
    while (s.count(type) < n && System.currentTimeMillis() < deadline) {
      Thread.sleep(10);
    }
    assertThat(s.count(type)).isGreaterThanOrEqualTo(n);
  }

  /** 받은 메시지를 모아 두는 가짜 소켓. 전송을 실패시키거나 멈춰 세울 수 있다. */
  private final class FakeSession implements WebSocketSession {
    final Map<String, Object> attributes = new ConcurrentHashMap<>();
    final List<String> sent = new CopyOnWriteArrayList<>();
    final String ip;
    final String name;
    volatile RuntimeException failWith;
    volatile CountDownLatch block;
    volatile CloseStatus closedWith;

    final Integer version;
    String region = "hall";
    boolean member;

    FakeSession(String ip, String name, Integer version) {
      this.ip = ip;
      this.name = name;
      this.version = version;
    }

    List<String> types() {
      return sent.stream().map(m -> json.readTree(m).path("t").asString()).toList();
    }

    int count(String type) {
      return (int) types().stream().filter(type::equals).count();
    }

    JsonNode last(String type) {
      return sent.reversed().stream()
          .map(json::readTree)
          .filter(n -> type.equals(n.path("t").asString()))
          .findFirst()
          .orElseThrow(() -> new AssertionError("no " + type + " in " + sent));
    }

    @Override
    public void sendMessage(WebSocketMessage<?> message) {
      if (failWith != null) {
        throw failWith;
      }
      CountDownLatch latch = block;
      if (latch != null) {
        try {
          latch.await();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      sent.add(((TextMessage) message).getPayload());
    }

    @Override
    public void close(CloseStatus status) {
      closedWith = status;
    }

    @Override
    public void close() {
      close(CloseStatus.NORMAL);
    }

    @Override
    public boolean isOpen() {
      return closedWith == null;
    }

    @Override
    public Map<String, Object> getAttributes() {
      return attributes;
    }

    @Override
    public URI getUri() {
      return URI.create(
          "ws://localhost/ws/world?region="
              + region
              + "&name="
              + name
              + (member ? "&member=1" : "")
              + (version == null ? "" : "&v=" + version));
    }

    @Override
    public InetSocketAddress getRemoteAddress() {
      return new InetSocketAddress(ip, 40_000);
    }

    @Override
    public HttpHeaders getHandshakeHeaders() {
      return new HttpHeaders();
    }

    @Override
    public String getId() {
      return name + "@" + ip;
    }

    @Override
    public Principal getPrincipal() {
      return null;
    }

    @Override
    public InetSocketAddress getLocalAddress() {
      return null;
    }

    @Override
    public String getAcceptedProtocol() {
      return null;
    }

    @Override
    public void setTextMessageSizeLimit(int messageSizeLimit) {}

    @Override
    public int getTextMessageSizeLimit() {
      return 0;
    }

    @Override
    public void setBinaryMessageSizeLimit(int messageSizeLimit) {}

    @Override
    public int getBinaryMessageSizeLimit() {
      return 0;
    }

    @Override
    public List<WebSocketExtension> getExtensions() {
      return List.of();
    }
  }
}
