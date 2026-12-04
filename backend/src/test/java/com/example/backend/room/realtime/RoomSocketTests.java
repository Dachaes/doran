package com.example.backend.room.realtime;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.game.board.Position;
import com.example.backend.othello.OthelloRules;
import com.example.backend.room.RoomDtos.*;
import com.example.backend.room.RoomService;
import com.example.backend.room.RoomTestSupport;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// 실제 WebSocket 프레임으로 서버의 인증/구독/전파를 검사합니다. REST만 검사해서는 놓칠 수 있는 경로입니다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RoomSocketTests {

    @LocalServerPort
    int port;

    @Autowired
    RoomService rooms;

    @Autowired
    JsonMapper json;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void joinMoveAndLeaveArePushedOnlyToTheAuthenticatedRoom() throws Exception {
        Admission host = rooms.create("host", "othello");
        Admission stranger = rooms.create("other", "othello");
        try (
            Peer black = connect(host.room().code());
            Peer unrelated = connect(stranger.room().code())
        ) {
            // 인증 전에는 최초 보드조차 보내지 않아야 합니다.
            assertNull(black.messages.poll(150, TimeUnit.MILLISECONDS));
            black.authenticate(host.token());
            assertEquals("waiting", black.next().path("room").path("status").asString());
            unrelated.authenticate(stranger.token());
            unrelated.next();
            Admission guest = rooms.join(host.room().code(), host.room().gameType(), "guest");
            // 입장만으로는 시작하지 않습니다. 대기실 그대로 두 사람이 보여야 합니다.
            JsonNode joined = black.next().path("room");
            assertEquals("waiting", joined.path("status").asString());
            assertEquals(2, joined.path("players").size());
            // 상대의 준비와 방장의 시작도 같은 방 소켓으로 전달됩니다.
            rooms.ready(
                host.room().code(),
                host.room().gameType(),
                guest.token(),
                new ReadyRequest(true)
            );
            assertEquals(
                guest.playerId(),
                black.next().path("room").path("readyPlayerIds").get(0).asString()
            );
            rooms.start(host.room().code(), host.room().gameType(), host.token());
            JsonNode started = black.next().path("room");
            assertEquals("playing", started.path("status").asString());
            assertTrue(started.path("readyPlayerIds").isEmpty());
            try (Peer white = connect(host.room().code())) {
                white.authenticate(guest.token());
                white.next();
                black.next(); // 상대의 소켓 인증 완료도 접속 상태 변경으로 전달됩니다.
                int revision = rooms
                    .state(host.room().code(), host.room().gameType(), host.token())
                    .revision();
                RoomView moved = rooms.move(
                    host.room().code(),
                    host.room().gameType(),
                    host.token(),
                    new MoveRequest(2, 3, revision)
                );
                assertSnapshot(moved, black.next());
                assertSnapshot(moved, white.next());
                // 다른 방에는 입장/착수 알림이 전혀 전달되지 않습니다.
                assertNull(unrelated.messages.poll(150, TimeUnit.MILLISECONDS));
                white.send("{\"type\":\"ping\"}");
                assertEquals("pong", white.next().path("type").asString());
                rooms.leave(host.room().code(), host.room().gameType(), guest.token());
                assertEquals("closed", black.next().path("room").path("status").asString());
                assertEquals("closed", white.next().path("room").path("status").asString());
                assertEquals(1000, black.closed.get(3, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void invalidTokensOtherRoomTokensAndMalformedMessagesCannotSubscribe() throws Exception {
        Admission host = rooms.create("host", "othello");
        Admission other = rooms.create("other", "othello");
        for (String token : new String[] { "wrong", host.playerId(), other.token() }) {
            try (Peer peer = connect(host.room().code())) {
                peer.authenticate(token);
                var error = peer.next();
                assertEquals("error", error.path("type").asString());
                assertEquals(401, error.path("status").asInt());
                assertTrue(error.path("room").isNull());
            }
        }
        try (Peer peer = connect(host.room().code())) {
            peer.send("not-json");
            assertEquals("INVALID_MESSAGE", peer.next().path("error").path("code").asString());
        }
        try (Peer peer = connect(host.room().code())) {
            peer.send("{\"type\":\"ping\"}");
            assertEquals(401, peer.next().path("status").asInt());
        }
    }

    @Test
    void foreignOriginsAreRejectedDuringTheHandshake() {
        Admission host = rooms.create("host", "othello");
        assertThrows(Exception.class, () ->
            http
                .newWebSocketBuilder()
                .header("Origin", "https://unrelated.example")
                .buildAsync(
                    URI.create(
                        "ws://localhost:" + port + "/ws/games/othello/rooms/" + host.room().code()
                    ),
                    new Peer()
                )
                .get(3, TimeUnit.SECONDS)
        );
    }

    @Test
    void authenticationTimeoutIsRetryableAndDoesNotRevokeTheParticipant() throws Exception {
        Admission host = rooms.create("host", "othello");
        try (Peer stalled = connect(host.room().code())) {
            JsonNode timeout = stalled.next(8);
            assertEquals("AUTH_TIMEOUT", timeout.path("error").path("code").asString());
            assertEquals(408, timeout.path("status").asInt());
        }
        try (Peer retried = connect(host.room().code())) {
            retried.authenticate(host.token());
            assertEquals("waiting", retried.next().path("room").path("status").asString());
        }
    }

    @Test
    void reconnectReceivesLatestSnapshotAndFullGameEndsWithMatchingBoards() throws Exception {
        Admission host = rooms.create("host", "othello");
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        // 이전 연결에서 둔 수가 연결 교체 뒤에도 보존되어야 합니다.
        Runnable hostConnection = rooms.subscribe(
            host.room().code(),
            host.room().gameType(),
            host.token(),
            ignored -> {}
        );
        Runnable guestConnection = rooms.subscribe(
            host.room().code(),
            host.room().gameType(),
            guest.token(),
            ignored -> {}
        );
        RoomView current = rooms.move(
            host.room().code(),
            host.room().gameType(),
            host.token(),
            new MoveRequest(
                2,
                3,
                rooms.state(host.room().code(), host.room().gameType(), host.token()).revision()
            )
        );
        hostConnection.run();
        guestConnection.run();
        try (Peer black = connect(host.room().code()); Peer white = connect(host.room().code())) {
            black.authenticate(host.token());
            assertEquals(1, black.next().path("room").path("othello").path("moveCount").asInt());
            white.authenticate(guest.token());
            JsonNode whiteInitial = white.next();
            current = rooms.state(host.room().code(), host.room().gameType(), host.token());
            assertSnapshot(current, black.next());
            assertSnapshot(current, whiteInitial);
            Random random = new Random(42);
            while ("playing".equals(current.status())) {
                var moves = new ArrayList<Position>();
                String color = current.othello().currentTurn();
                for (int row = 0; row < 8; row++) for (int col = 0; col < 8; col++) {
                    if (
                        !OthelloRules.flips(current.othello().board(), color, row, col).isEmpty()
                    ) moves.add(new Position(row, col));
                }
                assertFalse(moves.isEmpty());
                Position move = moves.get(random.nextInt(moves.size()));
                current = rooms.move(
                    host.room().code(),
                    host.room().gameType(),
                    "black".equals(color) ? host.token() : guest.token(),
                    new MoveRequest(move.row(), move.col(), current.revision())
                );
                // 보드뿐 아니라 자동 패스, 현재 차례, 종료 상태도 두 기기에 동일하게 전달되는지 확인합니다.
                assertSnapshot(current, black.next());
                assertSnapshot(current, white.next());
            }
            assertEquals("finished", current.othello().status());
            assertNull(current.othello().currentTurn());
            // 게임 종료 후에도 같은 소켓에서 동의·취소·다음 보드를 받아야 합니다.
            RoomView requested = rooms.rematch(
                host.room().code(),
                host.room().gameType(),
                host.token(),
                new RematchRequest(1, true)
            );
            assertSnapshot(requested, black.next());
            assertSnapshot(requested, white.next());
            try (Peer reconnected = connect(host.room().code())) {
                reconnected.authenticate(host.token());
                assertSnapshot(requested, reconnected.next());
            }
            RoomView cancelled = rooms.rematch(
                host.room().code(),
                host.room().gameType(),
                host.token(),
                new RematchRequest(1, false)
            );
            assertSnapshot(cancelled, black.next());
            assertSnapshot(cancelled, white.next());
            requested = rooms.rematch(
                host.room().code(),
                host.room().gameType(),
                host.token(),
                new RematchRequest(1, true)
            );
            assertSnapshot(requested, black.next());
            assertSnapshot(requested, white.next());
            RoomView restarted = rooms.rematch(
                host.room().code(),
                host.room().gameType(),
                guest.token(),
                new RematchRequest(1, true)
            );
            assertEquals(2, restarted.gameNumber());
            assertSnapshot(restarted, black.next());
            assertSnapshot(restarted, white.next());
        }
    }

    private void assertSnapshot(RoomView expected, JsonNode message) {
        assertEquals("room", message.path("type").asString());
        var expectedJson = json.readTree(json.writeValueAsString(expected));
        // 조회 시각만 달라질 수 있고 실제 방 상태는 모든 필드가 같아야 합니다.
        for (String field : List.of(
            "code",
            "status",
            "players",
            "othello",
            "revision",
            "expiresAt",
            "gameNumber",
            "rematchReadyPlayerIds",
            "presence",
            "closeReason"
        )) {
            assertEquals(expectedJson.path(field), message.path("room").path(field), field);
        }
        assertFalse(message.toString().contains("token"));
    }

    @Test
    void scopedSocketsRejectTheOtherGameEvenWithAValidRoomToken() throws Exception {
        Admission mole = rooms.create("moleHost", "whack-a-mole");
        try (Peer peer = connectPath("/ws/games/othello/rooms/" + mole.room().code())) {
            peer.authenticate(mole.token());
            var error = peer.next();
            assertEquals("error", error.path("type").asString());
            assertEquals("GAME_TYPE_MISMATCH", error.path("error").path("code").asString());
            assertTrue(error.path("room").isNull());
        }
        try (Peer peer = connectPath("/ws/games/whack-a-mole/rooms/" + mole.room().code())) {
            peer.authenticate(mole.token());
            var state = peer.next().path("room");
            assertEquals("whack-a-mole", state.path("gameType").asString());
            assertTrue(state.path("othello").isNull());
        }
    }

    @Test
    // 게임이 바뀌면 지난 게임 주소의 연결에도 바뀐 상태가 먼저 전송됩니다. 그 뒤 이 연결로 온 메시지는
    // 처리와 같은 잠금 안에서 게임 종류를 확인해 GAME_TYPE_MISMATCH로 거절합니다. 브라우저는 둘 다 게임 변경으로 처리합니다.
    void oldGameSocketReceivesTheChangeThenMismatchOnLaterMessages() throws Exception {
        Admission host = rooms.create("changeHost", "othello");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "changeGuest");
        try (Peer hostPeer = connect(code)) {
            hostPeer.authenticate(host.token());
            hostPeer.next();
            // 상대 연결은 소켓 대신 구독으로 등록합니다. 게임 변경은 두 사람이 모두 연결되어 있어야 합니다.
            rooms.subscribe(code, gameType, guest.token(), ignored -> {});
            rooms.forfeit(code, gameType, guest.token(), new ForfeitRequest(1));
            rooms.gameChange(code, gameType, host.token(), new GameChangeRequest(1, true));
            rooms.confirmGameChange(
                code,
                gameType,
                host.token(),
                new GameChangeConfirmRequest(1, "omok")
            );
            hostPeer.send("{\"type\":\"ping\"}");

            // 오류보다 먼저 바뀐 게임의 상태가 도착해야 합니다.
            boolean sawChange = false;
            JsonNode message = hostPeer.next();
            while (!"error".equals(message.path("type").asString())) {
                sawChange =
                    sawChange || "omok".equals(message.path("room").path("gameType").asString());
                message = hostPeer.next();
            }
            assertTrue(sawChange);
            assertEquals("GAME_TYPE_MISMATCH", message.path("error").path("code").asString());
        }
    }

    @Test
    void pongTickerPushesMatchingFramesToBothPlayersAndClosedRoomCanBeRecovered() throws Exception {
        Admission host = rooms.create("pongHost", "pong");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "pongGuest");
        try (
            Peer first = connectPath("/ws/games/pong/rooms/" + code);
            Peer second = connectPath("/ws/games/pong/rooms/" + code)
        ) {
            first.authenticate(host.token());
            assertTrue(first.next().path("room").path("pong").path("paused").asBoolean());
            second.authenticate(guest.token());
            var initial = second.next().path("room");
            assertFalse(initial.path("pong").path("paused").asBoolean());
            assertEquals(initial, first.next().path("room"));
            // 브라우저와 같은 소켓 입력으로 목표를 보냅니다. 지난 판 입력은 연결을 끊지 않고 무시합니다.
            second.send("{\"type\":\"paddle\",\"gameNumber\":9,\"targetX\":100}");
            first.send("{\"type\":\"paddle\",\"gameNumber\":1,\"targetX\":700}");
            JsonNode moved;
            do {
                moved = first.next().path("room");
            } while (moved.path("pong").path("paddles").get(0).path("x").asDouble() <= 400);
            JsonNode matching;
            do {
                matching = second.next().path("room");
            } while (matching.path("revision").asInt() < moved.path("revision").asInt());
            assertEquals(moved, matching);
            assertFalse(moved.toString().contains("token"));
            assertEquals(400, moved.path("pong").path("paddles").get(1).path("x").asDouble());
            // 형식이 잘못된 목표(숫자가 아님, 코트 밖)도 입력 하나 때문에 연결을 끊지 않고 버립니다.
            second.send("{\"type\":\"paddle\",\"gameNumber\":1,\"targetX\":\"far\"}");
            second.send("{\"type\":\"paddle\",\"gameNumber\":1,\"targetX\":-50}");
            assertStillConnected(second);
            assertEquals(
                400,
                rooms.state(code, gameType, guest.token()).pong().paddles().get(1).x()
            );
            rooms.leave(code, gameType, guest.token());
            try (Peer recovered = connectPath("/ws/games/pong/rooms/" + code)) {
                recovered.authenticate(host.token());
                var closed = recovered.next().path("room");
                assertEquals("closed", closed.path("status").asString());
                assertEquals("left", closed.path("closeReason").asString());
                assertEquals(
                    json.valueToTree(rooms.state(code, gameType, host.token()).pong()),
                    closed.path("pong")
                );
            }
        }
    }

    @Test
    void snakeSocketDirectionsTurnOnlyTheSenderAndBothPlayersReceiveTheSameSteps()
        throws Exception {
        Admission host = rooms.create("snakeHost", "snake");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "snakeGuest");
        String path = "/ws/games/snake/rooms/" + code;
        try (Peer first = connectPath(path); Peer second = connectPath(path)) {
            first.authenticate(host.token());
            assertTrue(first.next().path("room").path("snake").path("paused").asBoolean());
            second.authenticate(guest.token());
            var initial = second.next().path("room");
            assertFalse(initial.path("snake").path("paused").asBoolean());
            assertEquals(initial, first.next().path("room"));
            // 브라우저와 같은 소켓 입력으로 방향을 보냅니다. 지난 판 입력은 연결을 끊지 않고 무시합니다.
            first.send("{\"type\":\"direction\",\"gameNumber\":9,\"direction\":\"DOWN\"}");
            second.send("{\"type\":\"direction\",\"gameNumber\":1,\"direction\":\"UP\"}");
            // 카운트다운 3초 뒤 첫 전진에서 손님만 위로 꺾습니다.
            JsonNode moved;
            do {
                moved = first.next(5).path("room");
            } while (
                moved.path("snake").path("snakes").get(1).path("body").get(0).path("y").asInt() ==
                14
            );
            JsonNode matching;
            do {
                matching = second.next().path("room");
            } while (matching.path("revision").asInt() < moved.path("revision").asInt());
            assertEquals(moved, matching);
            assertFalse(moved.toString().contains("token"));
            var snakes = moved.path("snake").path("snakes");
            assertEquals("UP", snakes.get(1).path("direction").asString());
            assertEquals(13, snakes.get(1).path("body").get(0).path("y").asInt());
            assertEquals("RIGHT", snakes.get(0).path("direction").asString());
            // 형식이 잘못된 방향(문자열이 아님, 모르는 이름)도 연결을 끊지 않고 버립니다.
            second.send("{\"type\":\"direction\",\"gameNumber\":1,\"direction\":1}");
            second.send("{\"type\":\"direction\",\"gameNumber\":1,\"direction\":\"NORTH\"}");
            assertStillConnected(second);
        }
    }

    // 다른 게임 방에 보낸 실시간 입력도 오류로 연결을 끊지 않고 버립니다. 다음 ping에 정상 응답해야 합니다.
    @Test
    void steeringInputSentToAnotherGameIsIgnoredWithoutClosingTheSocket() throws Exception {
        Admission host = rooms.create("pongHost", "pong");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "pongGuest");
        try (Peer peer = connectPath("/ws/games/pong/rooms/" + code)) {
            peer.authenticate(guest.token());
            assertEquals("room", peer.next().path("type").asString());
            peer.send("{\"type\":\"direction\",\"gameNumber\":1,\"direction\":\"UP\"}");
            assertStillConnected(peer);
        }
    }

    // ping을 보내 pong이 올 때까지 오류 알림 없이 연결이 유지되는지 확인합니다.
    // 퐁·뱀은 tick마다 상태를 보내므로 pong 앞에 상태 알림이 섞여 올 수 있습니다.
    private void assertStillConnected(Peer peer) throws Exception {
        peer.send("{\"type\":\"ping\"}");
        JsonNode frame;
        do {
            frame = peer.next();
            assertNotEquals("error", frame.path("type").asString(), frame.toString());
        } while (!"pong".equals(frame.path("type").asString()));
        assertFalse(peer.closed.isDone());
    }

    @Test
    void memorySocketsOnlyExposePublicCardsAndRestoreSelectionOnReconnect() throws Exception {
        Admission host = rooms.create("host", "card-match");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        String path = "/ws/games/card-match/rooms/" + code;
        try (Peer first = connectPath(path); Peer second = connectPath(path)) {
            first.authenticate(host.token());
            var initial = first.next().path("room").path("memory");
            for (var card : initial.path("cards")) assertTrue(card.path("fruitId").isNull());
            second.authenticate(guest.token());
            second.next();
            first.next();
            var state = rooms.state(code, gameType, host.token());
            String active = state.memory().currentPlayerId().equals(host.playerId())
                ? host.token()
                : guest.token();
            rooms.selectCard(code, gameType, active, new CardRequest(0, 1, state.revision()));
            var changed = first.next().path("room");
            assertEquals(changed, second.next().path("room"));
            assertTrue(changed.path("memory").path("cards").get(0).path("fruitId").isString());
            for (int i = 1; i < 16; i++) assertTrue(
                changed.path("memory").path("cards").get(i).path("fruitId").isNull()
            );
            assertFalse(changed.toString().contains("deck"));
            assertFalse(changed.toString().contains("token"));
            second.close();
            first.next();
            try (Peer recovered = connectPath(path)) {
                recovered.authenticate(guest.token());
                assertEquals(changed.path("memory"), recovered.next().path("room").path("memory"));
            }
        }
    }

    private Peer connect(String code) throws Exception {
        return connectPath("/ws/games/othello/rooms/" + code);
    }

    private Peer connectPath(String path) throws Exception {
        Peer peer = new Peer();
        peer.socket = http
            .newWebSocketBuilder()
            .header("Origin", "http://localhost:" + port)
            .buildAsync(URI.create("ws://localhost:" + port + path), peer)
            .get(3, TimeUnit.SECONDS);
        return peer;
    }

    // 한 JSON이 여러 프레임으로 나뉘어도 마지막 조각까지 합친 뒤 테스트에 전달합니다.
    private class Peer implements WebSocket.Listener, AutoCloseable {

        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        final CompletableFuture<Integer> closed = new CompletableFuture<>();
        final StringBuilder fragments = new StringBuilder();
        WebSocket socket;

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            fragments.append(data);
            if (last) {
                messages.add(fragments.toString());
                fragments.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int status, String reason) {
            closed.complete(status);
            return null;
        }

        void authenticate(String token) {
            send("{\"type\":\"authenticate\",\"token\":\"" + token + "\"}");
        }

        void send(String message) {
            socket.sendText(message, true).join();
        }

        JsonNode next() throws Exception {
            return next(3);
        }

        JsonNode next(long seconds) throws Exception {
            String message = messages.poll(seconds, TimeUnit.SECONDS);
            assertNotNull(message, "실시간 알림이 도착하지 않았습니다.");
            return json.readTree(message);
        }

        @Override
        public void close() {
            if (socket != null) socket.abort();
        }
    }
}
