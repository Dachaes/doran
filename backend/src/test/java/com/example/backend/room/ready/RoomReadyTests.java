package com.example.backend.room.ready;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.game.GameType;
import com.example.backend.room.RoomDtos.*;
import com.example.backend.room.RoomException;
import com.example.backend.room.RoomService;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

// 대기실의 준비(참가자)·시작(방장) 규칙을 HTTP 없이 서비스에서 직접 검사합니다.
class RoomReadyTests {

    private final RoomService rooms = new RoomService();

    private static void assertError(String code, Executable action) {
        assertEquals(code, assertThrows(RoomException.class, action).code());
    }

    @ParameterizedTest
    @EnumSource(GameType.class)
    // 모든 게임에서 두 번째 참가자가 들어와도 대기실에 머물고, 준비·시작 뒤에야 판이 만들어집니다.
    void everyGameWaitsForReadyAndStartAfterTheSecondPlayerJoins(GameType type) {
        Admission host = rooms.create("host", type.id());
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = rooms.join(code, gameType, "guest");

        RoomView joined = guest.room();
        assertEquals("waiting", joined.status());
        assertEquals(2, joined.players().size());
        assertTrue(joined.readyPlayerIds().isEmpty());
        // 오델로만 방을 만들 때 빈 보드가 있고, 나머지 게임은 시작 전까지 상태가 없습니다.
        assertNull(joined.mole());
        assertNull(joined.bell());
        assertNull(joined.pong());
        assertNull(joined.memory());
        assertNull(joined.omok());
        assertNull(joined.snake());
        assertNull(joined.connectFour());
        assertNull(joined.jumpUp());
        assertNull(joined.stackTower());
        // 정원이 찼으므로 대기실이라도 세 번째 사람은 들어올 수 없습니다.
        assertError("ROOM_FULL", () -> rooms.join(code, gameType, "third"));

        RoomView ready = rooms.ready(code, gameType, guest.token(), new ReadyRequest(true));
        assertEquals("waiting", ready.status());
        assertEquals(List.of(guest.playerId()), ready.readyPlayerIds());

        RoomView started = rooms.start(code, gameType, host.token());
        assertEquals("playing", started.status());
        assertEquals(1, started.gameNumber());
        assertTrue(started.readyPlayerIds().isEmpty());
        assertEquals(type == GameType.OTHELLO, started.othello() != null);
        assertEquals(type == GameType.MOLE, started.mole() != null);
        assertEquals(type == GameType.BELL, started.bell() != null);
        assertEquals(type == GameType.PONG, started.pong() != null);
        assertEquals(type == GameType.MEMORY, started.memory() != null);
        assertEquals(type == GameType.OMOK, started.omok() != null);
        assertEquals(type == GameType.SNAKE, started.snake() != null);
        assertEquals(type == GameType.CONNECT_FOUR, started.connectFour() != null);
        assertEquals(type == GameType.JUMP_UP, started.jumpUp() != null);
        assertEquals(type == GameType.STACK_TOWER, started.stackTower() != null);
    }

    @Test
    // 방장 혼자이거나, 상대가 준비하지 않았거나, 방장이 아닌 사람이 누르면 시작하지 않습니다.
    void onlyTheHostCanStartAndOnlyAfterEveryoneElseIsReady() {
        Admission host = rooms.create("host", "othello");
        String code = host.room().code();
        String gameType = host.room().gameType();
        assertError("NOT_ENOUGH_PLAYERS", () -> rooms.start(code, gameType, host.token()));

        Admission guest = rooms.join(code, gameType, "guest");
        assertError("PLAYERS_NOT_READY", () -> rooms.start(code, gameType, host.token()));
        assertError("NOT_HOST", () -> rooms.start(code, gameType, guest.token()));
        // 방장은 준비 대신 시작을 누릅니다.
        assertError("HOST_CANNOT_READY", () ->
            rooms.ready(code, gameType, host.token(), new ReadyRequest(true))
        );

        // 준비했다가 취소하면 다시 시작할 수 없습니다.
        rooms.ready(code, gameType, guest.token(), new ReadyRequest(true));
        rooms.ready(code, gameType, guest.token(), new ReadyRequest(false));
        assertError("PLAYERS_NOT_READY", () -> rooms.start(code, gameType, host.token()));
        assertEquals("waiting", rooms.state(code, gameType, host.token()).status());

        rooms.ready(code, gameType, guest.token(), new ReadyRequest(true));
        assertEquals("playing", rooms.start(code, gameType, host.token()).status());
    }

