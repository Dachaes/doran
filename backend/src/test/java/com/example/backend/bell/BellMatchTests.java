package com.example.backend.bell;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

// 방 서비스 없이 목표 추첨과 경기 상태의 독립성을 검증합니다.
class BellMatchTests {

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
    void firstRecordIsPreservedAndSnapshotsDoNotExposeMutableState() {
        BellMatch match = new BellMatch(List.of("one", "two"), new Random(42));
        Instant now = Instant.parse("2026-11-28T00:00:00Z");
        match.tick(now, true);
        Instant target = match.snapshot().startsAt().plusSeconds(match.snapshot().targetSeconds());
        BellState before = match.snapshot();
        assertTrue(match.ring("one", target));
        assertFalse(match.ring("one", target.plusMillis(100)));
        assertFalse(before.results().getFirst().rang());
        assertNull(match.snapshot().results().getFirst().elapsedMillis());
        assertThrows(UnsupportedOperationException.class, () -> before.results().clear());
        match.ring("two", target.plusMillis(100));
        assertEquals("one", match.snapshot().winnerPlayerId());
        assertEquals(0L, match.snapshot().results().getFirst().errorMillis());
    }
}
