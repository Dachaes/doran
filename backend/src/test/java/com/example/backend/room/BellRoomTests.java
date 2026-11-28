package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.bell.BellMatch;
import com.example.backend.room.RoomDtos.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class BellRoomTests {

    private final MutableClock clock = new MutableClock();
    private final RoomService rooms = new RoomService(clock);
    private final Admission host = rooms.create("host", "timing-bell");
    private final String code = host.room().code();
    private final Admission guest = rooms.join(code, "guest");

    private RoomView connect() {
        rooms.subscribe(code, host.token(), ignored -> {});
        rooms.subscribe(code, guest.token(), ignored -> {});
        return rooms.state(code, host.token());
    }

    private void atElapsed(RoomView room, long millis) {
        clock.now = room.bell().startsAt().plusMillis(millis);
    }

    @Test
    void randomTargetsIncludeBothBoundsAndOnlyIntegerSeconds() {
        var targets = new HashSet<Integer>();
        var random = new Random(42);
        for (int i = 0; i < 1000; i++) {
            int target = new BellMatch(List.of("one", "two"), random).snapshot().targetSeconds();
            assertTrue(target >= 3 && target <= 15);
            targets.add(target);
        }
        assertEquals(13, targets.size());
    }

    @Test
    void bothConnectionsAreRequiredBeforePreviewAndCountdownAndEarlyRingsAreRejected() {
        assertNull(host.room().bell());
        assertNull(host.room().game());
        rooms.subscribe(code, host.token(), ignored -> {});
        clock.now = clock.now.plusSeconds(20);
        rooms.tickBellRooms();
        assertNull(rooms.state(code, host.token()).bell().startsAt());
        rooms.subscribe(code, guest.token(), ignored -> {});
        var prepared = rooms.state(code, host.token());
        assertEquals(clock.now.plusSeconds(5), prepared.bell().startsAt());
        atElapsed(prepared, -1);
        assertEquals(
            "BELL_NOT_STARTED",
            assertThrows(RoomException.class, () ->
                rooms.ring(code, host.token(), new RingRequest(1))
            ).code()
        );
        atElapsed(prepared, 0);
        assertTrue(
            rooms.ring(code, host.token(), new RingRequest(1)).bell().results().getFirst().rang()
        );
    }

    @Test
    void closestPlayerWinsAndRecordsStayHiddenUntilBothRing() {
        var prepared = connect();
        var frames = new ArrayList<RoomView>();
        rooms.subscribe(code, host.token(), frames::add);
        long target = prepared.bell().targetSeconds() * 1000L;
        atElapsed(prepared, target - 123);
        var first = rooms.ring(code, host.token(), new RingRequest(1));
        assertEquals("playing", first.status());
        assertTrue(first.bell().results().getFirst().rang());
        assertNull(first.bell().results().getFirst().elapsedMillis());
        assertNull(first.bell().winnerPlayerId());
        atElapsed(prepared, target + 456);
        var ended = rooms.ring(code, guest.token(), new RingRequest(1));
        assertEquals("finished", ended.status());
        assertEquals(host.playerId(), ended.bell().winnerPlayerId());
        assertEquals(target - 123, ended.bell().results().getFirst().elapsedMillis());
        assertEquals(123L, ended.bell().results().getFirst().errorMillis());
        assertEquals(456L, ended.bell().results().getLast().errorMillis());
        assertEquals(ended.bell(), frames.getLast().bell());
        assertFalse(first.bell().finished());
        assertThrows(UnsupportedOperationException.class, () -> ended.bell().results().clear());
    }

    @Test
    void sameAbsoluteErrorIsADrawEvenWhenOneRingsEarlyAndOneLate() {
        var prepared = connect();
        long target = prepared.bell().targetSeconds() * 1000L;
        atElapsed(prepared, target - 200);
        rooms.ring(code, host.token(), new RingRequest(1));
        atElapsed(prepared, target + 200);
        var ended = rooms.ring(code, guest.token(), new RingRequest(1));
        assertTrue(ended.bell().finished());
        assertNull(ended.bell().winnerPlayerId());
    }

    @Test
    void concurrentRingsAndRepeatedRequestsKeepEachPlayersFirstRecord() throws Exception {
        var prepared = connect();
        atElapsed(prepared, 1000);
        var go = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> {
                go.await();
                return rooms.ring(code, host.token(), new RingRequest(1));
            });
            var second = executor.submit(() -> {
                go.await();
                return rooms.ring(code, guest.token(), new RingRequest(1));
            });
            go.countDown();
            first.get();
            second.get();
        }
        var ended = rooms.state(code, host.token());
        atElapsed(prepared, 2000);
        var duplicate = rooms.ring(code, host.token(), new RingRequest(1));
        assertEquals(ended.revision(), duplicate.revision());
        assertEquals(ended.bell(), duplicate.bell());
        assertTrue(
            ended
                .bell()
                .results()
                .stream()
                .allMatch(result -> result.elapsedMillis() == 1000)
        );
        assertNull(ended.bell().winnerPlayerId());
    }

    @Test
    void duplicateDuringPlayDoesNotImproveTheFirstRecord() {
        var prepared = connect();
        atElapsed(prepared, 1000);
        var first = rooms.ring(code, host.token(), new RingRequest(1));
        atElapsed(prepared, prepared.bell().targetSeconds() * 1000L);
        assertEquals(
            first.revision(),
            rooms.ring(code, host.token(), new RingRequest(1)).revision()
        );
        var ended = rooms.ring(code, guest.token(), new RingRequest(1));
        assertEquals(1000L, ended.bell().results().getFirst().elapsedMillis());
        assertEquals(guest.playerId(), ended.bell().winnerPlayerId());
    }

    @Test
    void deadlineRejectsLateRingAndAwardsOnlyPlayerWhoRang() {
        var prepared = connect();
        atElapsed(prepared, 1000);
        rooms.ring(code, host.token(), new RingRequest(1));
        clock.now = prepared.bell().endsAt();
        var ended = rooms.ring(code, guest.token(), new RingRequest(1));
        assertTrue(ended.bell().finished());
        assertEquals(host.playerId(), ended.bell().winnerPlayerId());
        assertFalse(ended.bell().results().getLast().rang());
        assertNull(ended.bell().results().getLast().errorMillis());
    }

    @Test
    void aClockThatAdvancesDuringTheRequestUsesOneInstantForDeadlineAndRecord() {
        var prepared = connect();
        // 방 만료와 복귀 기한 조회가 각각 1ms를 사용한 뒤, 마감 1ms 전에 입력을 판정합니다.
        clock.now = prepared.bell().endsAt().minusMillis(3);
        clock.stepMillis = 1;
        var recorded = rooms.ring(code, host.token(), new RingRequest(1));
        assertTrue(recorded.bell().results().getFirst().rang());
        rooms.tickBellRooms();
        var ended = rooms.state(code, host.token());
        assertEquals(
            (prepared.bell().targetSeconds() + 5) * 1000L - 1,
            ended.bell().results().getFirst().elapsedMillis()
        );
    }

    @Test
    void noInputFinishesAutomaticallyAndRematchResetsRecordsRejectingOldRequests() {
        var prepared = connect();
        clock.now = prepared.bell().endsAt();
        rooms.tickBellRooms();
        var ended = rooms.state(code, host.token());
        assertEquals("finished", ended.status());
        assertNull(ended.bell().winnerPlayerId());
        rooms.rematch(code, host.token(), new RematchRequest(1, true));
        var next = rooms.rematch(code, guest.token(), new RematchRequest(1, true));
        assertEquals(2, next.gameNumber());
        assertEquals("playing", next.status());
        assertEquals(clock.now.plusSeconds(5), next.bell().startsAt());
        assertTrue(next.bell().results().stream().noneMatch(BellMatch.Result::rang));
        assertTrue(next.rematchReadyPlayerIds().isEmpty());
        assertEquals(
            "STALE_GAME",
            assertThrows(RoomException.class, () ->
                rooms.ring(code, host.token(), new RingRequest(1))
            ).code()
        );
    }

    @Test
    void reconnectPreservesRecordsAndExcludesDisconnectedTime() {
        rooms.subscribe(code, host.token(), ignored -> {});
        Runnable disconnect = rooms.subscribe(code, guest.token(), ignored -> {});
        var prepared = rooms.state(code, host.token());
        atElapsed(prepared, 1000);
        rooms.ring(code, host.token(), new RingRequest(1));
        disconnect.run();
        assertNotNull(rooms.state(code, host.token()).bell().pausedAt());
        assertEquals(
            "PLAYER_DISCONNECTED",
            assertThrows(RoomException.class, () ->
                rooms.ring(code, host.token(), new RingRequest(1))
            ).code()
        );
        clock.now = clock.now.plusSeconds(40);
        rooms.tickBellRooms();
        assertFalse(rooms.state(code, host.token()).bell().finished());
        rooms.subscribe(code, guest.token(), ignored -> {});
        var resumed = rooms.state(code, host.token());
        assertNull(resumed.bell().pausedAt());
        assertEquals(prepared.bell().startsAt().plusSeconds(40), resumed.bell().startsAt());
        atElapsed(resumed, 2000);
        var ended = rooms.ring(code, guest.token(), new RingRequest(1));
        assertEquals(
            List.of(1000L, 2000L),
            ended.bell().results().stream().map(BellMatch.Result::elapsedMillis).toList()
        );
    }

    @Test
    void authenticationGameIsolationInvalidInputsAndClosureAreEnforced() {
        connect();
        assertEquals(
            "INVALID_SESSION",
            assertThrows(RoomException.class, () ->
                rooms.ring(code, "wrong", new RingRequest(1))
            ).code()
        );
        for (var request : new RingRequest[] { null, new RingRequest(null), new RingRequest(0) }) {
            assertEquals(
                "INVALID_RING",
                assertThrows(RoomException.class, () ->
                    rooms.ring(code, host.token(), request)
                ).code()
            );
        }
        var other = rooms.create("other", "othello");
        assertEquals(
            "WRONG_GAME",
            assertThrows(RoomException.class, () ->
                rooms.ring(other.room().code(), other.token(), new RingRequest(1))
            ).code()
        );
        assertEquals(
            "GAME_TYPE_MISMATCH",
            assertThrows(RoomException.class, () ->
                rooms.requireGameType(code, "whack-a-mole")
            ).code()
        );
        rooms.leave(code, guest.token());
        clock.now = clock.now.plusSeconds(60);
        rooms.tickBellRooms();
        var closed = rooms.state(code, host.token());
        assertEquals("closed", closed.status());
        assertFalse(closed.bell().finished());
        assertEquals(
            "ROOM_CLOSED",
            assertThrows(RoomException.class, () ->
                rooms.ring(code, host.token(), new RingRequest(1))
            ).code()
        );
    }

    private static class MutableClock extends Clock {

        Instant now = Instant.parse("2026-11-28T00:00:00Z");
        long stepMillis;

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId zone) {
            return this;
        }

        public Instant instant() {
            Instant current = now;
            now = now.plusMillis(stepMillis);
            return current;
        }
    }
}
