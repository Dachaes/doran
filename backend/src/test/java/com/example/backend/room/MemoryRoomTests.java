package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.game.GameType;
import com.example.backend.memory.MemoryState;
import com.example.backend.room.RoomDtos.*;
import com.example.backend.room.realtime.RoomUpdates;
import com.example.backend.room.recovery.RecoveryPolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class MemoryRoomTests {

    private final MutableClock clock = new MutableClock();
    // 게임 셔플만 고정합니다. 0~7과 8~15가 각각 같은 과일 순서이므로 불일치를 확실히 재현합니다.
    private final RoomService rooms = new RoomService(
        clock,
        new RoomUpdates(),
        RecoveryPolicy.DEFAULT,
        new Random() {
            @Override
            public int nextInt(int bound) {
                return bound - 1;
            }
        }
    );
    private final Admission host = rooms.create("host", "card-match");
    private final String code = host.room().code();
    private final String gameType = host.room().gameType();
    private final Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
    private final List<RoomView> frames = new ArrayList<>();

    private Runnable connect() {
        rooms.subscribe(code, gameType, host.token(), frames::add);
        return rooms.subscribe(code, gameType, guest.token(), ignored -> {});
    }

    private RoomView state() {
        return rooms.state(code, gameType, host.token());
    }

    // 끝난 판은 차례(currentPlayerId)가 null입니다. 이때는 손님 토큰으로 보내 NOT_PLAYING 거절을 확인합니다.
    private String token(String id) {
        return host.playerId().equals(id) ? host.token() : guest.token();
    }

    private RoomView select(int index) {
        var current = state();
        return rooms.selectCard(
            code,
            gameType,
            token(current.memory().currentPlayerId()),
            new CardRequest(index, current.gameNumber(), current.revision())
        );
    }

    @Test
    void reconnectRestoresFirstCardThenMismatchAndRemainingDelayWithoutLeakingOtherCards() {
        Runnable disconnect = connect();
        var first = select(0);
        disconnect.run();
        clock.now = clock.now.plusSeconds(20);
        rooms.tickRooms(GameType.MEMORY);
        assertEquals(first.memory(), state().memory());
        assertEquals(
            "PLAYER_DISCONNECTED",
            assertThrows(RoomException.class, () -> select(1)).code()
        );
        disconnect = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        assertEquals(first.memory(), state().memory());
        var revealed = select(1);
        assertTrue(revealed.memory().resolving());
        assertEquals("CARDS_REVEALED", assertThrows(RoomException.class, () -> select(2)).code());
        clock.now = clock.now.plusMillis(400);
        disconnect.run();
        clock.now = clock.now.plusSeconds(30);
        rooms.tickRooms(GameType.MEMORY);
        assertEquals(revealed.memory(), state().memory());
        disconnect = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        clock.now = clock.now.plusMillis(599);
        rooms.tickRooms(GameType.MEMORY);
        assertEquals(revealed.memory(), state().memory());
        clock.now = clock.now.plusMillis(1);
        rooms.tickRooms(GameType.MEMORY);
        assertFalse(state().memory().resolving());
        assertNotEquals(revealed.memory().currentPlayerId(), state().memory().currentPlayerId());
        assertTrue(
            state()
                .memory()
                .cards()
                .stream()
                .filter(card -> !card.matched())
                .allMatch(card -> card.fruitId() == null)
        );
        assertEquals(state().memory(), frames.getLast().memory());
        // 이미 맞힌 짝과 점수도 첫 카드/불일치 상태와 마찬가지로 복구합니다.
        select(0);
        var scored = select(8);
        disconnect.run();
        clock.now = clock.now.plusSeconds(10);
        var recovered = new ArrayList<RoomView>();
        rooms.subscribe(code, gameType, guest.token(), recovered::add);
        assertEquals(scored.memory(), recovered.getLast().memory());
    }

    @Test
    void inputValidationRejectsInvalidIdentityTurnCardVersionAndClosedRoom() {
        connect();
        int revision = state().revision();
        String active = token(state().memory().currentPlayerId());
        String opponent = active.equals(host.token()) ? guest.token() : host.token();
        assertEquals(
            "INVALID_SESSION",
            assertThrows(RoomException.class, () ->
                rooms.selectCard(code, gameType, "wrong", new CardRequest(0, 1, revision))
            ).code()
        );
        for (var request : new CardRequest[] {
            null,
            new CardRequest(null, 1, revision),
            new CardRequest(-1, 1, revision),
            new CardRequest(16, 1, revision),
            new CardRequest(0, null, revision),
            new CardRequest(0, 1, null),
        }) {
            assertEquals(
                "INVALID_CARD",
                assertThrows(RoomException.class, () ->
                    rooms.selectCard(code, gameType, active, request)
                ).code()
            );
        }
        assertEquals(
            "NOT_YOUR_TURN",
            assertThrows(RoomException.class, () ->
                rooms.selectCard(code, gameType, opponent, new CardRequest(0, 1, revision))
            ).code()
        );
        assertEquals(
            "STALE_GAME",
            assertThrows(RoomException.class, () ->
                rooms.selectCard(code, gameType, active, new CardRequest(0, 2, revision))
            ).code()
        );
        select(0);
        assertEquals(
            "STALE_ROOM",
            assertThrows(RoomException.class, () ->
                rooms.selectCard(code, gameType, active, new CardRequest(1, 1, revision))
            ).code()
        );
        assertEquals("INVALID_CARD", assertThrows(RoomException.class, () -> select(0)).code());
        var other = rooms.create("other", "othello");
        assertEquals(
            "WRONG_GAME",
            assertThrows(RoomException.class, () ->
                rooms.selectCard(
                    other.room().code(),
                    other.room().gameType(),
                    other.token(),
                    new CardRequest(0, 1, 0)
                )
            ).code()
        );
        rooms.leave(code, gameType, guest.token());
        assertEquals("ROOM_CLOSED", assertThrows(RoomException.class, () -> select(1)).code());
        var closed = state();
        clock.now = clock.now.plusSeconds(1);
        rooms.tickRooms(GameType.MEMORY);
        assertEquals(closed.memory(), state().memory());
    }

    @Test
    void concurrentDuplicateSelectionsRevealOnlyOneCard() throws Exception {
        connect();
        var before = state();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var calls = new ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int i = 0; i < 2; i++) calls.add(
                pool.submit(() -> {
                    start.await();
                    try {
                        rooms.selectCard(
                            code,
                            gameType,
                            token(before.memory().currentPlayerId()),
                            new CardRequest(0, 1, before.revision())
                        );
                        return true;
                    } catch (RoomException error) {
                        assertEquals("STALE_ROOM", error.code());
                        return false;
                    }
                })
            );
            start.countDown();
            assertNotEquals(calls.get(0).get(), calls.get(1).get());
        }
        assertEquals(before.revision() + 1, state().revision());
        assertEquals(
            1,
            state()
                .memory()
                .cards()
                .stream()
                .filter(card -> card.fruitId() != null)
                .count()
        );
    }

    @Test
    void completeGameAndTwoVotesStartFreshHiddenDeckWithOppositeStarter() {
        connect();
        String starter = state().memory().startingPlayerId();
        var deck = new ArrayList<String>();
        for (int i = 0; i < 16; i += 2) {
            deck.add(select(i).memory().cards().get(i).fruitId());
            deck.add(
                select(i + 1)
                    .memory()
                    .cards()
                    .get(i + 1)
                    .fruitId()
            );
            clock.now = clock.now.plusSeconds(1);
            rooms.tickRooms(GameType.MEMORY);
        }
        for (int i = 0; i < 16; i++) {
            if (state().memory().cards().get(i).matched()) continue;
            int partner = deck.lastIndexOf(deck.get(i));
            select(i);
            var pair = select(partner);
            if (!pair.memory().finished()) assertEquals(
                "INVALID_CARD",
                assertThrows(RoomException.class, () -> select(partner)).code()
            );
        }
        var ended = state();
        assertEquals("finished", ended.status());
        assertEquals(8, ended.memory().scores().stream().mapToInt(MemoryState.Score::score).sum());
        assertEquals("NOT_PLAYING", assertThrows(RoomException.class, () -> select(0)).code());
        assertEquals(ended.memory(), frames.getLast().memory());
        var voted = rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        assertEquals(ended.memory(), voted.memory());
        var next = rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        assertEquals(2, next.gameNumber());
        assertEquals("playing", next.status());
        assertNotEquals(starter, next.memory().startingPlayerId());
        assertEquals(next.memory().startingPlayerId(), next.memory().currentPlayerId());
        assertTrue(
            next
                .memory()
                .cards()
                .stream()
                .allMatch(card -> card.fruitId() == null && !card.matched())
        );
        assertEquals(8, next.memory().remainingPairs());
        assertTrue(next.rematchReadyPlayerIds().isEmpty());
        assertEquals(ended.players(), next.players());
        assertEquals(
            "STALE_GAME",
            assertThrows(RoomException.class, () ->
                rooms.selectCard(
                    code,
                    gameType,
                    host.token(),
                    new CardRequest(0, 1, next.revision())
                )
            ).code()
        );
    }

    private static class MutableClock extends Clock {

        Instant now = Instant.parse("2026-11-29T00:00:00Z");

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