    @Test
    // 같은 상태를 반복 요청하면 버전을 올리지 않고, 잘못된 형식은 거절합니다.
    void readyIsIdempotentAndValidatesTheRequest() {
        Admission host = rooms.create("host", "othello");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = rooms.join(code, gameType, "guest");
        for (ReadyRequest input : new ReadyRequest[] { null, new ReadyRequest(null) }) {
            assertError("INVALID_READY", () -> rooms.ready(code, gameType, guest.token(), input));
        }
        assertError("INVALID_SESSION", () ->
            rooms.ready(code, gameType, "wrong", new ReadyRequest(true))
        );

        int before = rooms.state(code, gameType, host.token()).revision();
        RoomView ready = rooms.ready(code, gameType, guest.token(), new ReadyRequest(true));
        assertEquals(before + 1, ready.revision());
        assertEquals(
            ready.revision(),
            rooms.ready(code, gameType, guest.token(), new ReadyRequest(true)).revision()
        );
        RoomView cancelled = rooms.ready(code, gameType, guest.token(), new ReadyRequest(false));
        assertEquals(ready.revision() + 1, cancelled.revision());
        assertTrue(cancelled.readyPlayerIds().isEmpty());
        assertEquals(
            cancelled.revision(),
            rooms.ready(code, gameType, guest.token(), new ReadyRequest(false)).revision()
        );
    }

    @Test
    // 시작한 뒤 늦게 도착한 준비·시작 요청은 진행 중인 판을 바꾸지 않습니다.
    void readyAndStartAreRejectedOnceTheGameHasStarted() {
        Admission host = rooms.create("host", "whack-a-mole");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = rooms.join(code, gameType, "guest");
        rooms.ready(code, gameType, guest.token(), new ReadyRequest(true));
        RoomView started = rooms.start(code, gameType, host.token());

        assertError("NOT_WAITING", () -> rooms.start(code, gameType, host.token()));
        assertError("NOT_WAITING", () ->
            rooms.ready(code, gameType, guest.token(), new ReadyRequest(false))
        );
        assertEquals(started.revision(), rooms.state(code, gameType, host.token()).revision());
    }

    @Test
    // 준비 취소와 시작이 동시에 와도 잠금 안에서 순서대로 처리됩니다.
    // 어느 쪽이 먼저든 "시작됐는데 상대는 준비 취소 상태"인 결과는 생기지 않습니다.
    void simultaneousCancelAndStartNeverStartWithAnUnreadyPlayer() throws Exception {
        for (int attempt = 0; attempt < 20; attempt++) {
            Admission host = rooms.create("host", "othello");
            String code = host.room().code();
            String gameType = host.room().gameType();
            Admission guest = rooms.join(code, gameType, "guest");
            rooms.ready(code, gameType, guest.token(), new ReadyRequest(true));
            var barrier = new CyclicBarrier(2);
            try (var executor = Executors.newFixedThreadPool(2)) {
                var start = executor.submit(() -> {
                    barrier.await();
                    try {
                        rooms.start(code, gameType, host.token());
                        return true;
                    } catch (RoomException exception) {
                        assertEquals("PLAYERS_NOT_READY", exception.code());
                        return false;
                    }
                });
                var cancel = executor.submit(() -> {
                    barrier.await();
                    try {
                        rooms.ready(code, gameType, guest.token(), new ReadyRequest(false));
                        return true;
                    } catch (RoomException exception) {
                        assertEquals("NOT_WAITING", exception.code());
                        return false;
                    }
                });
                // 정확히 한쪽만 성공하고, 방 상태도 성공한 쪽의 결과와 같아야 합니다.
                boolean started = start.get();
                assertNotEquals(started, cancel.get());
                RoomView result = rooms.state(code, gameType, host.token());
                assertEquals(started ? "playing" : "waiting", result.status());
                assertTrue(result.readyPlayerIds().isEmpty());
            }
            rooms.leave(code, gameType, host.token());
        }
    }
}
