package com.example.backend.memory;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class MemoryMatchTests {

    private final Instant now = Instant.parse("2026-11-29T00:00:00Z");
    private final List<String> players = List.of("one", "two");

    // 교환 대상을 자기 자신으로 지정하면 i와 i+8이 짝인 덱을 재현할 수 있습니다.
    private MemoryMatch ordered() {
        return new MemoryMatch(
            players,
            new Random() {
                @Override
                public int nextInt(int bound) {
                    return bound - 1;
                }
            }
        );
    }

    @Test
    void everyShuffledDeckContainsEightFruitPairsAndBothPlayersCanStart() {
        var layouts = new HashSet<List<String>>();
        var starters = new HashSet<String>();
        for (int seed = 0; seed < 30; seed++) {
            var match = new MemoryMatch(players, new Random(seed * 7919L));
            var initial = match.snapshot();
            assertEquals(16, initial.cards().size());
            assertTrue(
                initial
                    .cards()
                    .stream()
                    .allMatch(
                        card ->
                            card.fruitId() == null &&
                            !card.matched() &&
                            card.revealedByPlayerId() == null
                    )
            );
            starters.add(initial.startingPlayerId());
            var deck = revealDeck(match);
            assertEquals(
                new HashSet<>(
                    List.of(
                        "apple",
                        "lemon",
                        "grape",
                        "strawberry",
                        "watermelon",
                        "cherry",
                        "peach",
                        "pineapple"
                    )
                ),
                new HashSet<>(deck)
            );
            for (String fruit : deck) assertEquals(2, deck.stream().filter(fruit::equals).count());
            layouts.add(deck);
        }
        assertEquals(new HashSet<>(players), starters);
        assertTrue(layouts.size() > 1);
    }

    @Test
    void matchingCardsStayVisibleScoreOneAndKeepTurnWithoutMutatingOldSnapshots() {
        var match = ordered();
        var initial = match.snapshot();
        match.select("two", 0, now);
        assertEquals("apple", match.snapshot().cards().getFirst().fruitId());
        assertEquals("two", match.snapshot().cards().getFirst().revealedByPlayerId());
        assertNull(initial.cards().getFirst().fruitId());
        assertNull(initial.cards().getFirst().revealedByPlayerId());
        match.select("two", 8, now);
        var state = match.snapshot();
        assertEquals(1, state.scores().getLast().score());
        assertEquals(7, state.remainingPairs());
        assertEquals("two", state.currentPlayerId());
        assertTrue(state.cards().get(0).matched());
        assertTrue(state.cards().get(8).matched());
        assertEquals("two", state.cards().get(0).revealedByPlayerId());
        assertEquals("two", state.cards().get(8).revealedByPlayerId());
        assertFalse(state.resolving());
        assertThrows(UnsupportedOperationException.class, () -> state.cards().clear());
        assertThrows(UnsupportedOperationException.class, () -> state.scores().clear());
    }

    @Test
    void mismatchRevealsTwoCardsForOneSecondThenHidesAndSwitchesExactlyOnce() {
        var match = ordered();
        match.select("two", 0, now);
        match.select("two", 1, now);
        assertTrue(match.resolving());
        assertEquals("two", match.snapshot().cards().get(0).revealedByPlayerId());
        assertEquals("two", match.snapshot().cards().get(1).revealedByPlayerId());
        assertEquals(
            2,
            match
                .snapshot()
                .cards()
                .stream()
                .filter(card -> card.fruitId() != null)
                .count()
        );
        assertThrows(IllegalArgumentException.class, () -> match.select("two", 2, now));
        assertFalse(match.tick(now.plusMillis(999), true));
        assertEquals("two", match.currentPlayerId());
        assertTrue(match.tick(now.plusMillis(1000), true));
        assertTrue(
            match
                .snapshot()
                .cards()
                .stream()
                .allMatch(card -> card.fruitId() == null && card.revealedByPlayerId() == null)
        );
        assertEquals("one", match.currentPlayerId());
        assertFalse(match.tick(now.plusSeconds(2), true));
        assertEquals(
            0,
            match.snapshot().scores().stream().mapToInt(MemoryState.Score::score).sum()
        );
    }

    @Test
    void disconnectPreservesRemainingRevealTimeAndSingleCardSelection() {
        var match = ordered();
        match.select("two", 0, now);
        var single = match.snapshot();
        match.tick(now, false);
        assertThrows(IllegalArgumentException.class, () -> match.select("two", 1, now));
        match.tick(now.plusSeconds(10), true);
        assertEquals(single, match.snapshot());
        match.select("two", 1, now.plusSeconds(10));
        match.tick(now.plusMillis(10400), false);
        var revealed = match.snapshot();
        match.tick(now.plusMillis(40400), false);
        assertEquals(revealed, match.snapshot());
        match.tick(now.plusMillis(40400), true);
        assertFalse(match.tick(now.plusMillis(40999), true));
        assertTrue(match.tick(now.plusMillis(41000), true));
        assertEquals("one", match.currentPlayerId());
    }

    @Test
    void rejectsOutOfRangeDuplicateMatchedAndOpponentSelectionsWithoutChanges() {
        var match = ordered();
        var initial = match.snapshot();
        for (int index : new int[] { -1, 16 })
            assertThrows(IllegalArgumentException.class, () -> match.select("two", index, now));
        assertThrows(IllegalArgumentException.class, () -> match.select("one", 0, now));
        assertThrows(IllegalArgumentException.class, () -> match.select("outsider", 0, now));
        assertEquals(initial, match.snapshot());
        match.select("two", 0, now);
        var single = match.snapshot();
        assertThrows(IllegalArgumentException.class, () -> match.select("two", 0, now));
        assertEquals(single, match.snapshot());
        match.select("two", 8, now);
        var paired = match.snapshot();
        assertThrows(IllegalArgumentException.class, () -> match.select("two", 8, now));
        assertEquals(paired, match.snapshot());
    }

    @Test
    void allPairsFinishWithWinnerAndRematchesAlternateOriginalStarterAndReshuffle() {
        var match = ordered();
        for (int i = 0; i < 8; i++) pair(match, i);
        assertTrue(match.finished());
        assertEquals("two", match.snapshot().winnerPlayerId());
        assertEquals(8, match.snapshot().scores().getLast().score());
        assertThrows(IllegalArgumentException.class, () -> match.select("two", 0, now));
        assertFalse(match.tick(now.plusSeconds(10), true));
        var next = match.rematch(new Random(91));
        assertEquals("one", next.snapshot().startingPlayerId());
        assertEquals(8, next.snapshot().remainingPairs());
        assertEquals(0, next.snapshot().scores().stream().mapToInt(MemoryState.Score::score).sum());
        assertTrue(
            next
                .snapshot()
                .cards()
                .stream()
                .allMatch(card -> card.fruitId() == null && card.revealedByPlayerId() == null)
        );
        assertNotEquals(
            match.snapshot().cards().stream().map(MemoryState.Card::fruitId).toList(),
            revealDeck(next)
        );
        assertEquals("two", next.rematch(new Random(92)).snapshot().startingPlayerId());
    }

    @Test
    void fourPairsEachIsADrawAndNextStarterIsPreviousSecondPlayerEvenIfTheyFinished() {
        var match = ordered();
        for (int i = 0; i < 4; i++) pair(match, i);
        match.select("two", 4, now);
        match.select("two", 5, now);
        match.tick(now.plusSeconds(1), true);
        for (int i = 4; i < 8; i++) pair(match, i);
        assertTrue(match.finished());
        assertNull(match.snapshot().winnerPlayerId());
        // 끝난 판에는 차례가 없습니다. 점프 업·스택 타워와 같은 형식입니다.
        assertNull(match.snapshot().currentPlayerId());
        assertEquals(
            List.of(4, 4),
            match.snapshot().scores().stream().map(MemoryState.Score::score).toList()
        );
        assertEquals("one", match.rematch(new Random(1)).currentPlayerId());
    }

    private void pair(MemoryMatch match, int index) {
        String player = match.currentPlayerId();
        match.select(player, index, now);
        match.select(player, index + 8, now);
    }

    // 비공개 필드를 읽지 않고 정상 선택과 공개 스냅샷만으로 배치를 확인합니다.
    private List<String> revealDeck(MemoryMatch match) {
        var deck = new ArrayList<String>();
        for (int i = 0; i < 16; i += 2) {
            match.select(match.currentPlayerId(), i, now);
            deck.add(match.snapshot().cards().get(i).fruitId());
            match.select(match.currentPlayerId(), i + 1, now);
            deck.add(
                match
                    .snapshot()
                    .cards()
                    .get(i + 1)
                    .fruitId()
            );
            match.tick(now.plusSeconds(1), true);
        }
        return deck;
    }
}
