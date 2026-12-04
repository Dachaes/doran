package com.example.backend.mole;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

// 방·HTTP 없이 두더지 득점과 읽기용 스냅샷의 독립성을 검증합니다.
class MoleMatchTests {

    @Test
    void claimedTargetCannotScoreTwiceAndExistingSnapshotsKeepTheirScores() {
        MoleMatch match = new MoleMatch(List.of("one", "two"), new Random(42));
        Instant now = Instant.parse("2026-11-28T00:00:00Z");
        assertFalse(match.tick(now, false));
        assertTrue(match.tick(now, true));
        now = match.snapshot().startsAt();
        match.tick(now, true);
        MoleState before = match.snapshot();
        var target = before
            .holes()
            .stream()
            .filter(value -> value != null)
            .findFirst()
            .orElseThrow();
        assertTrue(match.hit("one", target.hole(), target.id(), now));
        assertFalse(match.hit("two", target.hole(), target.id(), now));
        assertEquals(0, before.scores().getFirst().score());
        assertEquals(100, match.snapshot().scores().getFirst().score());
        assertNull(before.holes().get(target.hole()).claimedBy());
        assertThrows(UnsupportedOperationException.class, () -> before.holes().clear());
        assertThrows(UnsupportedOperationException.class, () -> before.scores().clear());
    }

    @Test
    // 30초가 끝나면 서버가 점수로 승자를 정합니다. 진행 중에는 승자가 없습니다.
    void timeUpRecordsTheTopScorerAsWinner() {
        MoleMatch match = startedMatch();
        Instant now = match.snapshot().startsAt();
        hitFirstTarget(match, "one", now);
        assertNull(match.snapshot().winnerPlayerId());
        match.tick(match.snapshot().endsAt(), true);
        assertTrue(match.finished());
        assertEquals("one", match.snapshot().winnerPlayerId());
    }

    @Test
    // 최고 점수가 같으면 무승부이므로 승자가 없습니다.
    void tiedScoresFinishWithoutWinner() {
        MoleMatch match = startedMatch();
        match.tick(match.snapshot().endsAt(), true);
        assertTrue(match.finished());
        assertNull(match.snapshot().winnerPlayerId());
    }

    @Test
    // 기권하면 점수와 관계없이 기권하지 않은 참가자가 이깁니다.
    void forfeitRecordsTheOtherPlayerEvenWhenBehind() {
        MoleMatch match = startedMatch();
        hitFirstTarget(match, "one", match.snapshot().startsAt());
        match.forfeit("one", null);
        assertTrue(match.finished());
        assertEquals("two", match.snapshot().winnerPlayerId());
        // 기권 시점의 점수는 결과 화면을 위해 그대로 남습니다.
        assertEquals(100, match.snapshot().scores().getFirst().score());
    }

    // 두 사람이 연결되어 카운트다운이 끝나고 첫 두더지들이 나온 판입니다.
    private static MoleMatch startedMatch() {
        MoleMatch match = new MoleMatch(List.of("one", "two"), new Random(42));
        Instant now = Instant.parse("2026-11-28T00:00:00Z");
        match.tick(now, true);
        match.tick(match.snapshot().startsAt(), true);
        return match;
    }

    private static void hitFirstTarget(MoleMatch match, String playerId, Instant now) {
        var target = match
            .snapshot()
            .holes()
            .stream()
            .filter(value -> value != null)
            .findFirst()
            .orElseThrow();
        assertTrue(match.hit(playerId, target.hole(), target.id(), now));
    }
}
