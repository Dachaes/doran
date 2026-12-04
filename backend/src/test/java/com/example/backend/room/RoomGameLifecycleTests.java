package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.game.GameType;
import com.example.backend.room.RoomDtos.RoomView;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

// 게임 종류마다 다른 생성·연결 분기가 다시 생기지 않도록 같은 방 수명을 모든 게임에 적용합니다.
class RoomGameLifecycleTests {

    @ParameterizedTest
    @EnumSource(GameType.class)
    void onlySelectedGameStateIsExposedAndReconnectKeepsTheSameMatch(GameType type) {
        MutableClock clock = new MutableClock();
        RoomService rooms = new RoomService(clock);
        var host = rooms.create("host", type.id());
        String code = host.room().code();
        String gameType = host.room().gameType();
        var guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        var frames = new ArrayList<RoomView>();
        rooms.subscribe(code, gameType, host.token(), frames::add);
        Runnable disconnect = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        RoomView started = rooms.state(code, gameType, host.token());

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

        disconnect.run();
        RoomView paused = rooms.state(code, gameType, host.token());
        clock.now = clock.now.plusSeconds(30);
        rooms.tickRooms(type);
        assertEquals(paused.revision(), rooms.state(code, gameType, host.token()).revision());
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        RoomView resumed = rooms.state(code, gameType, host.token());
        assertEquals("playing", resumed.status());
        assertEquals(1, resumed.gameNumber());
        assertEquals(started.players(), resumed.players());
        assertTrue(resumed.revision() > paused.revision());
        assertTrue(
            resumed
                .presence()
                .stream()
                .allMatch(player -> player.connected())
        );
        assertEquals(resumed.revision(), frames.getLast().revision());
    }

    @ParameterizedTest
    @EnumSource(value = GameType.class, names = { "MOLE", "BELL", "PONG", "MEMORY", "SNAKE" })
    void tickerClosesExpiredRoomsBeforeAdvancingOrScoring(GameType type) {
        MutableClock clock = new MutableClock();
        RoomService rooms = new RoomService(clock);
        var host = rooms.create("host", type.id());
        String code = host.room().code();
        String gameType = host.room().gameType();
        var guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        var frames = new ArrayList<RoomView>();
        rooms.subscribe(code, gameType, host.token(), frames::add);
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        clock.now = host.room().expiresAt();
        rooms.tickRooms(type);

        RoomView closed = frames.getLast();
        assertEquals("closed", closed.status());
        assertEquals("expired", closed.closeReason());
        if (closed.mole() != null) assertFalse(closed.mole().finished());
        if (closed.bell() != null) assertFalse(closed.bell().finished());
        if (closed.pong() != null) assertFalse(closed.pong().finished());
        if (closed.memory() != null) assertFalse(closed.memory().finished());
        if (closed.snake() != null) assertFalse(closed.snake().finished());
        int count = frames.size();
        rooms.tickRooms(type);
        assertEquals(count, frames.size());
    }

    // 실제로 기다리지 않고 연결 복귀와 만료의 경계 시각을 재현합니다.
    private static class MutableClock extends Clock {

        Instant now = Instant.parse("2026-11-28T00:00:00Z");

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId zone) {
            return this;
        }

        public Instant instant() {
            return now;
        }
    }
}
