package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.game.GameType;
import com.example.backend.room.RoomDtos.*;
import com.example.backend.snake.Direction;
import com.example.backend.snake.SnakeMatch;
import com.example.backend.snake.SnakeState;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class SnakeRoomTests {

    private final MutableClock clock = new MutableClock();
    private final RoomService rooms = new RoomService(clock);
    private final Admission host = rooms.create("host", "snake");
    private final String code = host.room().code();
    private final String gameType = host.room().gameType();
    private final Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");

    private RoomView state() {
        return rooms.state(code, gameType, host.token());
    }

    // 실제 스케줄러처럼 25ms 간격으로 시간을 흘리며 방을 진행합니다.
    private void tick(long millis) {
        for (long passed = 0; passed < millis; passed += 25) {
            clock.now = clock.now.plusMillis(Math.min(25, millis - passed));
            rooms.tickRooms(GameType.SNAKE);
        }
    }

    private void connect() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
    }

    private static SnakeState.Snake snakeOf(RoomView view, String playerId) {
        return view
            .snake()
            .snakes()
            .stream()
            .filter(snake -> snake.playerId().equals(playerId))
            .findFirst()
            .orElseThrow();
    }

    // 요청이 거절될 때의 오류 코드를 꺼냅니다.
    private static String errorCode(Runnable action) {
        return assertThrows(RoomException.class, action::run).code();
    }

    @Test
    void authenticationValidationAndGameIsolationAreEnforced() {
        assertNull(host.room().snake());
        assertNull(host.room().othello());
        assertEquals("snake", rooms.preview(code).gameType());
        assertTrue(state().snake().paused());
        assertNull(state().pong());
        assertEquals(
            "INVALID_SESSION",
            errorCode(() -> rooms.direction(code, gameType, "wrong", new DirectionRequest("UP", 1)))
        );
        // 두 사람이 모두 연결되기 전에는 방향을 바꿀 수 없습니다.
        assertEquals(
            "PLAYER_DISCONNECTED",
            errorCode(() ->
                rooms.direction(code, gameType, host.token(), new DirectionRequest("UP", 1))
            )
        );
        connect();
        for (DirectionRequest invalid : new DirectionRequest[] {
            null,
            new DirectionRequest(null, 1),
            new DirectionRequest("up", 1),
            new DirectionRequest("NORTH", 1),
            new DirectionRequest("", 1),
            new DirectionRequest("UP", null),
            new DirectionRequest("UP", 0),
        }) {
            assertEquals(
                "INVALID_DIRECTION",
                errorCode(() -> rooms.direction(code, gameType, host.token(), invalid))
            );
        }
        assertEquals(
            "STALE_GAME",
            errorCode(() ->
                rooms.direction(code, gameType, host.token(), new DirectionRequest("UP", 2))
            )
        );
        assertEquals(
            "GAME_TYPE_MISMATCH",
            errorCode(() -> rooms.state(code, "pong", host.token()))
        );
        Admission other = rooms.create("other", "pong");
        assertEquals(
            "WRONG_GAME",
            errorCode(() ->
                rooms.direction(
                    other.room().code(),
                    other.room().gameType(),
                    other.token(),
                    new DirectionRequest("UP", 1)
                )
            )
        );
        // 대기실(상대 미입장)도 진행 중이 아니므로 거절합니다.
        Admission waiting = rooms.create("alone", "snake");
        assertEquals(
            "NOT_PLAYING",
            errorCode(() ->
                rooms.direction(
                    waiting.room().code(),
                    waiting.room().gameType(),
                    waiting.token(),
                    new DirectionRequest("UP", 1)
                )
            )
        );
    }

    @Test
    void ticksPublishTheSameStateToBothPlayersAndOnlyTurnTheAuthenticatedSnake() {
        var hostFrames = new ArrayList<RoomView>();
        var guestFrames = new ArrayList<RoomView>();
        rooms.subscribe(code, gameType, host.token(), hostFrames::add);
        // 한 사람만 연결된 동안은 카운트다운이 흐르지 않습니다.
        tick(5000);
        assertEquals(SnakeMatch.COUNTDOWN_MILLIS, state().snake().countdownRemainingMillis());
        rooms.subscribe(code, gameType, guest.token(), guestFrames::add);
        // 카운트다운 중에도 방향을 미리 정할 수 있습니다. 같은 요청을 반복해도 한 번만 예약됩니다.
        for (int i = 0; i < 10; i++) rooms.direction(
            code,
            gameType,
            guest.token(),
            new DirectionRequest("UP", 1)
        );
        tick(SnakeMatch.COUNTDOWN_MILLIS);
        RoomView started = state();
        assertEquals(0, started.snake().countdownRemainingMillis());
        int framesBefore = hostFrames.size();
        tick(SnakeMatch.TICK_MILLIS);
        RoomView moved = state();
        assertEquals(Direction.UP, snakeOf(moved, guest.playerId()).direction());
        assertEquals(Direction.RIGHT, snakeOf(moved, host.playerId()).direction());
        assertEquals(
            new SnakeState.Point(15, 13),
            snakeOf(moved, guest.playerId()).body().getFirst()
        );
        assertEquals(new SnakeState.Point(5, 5), snakeOf(moved, host.playerId()).body().getFirst());
        // 한 칸 전진마다 한 번 방송하고, 두 사람은 같은 상태를 받습니다.
        assertEquals(framesBefore + 1, hostFrames.size());
        assertEquals(moved, hostFrames.getLast());
        assertEquals(hostFrames.getLast(), guestFrames.getLast());
        assertTrue(moved.revision() > started.revision());
    }

    @Test
    void socketInputOnlyQueuesTheTurnAndIgnoresLateInputWithoutClosing() {
        // 두 사람이 연결되기 전 입력은 오류 없이 버립니다.
        rooms.steerSnake(code, gameType, host.token(), new DirectionRequest("DOWN", 1));
        var hostFrames = new ArrayList<RoomView>();
        rooms.subscribe(code, gameType, host.token(), hostFrames::add);
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        tick(SnakeMatch.COUNTDOWN_MILLIS + SnakeMatch.TICK_MILLIS);
        assertEquals(Direction.RIGHT, snakeOf(state(), host.playerId()).direction());
        // 입력은 방송하거나 버전을 올리지 않고, 다음 전진에서 반영됩니다.
        int frames = hostFrames.size();
        int revision = state().revision();
        rooms.steerSnake(code, gameType, host.token(), new DirectionRequest("DOWN", 1));
        assertEquals(frames, hostFrames.size());
        assertEquals(revision, state().revision());
        tick(SnakeMatch.TICK_MILLIS);
        assertEquals(Direction.DOWN, snakeOf(state(), host.playerId()).direction());
        // 지난 판 번호로 늦게 도착한 입력은 무시합니다.
        rooms.steerSnake(code, gameType, host.token(), new DirectionRequest("LEFT", 2));
        tick(SnakeMatch.TICK_MILLIS);
        assertEquals(Direction.DOWN, snakeOf(state(), host.playerId()).direction());
        // 형식이 잘못된 실시간 입력은 연결을 끊는 오류 대신 버립니다. 예약된 방향은 그대로입니다.
        // HTTP 입력(direction)은 같은 값을 INVALID_DIRECTION으로 거절합니다.
        for (DirectionRequest invalid : new DirectionRequest[] {
            null,
            new DirectionRequest(null, 1),
            new DirectionRequest("SIDEWAYS", 1),
            new DirectionRequest("LEFT", null),
        }) {
            assertDoesNotThrow(() -> rooms.steerSnake(code, gameType, host.token(), invalid));
        }
        tick(SnakeMatch.TICK_MILLIS);
        assertEquals(Direction.DOWN, snakeOf(state(), host.playerId()).direction());
        // 방이 없거나 토큰이 틀린 것은 복구할 수 없으므로 실시간 입력에서도 오류로 알립니다.
        assertEquals(
            "INVALID_SESSION",
            errorCode(() ->
                rooms.steerSnake(code, gameType, "wrong", new DirectionRequest("LEFT", 1))
            )
        );
    }

    @Test
    void lastDisconnectPausesAndResumePreservesTheBoardWithoutCatchingUp() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        Runnable old = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        Runnable current = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        // 같은 참가자의 이전 연결이 닫혀도 새 연결이 남아 있으면 계속 진행합니다.
        old.run();
        assertFalse(state().snake().paused());
        tick(SnakeMatch.COUNTDOWN_MILLIS + 2 * SnakeMatch.TICK_MILLIS);
        current.run();
        var paused = state().snake();
        assertTrue(paused.paused());
        tick(30000);
        assertEquals(paused, state().snake());
        assertEquals(
            "PLAYER_DISCONNECTED",
            errorCode(() ->
                rooms.direction(code, gameType, host.token(), new DirectionRequest("UP", 1))
            )
        );
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        assertFalse(state().snake().paused());
        assertEquals(paused.snakes(), state().snake().snakes());
        assertEquals(paused.foods(), state().snake().foods());
        tick(SnakeMatch.TICK_MILLIS);
        assertNotEquals(paused.snakes(), state().snake().snakes());
    }

    @Test
    void crashFinishesTheRoomAndBothRematchVotesStartAFreshBoard() {
        connect();
        // 방장이 위로 꺾으면 위쪽 벽까지 6칸이라 아래쪽에 있는 손님보다 먼저 부딪힙니다.
        rooms.direction(code, gameType, host.token(), new DirectionRequest("UP", 1));
        for (int i = 0; i < 400 && !state().snake().finished(); i++) tick(25);
        RoomView ended = state();
        assertEquals("finished", ended.status());
        assertEquals(guest.playerId(), ended.snake().winnerPlayerId());
        assertFalse(ended.snake().draw());
        assertFalse(snakeOf(ended, host.playerId()).alive());
        assertEquals(
            "NOT_PLAYING",
            errorCode(() ->
                rooms.direction(code, gameType, guest.token(), new DirectionRequest("UP", 1))
            )
        );
        rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        assertEquals(ended.snake(), state().snake());
        RoomView next = rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        assertEquals(2, next.gameNumber());
        assertEquals("playing", next.status());
        assertTrue(next.revision() > ended.revision());
        assertTrue(next.rematchReadyPlayerIds().isEmpty());
        assertEquals(SnakeMatch.COUNTDOWN_MILLIS, next.snake().countdownRemainingMillis());
        assertTrue(
            next
                .snake()
                .snakes()
                .stream()
                .allMatch(snake -> snake.alive() && snake.score() == 0 && snake.body().size() == 3)
        );
        assertNull(next.snake().winnerPlayerId());
        assertEquals(
            "STALE_GAME",
            errorCode(() ->
                rooms.direction(code, gameType, guest.token(), new DirectionRequest("UP", 1))
            )
        );
        // 아무도 꺾지 않으면 두 뱀이 같은 틱에 맞은편 벽에 닿아 무승부로 끝납니다.
        for (int i = 0; i < 400 && !state().snake().finished(); i++) tick(25);
        assertEquals("finished", state().status());
        assertTrue(state().snake().draw());
        assertNull(state().snake().winnerPlayerId());
    }

    @Test
    void timeoutAndExplicitLeaveKeepTheFinalBoardWithoutInventingAWinner() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        Runnable disconnect = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        tick(SnakeMatch.COUNTDOWN_MILLIS + SnakeMatch.TICK_MILLIS);
        disconnect.run();
        var paused = state().snake();
        clock.now = clock.now.plusSeconds(120);
        rooms.tickRooms(GameType.SNAKE);
        assertEquals("closed", state().status());
        assertEquals("reconnect_timeout", state().closeReason());
        assertEquals(paused, state().snake());
        assertNull(state().snake().winnerPlayerId());
        assertFalse(state().snake().finished());
        assertEquals(
            "ROOM_CLOSED",
            errorCode(() ->
                rooms.direction(code, gameType, host.token(), new DirectionRequest("UP", 1))
            )
        );
        var other = rooms.create("other", "snake");
        RoomTestSupport.joinAndStart(rooms, other, "friend");
        var before = rooms
            .state(other.room().code(), other.room().gameType(), other.token())
            .snake();
        rooms.leave(other.room().code(), other.room().gameType(), other.token());
        tick(500);
        assertEquals(
            before,
            rooms.state(other.room().code(), other.room().gameType(), other.token()).snake()
        );
    }

    private static final class MutableClock extends Clock {

        Instant now = Instant.parse("2026-12-02T00:00:00Z");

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
