package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.room.RoomDtos.*;
import com.example.backend.stacktower.StackTowerState;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

// 스택 타워 방의 입력 검증·차례·시작 대기·재대결 흐름을 서비스 단위로 검사합니다. 층 규칙은 stacktower 패키지 테스트가 맡습니다.
class StackTowerRoomTests {

    private final MutableClock clock = new MutableClock();
    private final RoomService rooms = new RoomService(clock);
    private final Admission host = rooms.create("host", "stack-tower");
    private final String code = host.room().code();
    private final String gameType = host.room().gameType();
    private final Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");

    private RoomView state() {
        return rooms.state(code, gameType, host.token());
    }

    // 두 참가자를 연결하고 틱을 돌려 첫 층의 출발 시각을 정한 뒤, 층이 움직이는 시각으로 시계를 옮깁니다.
    private void begin() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        rooms.tickRooms(com.example.backend.game.GameType.STACK_TOWER);
        clock.now = state().stackTower().moving().startsAt();
    }

    private String tokenOf(String playerId) {
        return playerId.equals(host.playerId()) ? host.token() : guest.token();
    }

    private DropRequest request() {
        RoomView room = state();
        return new DropRequest(room.gameNumber(), room.stackTower().dropCount(), null);
    }

    private String errorCode(Runnable action) {
        return assertThrows(RoomException.class, action::run).code();
    }

    @Test
    // 시작하면 스택 타워 상태만 생기고 방장이 1P로 먼저 쌓습니다. 출발 시각은 첫 tick에서 정해집니다.
    void startingCreatesOnlyStackTowerStateWithHostFirst() {
        RoomView started = guest.room();
        assertEquals("stack-tower", started.gameType());
        assertNotNull(started.stackTower());
        assertNull(started.jumpUp());
        assertNull(started.othello());
        assertEquals(host.playerId(), started.stackTower().currentPlayerId());
        assertNull(started.stackTower().moving().startsAt());
        begin();
        assertNotNull(state().stackTower().moving().startsAt());
    }

    @Test
    // 형식이 틀린 요청, 지난 판, 오래된 횟수는 판을 바꾸지 않고 거절합니다.
    void rejectsInvalidAndStaleRequests() {
        begin();
        String token = host.token();
        assertEquals("INVALID_DROP", errorCode(() -> rooms.drop(code, gameType, token, null)));
        assertEquals(
            "INVALID_DROP",
            errorCode(() -> rooms.drop(code, gameType, token, new DropRequest(null, 0, null)))
        );
        assertEquals(
            "INVALID_DROP",
            errorCode(() -> rooms.drop(code, gameType, token, new DropRequest(1, null, null)))
        );
        assertEquals(
            "INVALID_DROP",
            errorCode(() -> rooms.drop(code, gameType, token, new DropRequest(1, -1, null)))
        );
        assertEquals(
            "INVALID_DROP",
            errorCode(() -> rooms.drop(code, gameType, token, new DropRequest(1, 0, -1L)))
        );
        assertEquals(
            "STALE_GAME",
            errorCode(() -> rooms.drop(code, gameType, token, new DropRequest(2, 0, null)))
        );
        assertEquals(
            "STALE_ROOM",
            errorCode(() -> rooms.drop(code, gameType, token, new DropRequest(1, 3, null)))
        );
        assertEquals(0, state().stackTower().dropCount());
    }

    @Test
    // 상대 차례의 입력과 층이 움직이기 전의 입력은 거절하고 판을 바꾸지 않습니다.
    void rejectsOutOfTurnAndBeforeTheBlockMoves() {
        begin();
        assertEquals(
            "NOT_YOUR_TURN",
            errorCode(() -> rooms.drop(code, gameType, guest.token(), request()))
        );
        clock.now = clock.now.minusMillis(1);
        assertEquals(
            "BLOCK_NOT_MOVING",
            errorCode(() -> rooms.drop(code, gameType, host.token(), request()))
        );
        assertEquals(0, state().stackTower().dropCount());
    }

    @Test
    // 떨어뜨리면 층이 쌓이고 차례가 넘어가며, 같은 요청을 다시 보내면 오래된 입력으로 거절합니다.
    void dropStacksALayerAndPassesTheTurn() {
        begin();
        DropRequest first = request();
        RoomView after = rooms.drop(code, gameType, host.token(), first);
        StackTowerState game = after.stackTower();
        assertEquals(1, game.dropCount());
        assertEquals(guest.playerId(), game.currentPlayerId());
        assertNotNull(game.lastDrop());
        if (!game.finished()) {
            assertEquals(1, game.height());
        }
        assertEquals(
            "STALE_ROOM",
            errorCode(() -> rooms.drop(code, gameType, host.token(), first))
        );
    }

    @Test
    // 화면에서 누른 시각(pressedAt)을 보내면 요청이 늦게 도착해도 그 시각의 위치로 판정합니다.
    // 1층은 출발 순간 오른쪽 끝(maxLeft)에 있으므로, 출발 순간에 누르고 100ms 뒤 도착해도 maxLeft에 놓입니다.
    void dropIsJudgedAtThePressedTimeWithinTheLatencyWindow() {
        begin();
        StackTowerState.Moving moving = state().stackTower().moving();
        Instant startsAt = moving.startsAt();
        clock.now = startsAt.plusMillis(100);
        RoomView room = state();
        RoomView after = rooms.drop(
            code,
            gameType,
            host.token(),
            new DropRequest(
                room.gameNumber(),
                room.stackTower().dropCount(),
                startsAt.toEpochMilli()
            )
        );
        assertEquals(moving.maxLeft(), after.stackTower().lastDrop().droppedLeft(), 1e-9);
    }

    @Test
    // 판이 끝나면 더 떨어뜨릴 수 없습니다. 기권으로 끝낸 판도 마찬가지입니다.
    void finishedGameRejectsDrops() {
        begin();
        rooms.forfeit(code, gameType, guest.token(), new ForfeitRequest(1));
        assertEquals(
            "NOT_PLAYING",
            errorCode(() -> rooms.drop(code, gameType, host.token(), request()))
        );
    }

    @Test
    // 다른 게임의 방에서는 쓸 수 없습니다.
    void otherGameRoomsRejectDrops() {
        Admission other = rooms.create("other", "othello");
        assertEquals(
            "WRONG_GAME",
            errorCode(() ->
                rooms.drop(
                    other.room().code(),
                    other.room().gameType(),
                    other.token(),
                    new DropRequest(1, 0, null)
                )
            )
        );
    }

    private static final class MutableClock extends Clock {

        Instant now = Instant.parse("2026-12-03T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
