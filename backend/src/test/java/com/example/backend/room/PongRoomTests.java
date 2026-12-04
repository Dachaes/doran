package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.game.GameType;
import com.example.backend.room.RoomDtos.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class PongRoomTests {

    private final MutableClock clock = new MutableClock();
    private final RoomService rooms = new RoomService(clock);
    private final Admission host = rooms.create("host", "pong");
    private final String code = host.room().code();
    private final String gameType = host.room().gameType();
    private final Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");

    private RoomView state() {
        return rooms.state(code, gameType, host.token());
    }

    private void tick(long millis) {
        clock.now = clock.now.plusMillis(millis);
        rooms.tickRooms(GameType.PONG);
    }

    private void connect() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
    }

    @Test
    void authenticationValidationAndGameIsolationAreEnforced() {
        assertNull(host.room().pong());
        assertNull(host.room().othello());
        assertEquals("pong", rooms.preview(code).gameType());
        assertTrue(state().pong().paused());
        assertEquals(
            "INVALID_SESSION",
            assertThrows(RoomException.class, () ->
                rooms.paddle(code, gameType, "wrong", new PaddleRequest(500.0, 1))
            ).code()
        );
        assertEquals(
            "PLAYER_DISCONNECTED",
            assertThrows(RoomException.class, () ->
                rooms.paddle(code, gameType, host.token(), new PaddleRequest(500.0, 1))
            ).code()
        );
        connect();
        for (PaddleRequest invalid : new PaddleRequest[] {
            null,
            new PaddleRequest(null, 1),
            new PaddleRequest(Double.NaN, 1),
            new PaddleRequest(Double.POSITIVE_INFINITY, 1),
            new PaddleRequest(-1.0, 1),
            new PaddleRequest(801.0, 1),
            new PaddleRequest(400.0, null),
            new PaddleRequest(400.0, 0),
        }) {
            assertEquals(
                "INVALID_PADDLE",
                assertThrows(RoomException.class, () ->
                    rooms.paddle(code, gameType, host.token(), invalid)
                ).code()
            );
        }
        assertEquals(
            "STALE_GAME",
            assertThrows(RoomException.class, () ->
                rooms.paddle(code, gameType, host.token(), new PaddleRequest(400.0, 2))
            ).code()
        );
        assertEquals(
            "GAME_TYPE_MISMATCH",
            assertThrows(RoomException.class, () ->
                rooms.state(code, "othello", host.token())
            ).code()
        );
        Admission other = rooms.create("other", "othello");
        assertEquals(
            "WRONG_GAME",
            assertThrows(RoomException.class, () ->
                rooms.paddle(
                    other.room().code(),
                    other.room().gameType(),
                    other.token(),
                    new PaddleRequest(400.0, 1)
                )
            ).code()
        );
    }

    @Test
    void ticksPublishSameAuthoritativeStateAndOnlyMoveAuthenticatedPlayersPaddle() {
        var hostFrames = new ArrayList<RoomView>();
        var guestFrames = new ArrayList<RoomView>();
        rooms.subscribe(code, gameType, host.token(), hostFrames::add);
        tick(1000);
        assertEquals(1200, state().pong().serveRemainingMillis());
        rooms.subscribe(code, gameType, guest.token(), guestFrames::add);
        for (int i = 0; i < 100; i++) rooms.paddle(
            code,
            gameType,
            guest.token(),
            new PaddleRequest(800.0, 1)
        );
        assertEquals(400, state().pong().paddles().getLast().x());
        tick(20);
        assertEquals(720, state().pong().paddles().getLast().x(), 1e-6);
        assertEquals(400, state().pong().paddles().getFirst().x());
        assertEquals(state().pong(), hostFrames.getLast().pong());
        assertEquals(hostFrames.getLast(), guestFrames.getLast());
        assertTrue(state().revision() > guest.room().revision());
    }

    @Test
    void socketInputOnlyChangesTargetAndIgnoresLateInputWithoutClosing() {
        // 두 사람이 연결되기 전 입력은 오류 없이 버립니다.
        rooms.steerPaddle(code, gameType, host.token(), new PaddleRequest(700.0, 1));
        var hostFrames = new ArrayList<RoomView>();
        rooms.subscribe(code, gameType, host.token(), hostFrames::add);
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        tick(20);
        assertEquals(400, state().pong().paddles().getFirst().x());
        // 입력은 방송하거나 버전을 올리지 않고, 다음 tick에 최신 목표로 한 번에 이동합니다.
        int frames = hostFrames.size();
        long revision = state().revision();
        for (int i = 0; i < 100; i++) rooms.steerPaddle(
            code,
            gameType,
            guest.token(),
            new PaddleRequest(800.0, 1)
        );
        assertEquals(frames, hostFrames.size());
        assertEquals(revision, state().revision());
        assertEquals(400, state().pong().paddles().getLast().x());
        tick(20);
        assertEquals(720, state().pong().paddles().getLast().x(), 1e-6);
        assertEquals(frames + 1, hostFrames.size());
        // 지난 판 번호로 늦게 도착한 입력은 무시합니다.
        rooms.steerPaddle(code, gameType, guest.token(), new PaddleRequest(100.0, 2));
        tick(20);
        assertEquals(720, state().pong().paddles().getLast().x(), 1e-6);
        // 형식이 잘못된 실시간 입력은 연결을 끊는 오류 대신 버립니다. 목표·버전·방송 모두 그대로입니다.
        // HTTP 입력(paddle)은 같은 값을 INVALID_PADDLE로 거절합니다(위쪽 HTTP 검증 테스트).
        int before = state().revision();
        for (PaddleRequest invalid : new PaddleRequest[] {
            null,
            new PaddleRequest(null, 1),
            new PaddleRequest(801.0, 1),
            new PaddleRequest(400.0, null),
        }) {
            assertDoesNotThrow(() -> rooms.steerPaddle(code, gameType, host.token(), invalid));
        }
        assertEquals(before, state().revision());
        tick(20);
        assertEquals(720, state().pong().paddles().getLast().x(), 1e-6);
        // 방이 없거나 토큰이 틀린 것은 복구할 수 없으므로 실시간 입력에서도 오류로 알립니다.
        assertEquals(
            "INVALID_SESSION",
            assertThrows(RoomException.class, () ->
                rooms.steerPaddle(code, gameType, "wrong", new PaddleRequest(400.0, 1))
            ).code()
        );
    }

    @Test
    void lastDisconnectPausesAndResumePreservesMatchWithoutElapsedCatchup() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        Runnable old = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        Runnable current = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        old.run();
        assertFalse(state().pong().paused());
        for (int i = 0; i < 100; i++) tick(20);
        current.run();
        var paused = state().pong();
        assertTrue(paused.paused());
        tick(30000);
        assertEquals(paused, state().pong());
        assertEquals(
            "PLAYER_DISCONNECTED",
            assertThrows(RoomException.class, () ->
                rooms.paddle(code, gameType, host.token(), new PaddleRequest(700.0, 1))
            ).code()
        );
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        assertFalse(state().pong().paused());
        assertEquals(paused.ball(), state().pong().ball());
        assertEquals(paused.paddles(), state().pong().paddles());
        assertEquals(paused.servingPlayerId(), state().pong().servingPlayerId());
        tick(20);
        assertNotEquals(paused.ball(), state().pong().ball());
    }

    @Test
    void sevenPointsAndBothRematchVotesResetMatchWithHostServingAndRejectOldInput() {
        connect();
        rooms.paddle(code, gameType, guest.token(), new PaddleRequest(0.0, 1));
        for (int i = 0; i < 2000 && !state().pong().finished(); i++) tick(20);
        RoomView ended = state();
        assertEquals("finished", ended.status());
        assertEquals(host.playerId(), ended.pong().winnerPlayerId());
        rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        assertEquals(ended.pong(), state().pong());
        RoomView next = rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        assertEquals(2, next.gameNumber());
        assertEquals("playing", next.status());
        assertTrue(next.revision() > ended.revision());
        assertEquals(host.playerId(), next.pong().servingPlayerId());
        assertTrue(
            next
                .pong()
                .paddles()
                .stream()
                .allMatch(paddle -> paddle.score() == 0 && paddle.x() == 400)
        );
        assertTrue(next.rematchReadyPlayerIds().isEmpty());
        assertEquals(1200, next.pong().serveRemainingMillis());
        assertEquals(
            "STALE_GAME",
            assertThrows(RoomException.class, () ->
                rooms.paddle(code, gameType, guest.token(), new PaddleRequest(700.0, 1))
            ).code()
        );
    }

    @Test
    void timeoutAndExplicitLeaveKeepFinalStateWithoutInventingWinner() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        Runnable disconnect = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        tick(20);
        disconnect.run();
        var paused = state().pong();
        tick(120000);
        assertEquals("closed", state().status());
        assertEquals("reconnect_timeout", state().closeReason());
        assertEquals(paused, state().pong());
        assertNull(state().pong().winnerPlayerId());
        assertEquals(
            "ROOM_CLOSED",
            assertThrows(RoomException.class, () ->
                rooms.paddle(code, gameType, host.token(), new PaddleRequest(400.0, 1))
            ).code()
        );
        var other = rooms.create("other", "pong");
        RoomTestSupport.joinAndStart(rooms, other, "friend");
        var before = rooms
            .state(other.room().code(), other.room().gameType(), other.token())
            .pong();
        rooms.leave(other.room().code(), other.room().gameType(), other.token());
        tick(20);
        assertEquals(
            before,
            rooms.state(other.room().code(), other.room().gameType(), other.token()).pong()
        );
    }

    private static final class MutableClock extends Clock {

        Instant now = Instant.parse("2026-11-28T00:00:00Z");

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
