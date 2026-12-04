package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// 임의의 빈 포트로 실제 서버를 띄워 JSON 변환, URL 연결, HTTP 상태까지 함께 검증합니다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RoomHttpTests {

    // Spring이 선택한 포트를 주입받아 다른 개발 서버의 포트와 충돌하지 않게 합니다.
    @LocalServerPort
    int port;

    @Autowired
    RoomService rooms;

    @Autowired
    JsonMapper json;

    private final HttpClient hostDevice = HttpClient.newHttpClient();
    private final HttpClient guestDevice = HttpClient.newHttpClient();

    @Test
    // 배포 환경처럼 CF-Connecting-IP로 사용자 IP가 오면 그 IP 기준으로 열린 방 50개를 제한합니다.
    void roomCreationIsLimitedPerClientIpHeader() throws Exception {
        for (int i = 0; i < 50; i++) {
            assertEquals(201, createFrom("198.51.100.20").statusCode());
        }
        var limited = createFrom("198.51.100.20");
        assertEquals(429, limited.statusCode());
        assertEquals("ROOM_CREATE_LIMIT", field(limited.body(), "code"));
        // 같은 프록시를 거쳐 와도 사용자 IP가 다르면 따로 셉니다.
        assertEquals(201, createFrom("198.51.100.21").statusCode());
    }

    // 지정한 사용자 IP 헤더를 붙여 방 생성 요청을 보냅니다.
    private HttpResponse<String> createFrom(String ip) throws Exception {
        var request = HttpRequest.newBuilder(
            URI.create("http://localhost:" + port + "/api/games/othello/rooms")
        )
            .header("Content-Type", "application/json")
            .header("CF-Connecting-IP", ip)
            .POST(HttpRequest.BodyPublishers.ofString("{\"nickname\":\"host\"}"))
            .build();
        return hostDevice.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void memoryHttpOnlyExposesSelectedFruitAndValidatesRequests() throws Exception {
        String base = "/api/games/card-match/rooms";
        var created = call(hostDevice, "POST", base, "{\"nickname\":\"host\"}", null);
        assertEquals(201, created.statusCode());
        var admission = json.readTree(created.body());
        String code = admission.path("room").path("code").asString();
        String gameType = admission.path("room").path("gameType").asString();
        String hostToken = admission.path("token").asString();
        base += "/" + code;
        var joined = call(guestDevice, "POST", base + "/players", "{\"nickname\":\"guest\"}", null);
        assertEquals(201, joined.statusCode());
        var guest = json.readTree(joined.body());
        String guestToken = guest.path("token").asString();
        // 입장 직후는 대기실이므로 카드가 아직 없습니다. 준비·시작을 거쳐야 판이 만들어집니다.
        assertTrue(guest.path("room").path("memory").isNull());
        var started = readyAndStart(base, hostToken, guestToken);
        assertEquals(16, started.path("memory").path("cards").size());
        for (var card : started.path("memory").path("cards"))
            assertTrue(card.path("fruitId").isNull() && card.path("revealedByPlayerId").isNull());
        var preview = json.readTree(call(hostDevice, "GET", base, null, null).body());
        assertFalse(preview.has("memory"));
        assertFalse(preview.has("cards"));
        Runnable first = rooms.subscribe(code, gameType, hostToken, ignored -> {});
        Runnable second = rooms.subscribe(code, gameType, guestToken, ignored -> {});
        try {
            var state = rooms.state(code, gameType, hostToken);
            String active = state
                .memory()
                .currentPlayerId()
                .equals(admission.path("playerId").asString())
                ? hostToken
                : guestToken;
            String body = "{\"index\":0,\"gameNumber\":1,\"revision\":" + state.revision() + "}";
            assertEquals(401, call(hostDevice, "POST", base + "/cards", body, null).statusCode());
            assertEquals(400, call(hostDevice, "POST", base + "/cards", "{}", active).statusCode());
            var selected = call(hostDevice, "POST", base + "/cards", body, active);
            assertEquals(200, selected.statusCode());
            assertEquals("no-store", selected.headers().firstValue("Cache-Control").orElseThrow());
            var visible = json.readTree(selected.body());
            assertTrue(visible.path("memory").path("cards").get(0).path("fruitId").isString());
            assertEquals(
                state.memory().currentPlayerId(),
                visible.path("memory").path("cards").get(0).path("revealedByPlayerId").asString()
            );
            for (int i = 1; i < 16; i++) assertTrue(
                visible.path("memory").path("cards").get(i).path("fruitId").isNull() &&
                    visible.path("memory").path("cards").get(i).path("revealedByPlayerId").isNull()
            );
            assertFalse(visible.toString().contains("deck"));
            assertFalse(visible.toString().contains("token"));
            assertEquals(409, call(hostDevice, "POST", base + "/cards", body, active).statusCode());
            var recovered = json.readTree(
                call(guestDevice, "GET", base + "/state", null, guestToken).body()
            );
            assertEquals(visible.path("memory"), recovered.path("memory"));
        } finally {
            first.run();
            second.run();
        }
    }

    @Test
    // 서로 다른 HTTP 클라이언트와 토큰으로 생성 → 입장 → 착수 → 퇴장을 실제 요청합니다.
    void twoIndependentClientsCreateJoinPlayAndLeaveOverHttp() throws Exception {
        var created = call(hostDevice, "POST", "", "{\"nickname\":\"민서\"}", null);
        assertEquals(201, created.statusCode());
        assertEquals("no-store", created.headers().firstValue("Cache-Control").orElseThrow());
        String code = field(created.body(), "code");
        String gameType = field(created.body(), "gameType");
        String hostToken = field(created.body(), "token");
        // 공개 응답에 토큰이 섞이지 않는지 확인합니다.
        var preview = call(guestDevice, "GET", "/" + code, null, null);
        assertEquals(200, preview.statusCode());
        assertTrue(preview.body().contains("민서"));
        assertFalse(preview.body().contains("token"));
        var joined = call(
            guestDevice,
            "POST",
            "/" + code + "/players",
            "{\"nickname\":\"지훈\"}",
            null
        );
        assertEquals(201, joined.statusCode());
        String guestToken = field(joined.body(), "token");
        assertNotEquals(hostToken, guestToken);
        readyAndStart("/" + code, hostToken, guestToken);
        // 이 테스트는 HTTP 계층을 검증하므로 서비스 구독으로 연결을 준비합니다. 소켓 자체는 별도 테스트합니다.
        Runnable hostConnection = rooms.subscribe(code, gameType, hostToken, ignored -> {});
        Runnable guestConnection = rooms.subscribe(code, gameType, guestToken, ignored -> {});
        try {
            int revision = rooms.state(code, gameType, hostToken).revision();
            // 정원 초과, 무인증 조회, 상대 차례 착수는 각각 적절한 HTTP 오류로 거절되어야 합니다.
            assertEquals(
                409,
                call(
                    guestDevice,
                    "POST",
                    "/" + code + "/players",
                    "{\"nickname\":\"third\"}",
                    null
                ).statusCode()
            );
            assertEquals(
                401,
                call(guestDevice, "GET", "/" + code + "/state", null, null).statusCode()
            );
            // 새 재대결 경로도 참가 토큰과 본문 검증을 거쳐야 하며 진행 중에는 동의할 수 없습니다.
            assertEquals(
                401,
                call(
                    guestDevice,
                    "PUT",
                    "/" + code + "/rematch",
                    "{\"gameNumber\":1,\"ready\":true}",
                    null
                ).statusCode()
            );
            assertEquals(
                400,
                call(guestDevice, "PUT", "/" + code + "/rematch", "{}", guestToken).statusCode()
            );
            assertEquals(
                409,
                call(
                    guestDevice,
                    "PUT",
                    "/" + code + "/rematch",
                    "{\"gameNumber\":1,\"ready\":true}",
                    guestToken
                ).statusCode()
            );
            String moveBody = "{\"row\":2,\"col\":3,\"revision\":" + revision + "}";
            assertEquals(
                409,
                call(guestDevice, "POST", "/" + code + "/moves", moveBody, guestToken).statusCode()
            );
            var moved = call(hostDevice, "POST", "/" + code + "/moves", moveBody, hostToken);
            assertEquals(200, moved.statusCode());
            assertTrue(moved.body().contains("\"currentTurn\":\"white\""));
            // 다른 기기에서 조회해도 방장이 착수한 결과와 같은 상태를 받아야 합니다.
            var guestBoard = call(guestDevice, "GET", "/" + code + "/state", null, guestToken);
            // serverTime은 매 조회마다 달라지므로 보드와 버전의 일치 여부를 검사합니다.
            assertEquals(
                json.readTree(moved.body()).path("othello"),
                json.readTree(guestBoard.body()).path("othello")
            );
            assertEquals(
                json.readTree(moved.body()).path("revision"),
                json.readTree(guestBoard.body()).path("revision")
            );
            assertFalse(guestBoard.body().contains("token"));
            assertEquals(
                204,
                call(
                    guestDevice,
                    "DELETE",
                    "/" + code + "/players/me",
                    null,
                    guestToken
                ).statusCode()
            );
            var closed = call(hostDevice, "GET", "/" + code + "/state", null, hostToken);
            assertEquals(200, closed.statusCode());
            assertEquals("closed", json.readTree(closed.body()).path("status").asString());
            assertEquals(
                401,
                call(hostDevice, "GET", "/" + code + "/state", null, null).statusCode()
            );
        } finally {
            hostConnection.run();
            guestConnection.run();
        }
    }

    @Test
    // 게임 종류 없는 주소는 초대번호로 게임 종류를 찾는 공개 조회(/api/rooms/{code})만 남아 있습니다.
    void inviteLookupFindsTheGameAndOtherRoutesWithoutGameTypeAreGone() throws Exception {
        var created = call(
            hostDevice,
            "POST",
            "/api/games/omok/rooms",
            "{\"nickname\":\"host\"}",
            null
        );
        String code = field(created.body(), "code");
        String gameType = field(created.body(), "gameType");
        String token = field(created.body(), "token");
        var lookup = call(guestDevice, "GET", "/api/rooms/" + code, null, null);
        assertEquals(200, lookup.statusCode());
        assertEquals("no-store", lookup.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals("omok", json.readTree(lookup.body()).path("gameType").asString());
        assertFalse(lookup.body().contains("token"));
        assertEquals(404, call(guestDevice, "GET", "/api/rooms/ABCDEF", null, null).statusCode());
        // 방 생성·상태 조회 등 나머지 API는 게임별 주소(/api/games/{gameType}/rooms)만 씁니다.
        assertEquals(
            404,
            call(hostDevice, "POST", "/api/rooms", "{\"nickname\":\"host\"}", null).statusCode()
        );
        assertEquals(
            404,
            call(hostDevice, "GET", "/api/rooms/" + code + "/state", null, token).statusCode()
        );
    }

    @Test
    // 본문 파싱 실패와 존재하지 않는 초대 링크도 일관된 오류 상태로 응답해야 합니다.
    void invalidJsonAndUnknownInvitesHaveActionableErrors() throws Exception {
        assertEquals(400, call(hostDevice, "POST", "", "{broken", null).statusCode());
        assertEquals(400, call(hostDevice, "POST", "", "{}", null).statusCode());
        assertEquals(404, call(hostDevice, "GET", "/ABCDEF", null, null).statusCode());
    }

    // 테스트 요청의 공통 구성입니다. 본문/토큰이 있는 경우에만 관련 헤더를 붙입니다.
    @Test
    void gameScopedRoutesCreateOnlyTheirGameAndRejectCrossGameSessions() throws Exception {
        String moleBase = "/api/games/whack-a-mole/rooms";
        String othelloBase = "/api/games/othello/rooms";
        var created = call(hostDevice, "POST", moleBase, "{\"nickname\":\"moleHost\"}", null);
        assertEquals(201, created.statusCode());
        var mole = json.readTree(created.body());
        String code = mole.path("room").path("code").asString();
        String gameType = mole.path("room").path("gameType").asString();
        String token = mole.path("token").asString();
        assertEquals("whack-a-mole", mole.path("room").path("gameType").asString());
        assertTrue(mole.path("room").path("othello").isNull());
        assertEquals(
            404,
            call(hostDevice, "GET", othelloBase + "/" + code, null, null).statusCode()
        );
        assertEquals(
            404,
            call(
                hostDevice,
                "POST",
                othelloBase + "/" + code + "/players",
                "{\"nickname\":\"guest\"}",
                null
            ).statusCode()
        );
        assertEquals(
            404,
            call(hostDevice, "GET", othelloBase + "/" + code + "/state", null, token).statusCode()
        );
        assertEquals(
            404,
            call(
                hostDevice,
                "DELETE",
                othelloBase + "/" + code + "/players/me",
                null,
                token
            ).statusCode()
        );
        assertEquals("waiting", rooms.state(code, gameType, token).status());
        assertEquals(
            201,
            call(
                guestDevice,
                "POST",
                moleBase + "/" + code + "/players",
                "{\"nickname\":\"guest\"}",
                null
            ).statusCode()
        );
        var othelloCreated = call(
            hostDevice,
            "POST",
            othelloBase,
            "{\"nickname\":\"othelloHost\"}",
            null
        );
        assertEquals(201, othelloCreated.statusCode());
        String otherToken = json.readTree(othelloCreated.body()).path("token").asString();
        assertEquals(
            401,
            call(hostDevice, "GET", moleBase + "/" + code + "/state", null, otherToken).statusCode()
        );
        assertEquals(
            200,
            call(hostDevice, "GET", moleBase + "/" + code + "/state", null, token).statusCode()
        );
        assertEquals(
            400,
            call(
                hostDevice,
                "POST",
                moleBase,
                "{\"nickname\":\"host\",\"gameType\":\"othello\"}",
                null
            ).statusCode()
        );
    }

    @Test
    void bellRoutesValidateAuthenticationRoundAndCountdownAndSerializeBellState() throws Exception {
        String base = "/api/games/timing-bell/rooms";
        var created = call(hostDevice, "POST", base, "{\"nickname\":\"bellHost\"}", null);
        assertEquals(201, created.statusCode());
        var admission = json.readTree(created.body());
        String code = admission.path("room").path("code").asString();
        String gameType = admission.path("room").path("gameType").asString();
        String token = admission.path("token").asString();
        assertEquals("timing-bell", admission.path("room").path("gameType").asString());
        var joined = call(
            guestDevice,
            "POST",
            base + "/" + code + "/players",
            "{\"nickname\":\"bellGuest\"}",
            null
        );
        assertEquals(201, joined.statusCode());
        String guestToken = json.readTree(joined.body()).path("token").asString();
        readyAndStart(base + "/" + code, token, guestToken);
        Runnable hostConnection = rooms.subscribe(code, gameType, token, ignored -> {});
        Runnable guestConnection = rooms.subscribe(code, gameType, guestToken, ignored -> {});
        try {
            String ringPath = base + "/" + code + "/rings";
            assertEquals(
                401,
                call(hostDevice, "POST", ringPath, "{\"gameNumber\":1}", null).statusCode()
            );
            assertEquals(400, call(hostDevice, "POST", ringPath, "{}", token).statusCode());
            var early = call(hostDevice, "POST", ringPath, "{\"gameNumber\":1}", token);
            assertEquals(409, early.statusCode());
            assertEquals("BELL_NOT_STARTED", json.readTree(early.body()).path("code").asString());
            var state = call(hostDevice, "GET", base + "/" + code + "/state", null, token);
            var bell = json.readTree(state.body()).path("bell");
            assertTrue(bell.path("targetSeconds").asInt() >= 3);
            assertTrue(bell.path("targetSeconds").asInt() <= 15);
            assertFalse(bell.path("startsAt").isNull());
            assertEquals(2, bell.path("results").size());
            assertTrue(bell.path("results").get(0).path("elapsedMillis").isNull());
            assertFalse(state.body().contains("token"));
            assertEquals(
                404,
                call(
                    hostDevice,
                    "POST",
                    "/api/games/othello/rooms/" + code + "/rings",
                    "{\"gameNumber\":1}",
                    token
                ).statusCode()
            );
        } finally {
            hostConnection.run();
            guestConnection.run();
        }
    }

    @Test
    void pongRoutesValidateTargetsAndExposeServerStateWithoutTokens() throws Exception {
        String base = "/api/games/pong/rooms";
        var created = call(hostDevice, "POST", base, "{\"nickname\":\"pongHost\"}", null);
        assertEquals(201, created.statusCode());
        String code = field(created.body(), "code");
        String gameType = field(created.body(), "gameType");
        String token = field(created.body(), "token");
        var joined = call(
            guestDevice,
            "POST",
            base + "/" + code + "/players",
            "{\"nickname\":\"pongGuest\"}",
            null
        );
        assertEquals(201, joined.statusCode());
        readyAndStart(base + "/" + code, token, field(joined.body(), "token"));
        Runnable hostConnection = rooms.subscribe(code, gameType, token, ignored -> {});
        Runnable guestConnection = rooms.subscribe(
            code,
            gameType,
            field(joined.body(), "token"),
            ignored -> {}
        );
        String path = base + "/" + code + "/paddle";
        try {
            assertEquals(
                401,
                call(
                    hostDevice,
                    "PUT",
                    path,
                    "{\"gameNumber\":1,\"targetX\":600}",
                    null
                ).statusCode()
            );
            assertEquals(400, call(hostDevice, "PUT", path, "{}", token).statusCode());
            assertEquals(
                400,
                call(
                    hostDevice,
                    "PUT",
                    path,
                    "{\"gameNumber\":1,\"targetX\":801}",
                    token
                ).statusCode()
            );
            assertEquals(
                409,
                call(
                    hostDevice,
                    "PUT",
                    path,
                    "{\"gameNumber\":2,\"targetX\":600}",
                    token
                ).statusCode()
            );
            var moved = call(hostDevice, "PUT", path, "{\"gameNumber\":1,\"targetX\":600}", token);
            assertEquals(200, moved.statusCode());
            var state = json.readTree(moved.body());
            assertEquals("pong", state.path("gameType").asString());
            assertEquals(2, state.path("pong").path("paddles").size());
            assertEquals(420, state.path("pong").path("speed").asDouble());
            assertFalse(moved.body().contains("token"));
            assertTrue(state.path("othello").isNull());
            assertEquals(
                404,
                call(
                    hostDevice,
                    "PUT",
                    "/api/games/othello/rooms/" + code + "/paddle",
                    "{\"gameNumber\":1,\"targetX\":600}",
                    token
                ).statusCode()
            );
        } finally {
            hostConnection.run();
            guestConnection.run();
        }
    }

    // 오목의 쌍삼 옵션 API와 착수 API가 게임별 주소에 연결되고 JSON으로 상태를 돌려주는지 확인합니다.
    @Test
    void omokHttpSetsTheDoubleThreeOptionThenPlaysOnTheSameMovesRoute() throws Exception {
        String base = "/api/games/omok/rooms";
        var created = json.readTree(
            call(hostDevice, "POST", base, "{\"nickname\":\"host\"}", null).body()
        );
        String code = created.path("room").path("code").asString();
        String gameType = created.path("room").path("gameType").asString();
        String hostToken = created.path("token").asString();
        base += "/" + code;
        var joined = call(guestDevice, "POST", base + "/players", "{\"nickname\":\"guest\"}", null);
        assertEquals(201, joined.statusCode());
        String guestToken = json.readTree(joined.body()).path("token").asString();
        readyAndStart(base, hostToken, guestToken);
        Runnable first = rooms.subscribe(code, gameType, hostToken, ignored -> {});
        Runnable second = rooms.subscribe(code, gameType, guestToken, ignored -> {});
        try {
            String option = "{\"allowDoubleThree\":true,\"gameNumber\":1}";
            assertEquals(
                401,
                call(hostDevice, "PUT", base + "/omok-options", option, null).statusCode()
            );
            assertEquals(
                400,
                call(hostDevice, "PUT", base + "/omok-options", "{}", hostToken).statusCode()
            );
            assertEquals(
                409,
                call(guestDevice, "PUT", base + "/omok-options", option, guestToken).statusCode()
            );
            var changed = call(hostDevice, "PUT", base + "/omok-options", option, hostToken);
            assertEquals(200, changed.statusCode());
            var state = json.readTree(changed.body());
            assertTrue(state.path("omok").path("allowDoubleThree").asBoolean());
            assertEquals(15, state.path("omok").path("board").size());
            assertTrue(state.path("othello").isNull());
            assertFalse(changed.body().contains("token"));
            String move =
                "{\"row\":7,\"col\":7,\"revision\":" + state.path("revision").asInt() + "}";
            var moved = json.readTree(
                call(hostDevice, "POST", base + "/moves", move, hostToken).body()
            );
            assertEquals("black", moved.path("omok").path("board").get(7).get(7).asString());
            assertEquals(1, moved.path("omok").path("moveCount").asInt());
            assertEquals(
                409,
                call(hostDevice, "PUT", base + "/omok-options", option, hostToken).statusCode()
            );
            // 다른 게임 주소로는 오목 방에 접근할 수 없습니다.
            assertEquals(
                404,
                call(
                    hostDevice,
                    "PUT",
                    "/api/games/othello/rooms/" + code + "/omok-options",
                    option,
                    hostToken
                ).statusCode()
            );
        } finally {
            first.run();
            second.run();
        }
    }

    // 뱀 방향 API가 게임별 주소에 연결되고, 방향 이름만 받아 서버 상태를 JSON으로 돌려주는지 확인합니다.
    @Test
    void snakeHttpQueuesDirectionsAndRejectsInvalidOrForeignRequests() throws Exception {
        String base = "/api/games/snake/rooms";
        var created = json.readTree(
            call(hostDevice, "POST", base, "{\"nickname\":\"host\"}", null).body()
        );
        String code = created.path("room").path("code").asString();
        String gameType = created.path("room").path("gameType").asString();
        String hostToken = created.path("token").asString();
        assertTrue(created.path("room").path("snake").isNull());
        base += "/" + code;
        var joined = call(guestDevice, "POST", base + "/players", "{\"nickname\":\"guest\"}", null);
        assertEquals(201, joined.statusCode());
        String guestToken = json.readTree(joined.body()).path("token").asString();
        readyAndStart(base, hostToken, guestToken);
        Runnable first = rooms.subscribe(code, gameType, hostToken, ignored -> {});
        Runnable second = rooms.subscribe(code, gameType, guestToken, ignored -> {});
        try {
            String up = "{\"direction\":\"UP\",\"gameNumber\":1}";
            assertEquals(401, call(hostDevice, "PUT", base + "/direction", up, null).statusCode());
            var invalid = call(
                hostDevice,
                "PUT",
                base + "/direction",
                "{\"direction\":\"BACK\",\"gameNumber\":1}",
                hostToken
            );
            assertEquals(400, invalid.statusCode());
            assertEquals("INVALID_DIRECTION", field(invalid.body(), "code"));
            var stale = call(
                hostDevice,
                "PUT",
                base + "/direction",
                "{\"direction\":\"UP\",\"gameNumber\":2}",
                hostToken
            );
            assertEquals(409, stale.statusCode());
            assertEquals("STALE_GAME", field(stale.body(), "code"));
            var turned = call(guestDevice, "PUT", base + "/direction", up, guestToken);
            assertEquals(200, turned.statusCode());
            var state = json.readTree(turned.body());
            var snake = state.path("snake");
            assertEquals(20, snake.path("width").asInt());
            assertEquals(2, snake.path("snakes").size());
            assertEquals("LEFT", snake.path("snakes").get(1).path("direction").asString());
            assertEquals(15, snake.path("snakes").get(1).path("body").get(0).path("x").asInt());
            assertTrue(state.path("othello").isNull());
            assertTrue(state.path("pong").isNull());
            assertFalse(turned.body().contains("token"));
            // 다른 게임 주소로는 뱀 방에 접근할 수 없습니다.
            assertEquals(
                404,
                call(
                    hostDevice,
                    "PUT",
                    "/api/games/pong/rooms/" + code + "/direction",
                    up,
                    hostToken
                ).statusCode()
            );
        } finally {
            first.run();
            second.run();
        }
    }

    // 커넥트 4가 오델로·오목과 같은 착수 주소에 열(col)만 보내 두고, 서버가 착지 행을 정하는지 확인합니다.
    @Test
    void connectFourHttpDropsIntoAColumnOnTheSameMovesRoute() throws Exception {
        String base = "/api/games/connect-four/rooms";
        var created = json.readTree(
            call(hostDevice, "POST", base, "{\"nickname\":\"host\"}", null).body()
        );
        String code = created.path("room").path("code").asString();
        String gameType = created.path("room").path("gameType").asString();
        String hostToken = created.path("token").asString();
        assertTrue(created.path("room").path("connectFour").isNull());
        base += "/" + code;
        var joined = call(guestDevice, "POST", base + "/players", "{\"nickname\":\"guest\"}", null);
        assertEquals(201, joined.statusCode());
        String guestToken = json.readTree(joined.body()).path("token").asString();
        var started = readyAndStart(base, hostToken, guestToken);
        assertEquals(6, started.path("connectFour").path("board").size());
        assertEquals(7, started.path("connectFour").path("board").get(0).size());
        Runnable first = rooms.subscribe(code, gameType, hostToken, ignored -> {});
        Runnable second = rooms.subscribe(code, gameType, guestToken, ignored -> {});
        try {
            int revision = rooms.state(code, gameType, hostToken).revision();
            String drop = "{\"col\":3,\"revision\":" + revision + "}";
            assertEquals(401, call(hostDevice, "POST", base + "/moves", drop, null).statusCode());
            assertEquals(
                400,
                call(
                    hostDevice,
                    "POST",
                    base + "/moves",
                    "{\"revision\":" + revision + "}",
                    hostToken
                ).statusCode()
            );
            assertEquals(
                409,
                call(guestDevice, "POST", base + "/moves", drop, guestToken).statusCode()
            );
            var moved = call(hostDevice, "POST", base + "/moves", drop, hostToken);
            assertEquals(200, moved.statusCode());
            var state = json.readTree(moved.body());
            var connectFour = state.path("connectFour");
            assertEquals("black", connectFour.path("board").get(5).get(3).asString());
            assertEquals(5, connectFour.path("lastMove").path("row").asInt());
            assertEquals("white", connectFour.path("currentTurn").asString());
            assertEquals(1, connectFour.path("moveCount").asInt());
            assertTrue(state.path("othello").isNull());
            assertTrue(state.path("omok").isNull());
            assertFalse(moved.body().contains("token"));
            // 다른 게임 주소로는 커넥트 4 방에 접근할 수 없습니다.
            assertEquals(
                404,
                call(
                    hostDevice,
                    "POST",
                    "/api/games/omok/rooms/" + code + "/moves",
                    drop,
                    hostToken
                ).statusCode()
            );
        } finally {
            first.run();
            second.run();
        }
    }

    @Test
    // 점프 업은 /jumps 경로로 방향과 누른 시간만 보내고, 서버가 계산한 궤적과 결과를 JSON으로 받습니다.
    void jumpUpHttpSendsDirectionAndChargeOnTheJumpsRoute() throws Exception {
        String base = "/api/games/jump-up/rooms";
        var created = json.readTree(
            call(hostDevice, "POST", base, "{\"nickname\":\"host\"}", null).body()
        );
        String code = created.path("room").path("code").asString();
        String gameType = created.path("room").path("gameType").asString();
        String hostToken = created.path("token").asString();
        assertTrue(created.path("room").path("jumpUp").isNull());
        base += "/" + code;
        var joined = call(guestDevice, "POST", base + "/players", "{\"nickname\":\"guest\"}", null);
        assertEquals(201, joined.statusCode());
        String guestToken = json.readTree(joined.body()).path("token").asString();
        var started = readyAndStart(base, hostToken, guestToken);
        var tower = started.path("jumpUp");
        assertEquals(0, tower.path("height").asInt());
        assertEquals(2, tower.path("platforms").size());
        assertEquals(18.0, tower.path("world").path("width").asDouble());
        assertEquals(
            tower.path("climbers").get(0).path("playerId").asString(),
            tower.path("currentPlayerId").asString()
        );
        // 다음 발판의 난수 시드는 응답에 담지 않습니다.
        assertFalse(started.toString().contains("seed"));
        Runnable first = rooms.subscribe(code, gameType, hostToken, ignored -> {});
        Runnable second = rooms.subscribe(code, gameType, guestToken, ignored -> {});
        try {
            int revision = rooms.state(code, gameType, hostToken).revision();
            String jump =
                "{\"direction\":\"LEFT\",\"chargeMillis\":0,\"gameNumber\":1,\"revision\":" +
                revision +
                "}";
            assertEquals(401, call(hostDevice, "POST", base + "/jumps", jump, null).statusCode());
            assertEquals(
                400,
                call(
                    hostDevice,
                    "POST",
                    base + "/jumps",
                    "{\"direction\":\"UP\",\"chargeMillis\":0,\"gameNumber\":1,\"revision\":" +
                        revision +
                        "}",
                    hostToken
                ).statusCode()
            );
            assertEquals(
                409,
                call(guestDevice, "POST", base + "/jumps", jump, guestToken).statusCode()
            );
            var jumped = call(hostDevice, "POST", base + "/jumps", jump, hostToken);
            assertEquals(200, jumped.statusCode());
            var state = json.readTree(jumped.body());
            var lastJump = state.path("jumpUp").path("lastJump");
            assertEquals(1, lastJump.path("number").asInt());
            assertEquals("LEFT", lastJump.path("direction").asString());
            assertEquals(0.0, lastJump.path("chargeMillis").asDouble());
            assertTrue(lastJump.path("frames").size() > 1);
            assertTrue(lastJump.path("frames").get(0).has("x"));
            assertTrue(lastJump.path("durationMillis").asLong() > 0);
            assertEquals(1, state.path("jumpUp").path("jumpCount").asInt());
            assertTrue(state.path("connectFour").isNull());
            assertFalse(jumped.body().contains("token"));
        } finally {
            first.run();
            second.run();
        }
    }

    // 입장한 두 사람이 대기실에서 준비 → 시작을 실제 HTTP로 요청해 첫 판을 만듭니다.
    // roomBase는 방 코드까지 포함한 경로이며, 시작 응답(방 상태)을 돌려줍니다.
    private JsonNode readyAndStart(String roomBase, String hostToken, String guestToken)
        throws Exception {
        var ready = call(guestDevice, "PUT", roomBase + "/ready", "{\"ready\":true}", guestToken);
        assertEquals(200, ready.statusCode());
        var started = call(hostDevice, "POST", roomBase + "/start", null, hostToken);
        assertEquals(200, started.statusCode());
        return json.readTree(started.body());
    }

    private HttpResponse<String> call(
        HttpClient client,
        String method,
        String path,
        String body,
        String token
    ) throws Exception {
        String route = path.startsWith("/api/") ? path : "/api/games/othello/rooms" + path;
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + route));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.header("Content-Type", "application/json");
        request.method(
            method,
            body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)
        );
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    // 이 테스트의 단순 문자열 필드만 추출하는 도우미입니다. 범용 JSON 파서로 사용하는 코드는 아닙니다.
    private String field(String json, String name) {
        var matcher = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        assertTrue(matcher.find(), "Missing field: " + name);
        return matcher.group(1);
    }
}
