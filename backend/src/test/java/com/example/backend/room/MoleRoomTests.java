package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.game.GameType;
import com.example.backend.mole.MoleState;
import com.example.backend.room.RoomDtos.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class MoleRoomTests {

    private final MutableClock clock = new MutableClock();
    private final RoomService rooms = new RoomService(clock);
    private final Admission host = rooms.create("host", "whack-a-mole");
    private final Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
    private final String code = host.room().code();
    private final String gameType = host.room().gameType();

    private RoomView start() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        clock.advance(3000);
        rooms.tickRooms(GameType.MOLE);
        return rooms.state(code, gameType, host.token());
    }

    private List<MoleState.Target> active(RoomView room) {
        return room
            .mole()
            .holes()
            .stream()
            .filter(target -> target != null && target.claimedBy() == null)
            .toList();
    }

    @Test
    void sharedTargetCanOnlyBeScoredOnceUnderConcurrentRequests() throws Exception {
        RoomView started = start();
        assertEquals("whack-a-mole", rooms.preview(code).gameType());
        assertEquals(16, started.mole().holes().size());
        assertEquals(3, active(started).size());
        var target = active(started).getFirst();
        var request = new HitRequest(target.hole(), target.id(), 1);
        var go = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = executor.submit(() -> {
                go.await();
                return rooms.hit(code, gameType, host.token(), request);
            });
            var two = executor.submit(() -> {
                go.await();
                return rooms.hit(code, gameType, guest.token(), request);
            });
            go.countDown();
            one.get();
            two.get();
        }
        var result = rooms.state(code, gameType, host.token());
        assertEquals(100, result.mole().scores().stream().mapToInt(MoleState.Score::score).sum());
        assertEquals(1, result.mole().scores().stream().mapToInt(MoleState.Score::hits).sum());
        assertEquals(0, result.mole().scores().stream().mapToInt(MoleState.Score::misses).sum());
        assertEquals(started.revision() + 1, result.revision());
        assertThrows(UnsupportedOperationException.class, () -> result.mole().holes().set(0, null));
        assertNull(target.claimedBy()); // Earlier snapshots remain unchanged.
    }

    @Test
    void countdownWaitsForBothConnectionsAndRejectsPrematureScoring() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        clock.advance(10000);
        rooms.tickRooms(GameType.MOLE);
        assertNull(rooms.state(code, gameType, host.token()).mole().startsAt());
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        RoomView countdown = rooms.state(code, gameType, host.token());
        assertEquals(clock.instant().plusSeconds(3), countdown.mole().startsAt());
        rooms.hit(code, gameType, host.token(), new HitRequest(0, null, 1));
        assertEquals(
            0,
            rooms.state(code, gameType, host.token()).mole().scores().getFirst().misses()
        );
        assertTrue(countdown.mole().holes().stream().allMatch(java.util.Objects::isNull));
    }

    @Test
    void combosEarnBonusAndStaleOrClaimedTargetsDoNotBreakThem() {
        RoomView started = start();
        var targets = active(started);
        for (var target : targets) {
            rooms.hit(code, gameType, host.token(), new HitRequest(target.hole(), target.id(), 1));
        }
        RoomView scored = rooms.state(code, gameType, host.token());
        assertEquals(325, scored.mole().scores().getFirst().score());
        assertEquals(3, scored.mole().scores().getFirst().combo());
        var old = targets.getFirst();
        rooms.hit(code, gameType, host.token(), new HitRequest(old.hole(), old.id(), 1));
        assertEquals(
            3,
            rooms.state(code, gameType, host.token()).mole().scores().getFirst().combo()
        );
        int empty = 0;
        while (scored.mole().holes().get(empty) != null) empty++;
        rooms.hit(code, gameType, host.token(), new HitRequest(empty, null, 1));
        var missed = rooms.state(code, gameType, host.token()).mole().scores().getFirst();
        assertEquals(0, missed.combo());
        assertEquals(3, missed.bestCombo());
        assertEquals(325, missed.score());
        assertEquals(1, missed.misses());
    }

    @Test
    void differentTargetsDoNotConflictOnRoomRevisionAndExpiredTargetsAreHarmless() {
        var targets = active(start());
        rooms.hit(
            code,
            gameType,
            host.token(),
            new HitRequest(targets.get(0).hole(), targets.get(0).id(), 1)
        );
        rooms.hit(
            code,
            gameType,
            guest.token(),
            new HitRequest(targets.get(1).hole(), targets.get(1).id(), 1)
        );
        clock.advance(2000);
        rooms.hit(
            code,
            gameType,
            host.token(),
            new HitRequest(targets.get(2).hole(), targets.get(2).id(), 1)
        );
        var result = rooms.state(code, gameType, host.token());
        assertEquals(
            List.of(100, 100),
            result.mole().scores().stream().map(MoleState.Score::score).toList()
        );
        assertEquals(1, result.mole().scores().getFirst().combo());
    }

    @Test
    void clockPausesOnDisconnectAndResumesWithScoresAndTargetsIntact() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        Runnable guestConnection = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        clock.advance(3000);
        rooms.tickRooms(GameType.MOLE);
        var before = rooms.state(code, gameType, host.token());
        var target = active(before).getFirst();
        rooms.hit(code, gameType, host.token(), new HitRequest(target.hole(), target.id(), 1));
        clock.advance(400);
        guestConnection.run();
        var paused = rooms.state(code, gameType, host.token());
        assertNotNull(paused.mole().pausedAt());
        assertEquals(
            "PLAYER_DISCONNECTED",
            assertThrows(RoomException.class, () ->
                rooms.hit(code, gameType, host.token(), new HitRequest(0, null, 1))
            ).code()
        );
        clock.advance(40000);
        rooms.tickRooms(GameType.MOLE);
        assertEquals("playing", rooms.state(code, gameType, host.token()).status());
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        var resumed = rooms.state(code, gameType, host.token());
        assertNull(resumed.mole().pausedAt());
        assertEquals(paused.mole().endsAt().plusSeconds(40), resumed.mole().endsAt());
        assertEquals(paused.mole().scores(), resumed.mole().scores());
        clock.now = resumed.mole().endsAt();
        rooms.tickRooms(GameType.MOLE);
        assertEquals("finished", rooms.state(code, gameType, host.token()).status());
    }

    @Test
    // 다른 HTTP 게임 입력과 같이 대기실과 끝난 판의 입력은 NOT_PLAYING으로 거절합니다.
    // 처리 중에 시간이 다 되어 끝나는 경우(아래 serverEndsAt… 테스트)는 오류 없이 종료 상태를 돌려줍니다.
    void hitsBeforeStartOrAfterFinishAreRejectedAsNotPlaying() {
        Admission waitingHost = rooms.create("waiting", "whack-a-mole");
        assertEquals(
            "NOT_PLAYING",
            assertThrows(RoomException.class, () ->
                rooms.hit(
                    waitingHost.room().code(),
                    waitingHost.room().gameType(),
                    waitingHost.token(),
                    new HitRequest(0, null, 1)
                )
            ).code()
        );
        var started = start();
        clock.now = started.mole().endsAt();
        rooms.tickRooms(GameType.MOLE);
        assertEquals("finished", rooms.state(code, gameType, host.token()).status());
        assertEquals(
            "NOT_PLAYING",
            assertThrows(RoomException.class, () ->
                rooms.hit(code, gameType, host.token(), new HitRequest(0, null, 1))
            ).code()
        );
    }

    @Test
    void serverEndsAtThirtySecondsAndRematchResetsScoresAndRejectsOldHits() {
        var started = start();
        var target = active(started).getFirst();
        clock.now = started.mole().endsAt();
        var ended = rooms.hit(
            code,
            gameType,
            host.token(),
            new HitRequest(target.hole(), target.id(), 1)
        );
        assertEquals("finished", ended.status());
        assertTrue(ended.mole().finished());
        assertEquals(0, ended.mole().scores().getFirst().score());
        // 두 사람 모두 0점이므로 무승부이고 승자가 없습니다.
        assertNull(ended.mole().winnerPlayerId());
        rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        var next = rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        assertEquals(2, next.gameNumber());
        assertEquals("playing", next.status());
        assertEquals(clock.instant().plusSeconds(3), next.mole().startsAt());
        assertEquals(0, next.mole().scores().getFirst().bestCombo());
        assertEquals(
            "STALE_GAME",
            assertThrows(RoomException.class, () ->
                rooms.hit(
                    code,
                    gameType,
                    host.token(),
                    new HitRequest(target.hole(), target.id(), 1)
                )
            ).code()
        );
    }

    @Test
    void authenticationBoundsGameIsolationAndExplicitLeaveAreEnforced() {
        var state = start();
        assertEquals(
            "INVALID_SESSION",
            assertThrows(RoomException.class, () ->
                rooms.hit(code, gameType, "wrong", new HitRequest(0, null, 1))
            ).code()
        );
        assertEquals(
            "INVALID_HIT",
            assertThrows(RoomException.class, () ->
                rooms.hit(code, gameType, host.token(), new HitRequest(16, null, 1))
            ).code()
        );
        assertEquals(
            "WRONG_GAME",
            assertThrows(RoomException.class, () ->
                rooms.move(code, gameType, host.token(), new MoveRequest(2, 3, state.revision()))
            ).code()
        );
        var othello = rooms.create("other", "othello");
        assertEquals(
            "WRONG_GAME",
            assertThrows(RoomException.class, () ->
                rooms.hit(
                    othello.room().code(),
                    othello.room().gameType(),
                    othello.token(),
                    new HitRequest(0, null, 1)
                )
            ).code()
        );
        assertEquals(
            "INVALID_GAME",
            assertThrows(RoomException.class, () -> rooms.create("name", "unknown")).code()
        );
        rooms.leave(code, gameType, guest.token());
        clock.advance(60000);
        rooms.tickRooms(GameType.MOLE);
        assertEquals("closed", rooms.state(code, gameType, host.token()).status());
        assertFalse(rooms.state(code, gameType, host.token()).mole().finished());
    }

    private static class MutableClock extends Clock {

        Instant now = Instant.parse("2026-11-11T00:00:00Z");

        void advance(long millis) {
            now = now.plusMillis(millis);
        }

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
