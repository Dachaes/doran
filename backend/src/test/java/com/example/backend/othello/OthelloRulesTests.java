package com.example.backend.othello;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.game.board.Position;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

// Spring 서버 없이 순수 규칙 엔진만 검사합니다. 각 상황은 최소한의 보드를 직접 만들어 재현합니다.
class OthelloRulesTests {

    @Test
    // 중심의 8방향을 모두 뒤집으면서도 입력 보드는 수정하지 않는지 확인합니다.
    void allEightDirectionsFlipWithoutMutatingOriginal() {
        String[][] board = new String[8][8];
        for (int dr = -1; dr <= 1; dr++) for (int dc = -1; dc <= 1; dc++) {
            if (dr == 0 && dc == 0) continue;
            board[3 + dr][3 + dc] = "white";
            board[3 + 2 * dr][3 + 2 * dc] = "black";
        }
        var game = new OthelloState(board, "black", "playing", null, null, 0, null);
        assertEquals(8, OthelloRules.flips(board, "black", 3, 3).size());
        var next = OthelloRules.play(game, 3, 3);
        assertEquals("white", board[2][2]);
        assertEquals("black", next.board()[2][2]);
        assertEquals("finished", next.status());
        // 모든 돌이 흑이 되어 끝났으므로 흑이 이깁니다.
        assertEquals("black", next.winner());
    }

    @Test
    // 정상 종료의 승자는 서버가 놓인 돌 수로 정합니다. 빈칸이 남은 채 끝난 판도 같습니다.
    // 흑이 (0,2)에 두어 (0,1)의 백을 뒤집으면 흑 3개가 되고, 아래쪽 백 돌들은 어느 쪽도 뒤집을 수 없어 판이 끝납니다.
    void finishedGameRecordsTheWinnerByDiscCount() {
        // 백 3개를 두면 3:3 무승부, 2개면 흑 승리, 4개면 백 승리입니다.
        assertNull(finishAfterOneMove(3).winner());
        assertEquals("black", finishAfterOneMove(2).winner());
        assertEquals("white", finishAfterOneMove(4).winner());
        // 진행 중인 판에는 승자가 없습니다.
        var next = OthelloRules.play(OthelloRules.initial(), 2, 3);
        assertEquals("playing", next.status());
        assertNull(next.winner());
        assertNull(OthelloRules.initial().winner());
    }

    @Test
    // 기권은 돌 개수와 관계없이 기권하지 않은 색이 이깁니다. 판과 착수 기록은 그대로 남습니다.
    void resignRecordsTheOpponentAsWinner() {
        // 흑이 돌을 더 많이 가진 판에서 흑이 기권해도 백이 이깁니다.
        var blackAhead = finishAfterOneMove(2);
        var playing = new OthelloState(
            blackAhead.board(),
            "white",
            "playing",
            blackAhead.lastMove(),
            null,
            blackAhead.moveCount(),
            null
        );
        var resigned = OthelloRules.resign(playing, "black");
        assertEquals("finished", resigned.status());
        assertEquals("white", resigned.winner());
        assertNull(resigned.currentTurn());
        assertNull(resigned.passedPlayer());
        assertEquals(playing.moveCount(), resigned.moveCount());
        assertEquals("white", OthelloRules.resign(OthelloRules.initial(), "black").winner());
        assertEquals("black", OthelloRules.resign(OthelloRules.initial(), "white").winner());
    }

    // 맨 윗줄 흑·백과 맨 아랫줄 오른쪽 끝의 백 whiteCount개로 만든 판에서 흑이 (0,2)에 두어 끝낸 상태입니다.
    private static OthelloState finishAfterOneMove(int whiteCount) {
        String[][] board = new String[8][8];
        board[0][0] = "black";
        board[0][1] = "white";
        for (int i = 0; i < whiteCount; i++) {
            board[7][7 - i] = "white";
        }
        var finished = OthelloRules.play(
            new OthelloState(board, "black", "playing", null, null, 0, null),
            0,
            2
        );
        assertEquals("finished", finished.status());
        return finished;
    }

    @Test
    // 상대 자동 패스와 빈칸이 남는 조기 종료를 각각 준비한 보드로 검증합니다.
    void passAndEarlyFinishAreHandled() {
        String[][] board = new String[8][8];
        for (var row : board) Arrays.fill(row, "black");
        board[0][1] = board[7][6] = "white";
        board[0][2] = board[7][7] = null;
        var next = OthelloRules.play(
            new OthelloState(board, "black", "playing", null, null, 0, null),
            0,
            2
        );
        assertEquals("white", next.passedPlayer());
        assertEquals("black", next.currentTurn());
        assertEquals("finished", OthelloRules.play(next, 7, 7).status());
        board[7][6] = "black";
        var early = OthelloRules.play(
            new OthelloState(board, "black", "playing", null, null, 0, null),
            0,
            2
        );
        assertEquals("finished", early.status());
        assertNull(early.board()[7][7]);
        assertThrows(IllegalArgumentException.class, () -> OthelloRules.play(early, 7, 7));
    }

    @Test
    // 고정 seed의 100판으로 다양한 수순을 반복 검사합니다. 같은 seed로 실패 수순을 재현할 수 있습니다.
    void hundredCompleteGamesTerminateWithValidCounts() {
        for (int seed = 0; seed < 100; seed++) {
            var random = new Random(seed);
            var game = OthelloRules.initial();
            while ("playing".equals(game.status())) {
                assertTrue(game.moveCount() < 60);
                var moves = new java.util.ArrayList<Position>();
                for (int row = 0; row < 8; row++) for (int col = 0; col < 8; col++) {
                    if (
                        !OthelloRules.flips(game.board(), game.currentTurn(), row, col).isEmpty()
                    ) moves.add(new Position(row, col));
                }
                assertFalse(moves.isEmpty());
                var move = moves.get(random.nextInt(moves.size()));
                game = OthelloRules.play(game, move.row(), move.col());
                // 한 번 둘 때 전체 돌은 정확히 하나 증가합니다. 뒤집기는 색상만 바꾸므로 개수를 늘리지 않습니다.
                assertEquals(
                    game.moveCount() + 4,
                    Arrays.stream(game.board())
                        .flatMap(Arrays::stream)
                        .filter(cell -> cell != null)
                        .count()
                );
            }
            assertNull(game.currentTurn());
            assertFalse(OthelloRules.canPlay(game.board(), "black"));
            assertFalse(OthelloRules.canPlay(game.board(), "white"));
        }
    }
}
