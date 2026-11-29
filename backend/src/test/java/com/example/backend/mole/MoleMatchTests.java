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
}
