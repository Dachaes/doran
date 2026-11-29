package com.example.backend.othello;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import org.junit.jupiter.api.Test;

// 오셀로도 다른 게임과 동일하게 한 판을 소유하되 시간 진행만으로 돌을 바꾸지 않습니다.
class OthelloMatchTests {

    @Test
    void snapshotsAreIndependentAndTimeDoesNotAdvanceATurnBasedGame() {
        OthelloMatch match = new OthelloMatch();
        OthelloState before = match.snapshot();
        before.board()[0][0] = "white";
        assertNull(match.snapshot().board()[0][0]);
        assertFalse(match.tick(Instant.EPOCH, true));
        assertFalse(match.tick(Instant.EPOCH.plusSeconds(60), false));
        assertEquals("black", match.currentTurn());
        assertFalse(match.finished());

        match.play(2, 3);
        assertEquals("white", match.currentTurn());
        assertEquals("black", match.snapshot().board()[3][3]);
        assertEquals("white", before.board()[3][3]);
        assertThrows(IllegalArgumentException.class, () -> match.play(2, 3));
        assertEquals(1, match.snapshot().moveCount());
    }
}
