package com.example.backend.omok;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.omok.OmokState.Position;
import java.util.List;
import org.junit.jupiter.api.Test;

// Spring 서버 없이 순수 규칙 엔진만 검사합니다. 각 상황은 필요한 돌만 직접 놓아 재현합니다.
class OmokRulesTests {

    private static final String B = "black";
    private static final String W = "white";

    // 빈 판에 {행, 열} 좌표 목록으로 같은 색 돌을 놓습니다.
    private static void put(String[][] board, String color, int[]... positions) {
        for (int[] position : positions) {
            board[position[0]][position[1]] = color;
        }
    }

    private static OmokState game(String[][] board, String turn, boolean allowDoubleThree) {
        return new OmokState(board, turn, "playing", null, null, List.of(), allowDoubleThree, 10);
    }

    private static String[][] empty() {
        return new String[OmokRules.SIZE][OmokRules.SIZE];
    }

    @Test
    // 가로·세로·두 대각선 모두 정확히 다섯 개면 승리하고, 승리한 다섯 돌을 순서대로 알려줍니다.
    void exactFiveWinsInAllFourDirections() {
        int[][][] lines = {
            { { 7, 3 }, { 7, 4 }, { 7, 5 }, { 7, 6 } },
            { { 3, 7 }, { 4, 7 }, { 5, 7 }, { 6, 7 } },
            { { 3, 3 }, { 4, 4 }, { 5, 5 }, { 6, 6 } },
            { { 3, 11 }, { 4, 10 }, { 5, 9 }, { 6, 8 } },
        };
        for (int[][] line : lines) {
            String[][] board = empty();
            put(board, W, line);
            var next = OmokRules.play(game(board, W, false), 7, 7);
            assertEquals("finished", next.status());
            assertEquals(W, next.winner());
            assertNull(next.currentTurn());
            assertEquals(5, next.winningLine().size());
            assertTrue(next.winningLine().contains(new Position(7, 7)));
            // 원래 보드는 바뀌지 않습니다.
            assertNull(board[7][7]);
        }
    }

    @Test
    // 판 가장자리에서 시작하는 다섯 개도 정상 승리입니다.
    void fiveTouchingTheBoardEdgeWins() {
        String[][] board = empty();
        put(
            board,
            B,
            new int[] { 0, 0 },
            new int[] { 0, 1 },
            new int[] { 0, 2 },
            new int[] { 0, 3 }
        );
        var next = OmokRules.play(game(board, B, false), 0, 4);
        assertEquals(B, next.winner());
        board = empty();
        put(
            board,
            W,
            new int[] { 10, 14 },
            new int[] { 11, 14 },
            new int[] { 12, 14 },
            new int[] { 13, 14 }
        );
        assertEquals(W, OmokRules.play(game(board, W, false), 14, 14).winner());
    }

    @Test
    // 여섯 개 이상(장목)은 흑백 모두 둘 수 있지만 승리가 아닙니다.
    void overlineIsAllowedButDoesNotWinForBothColors() {
        for (String color : new String[] { B, W }) {
            String[][] board = empty();
            put(
                board,
                color,
                new int[] { 7, 2 },
                new int[] { 7, 3 },
                new int[] { 7, 4 },
                new int[] { 7, 6 },
                new int[] { 7, 7 }
            );
            var next = OmokRules.play(game(board, color, false), 7, 5);
            assertEquals("playing", next.status());
            assertNull(next.winner());
            assertTrue(next.winningLine().isEmpty());
            assertEquals(color, next.board()[7][5]);
        }
    }

    @Test
    // 한 수로 장목과 다른 방향의 정확한 다섯 개가 동시에 생기면 다섯 개 쪽으로 승리합니다.
    void exactFiveInAnotherDirectionWinsEvenWithOverline() {
        String[][] board = empty();
        put(
            board,
            B,
            new int[] { 7, 2 },
            new int[] { 7, 3 },
            new int[] { 7, 4 },
            new int[] { 7, 6 },
            new int[] { 7, 7 },
            new int[] { 3, 5 },
            new int[] { 4, 5 },
            new int[] { 5, 5 },
            new int[] { 6, 5 }
        );
        var next = OmokRules.play(game(board, B, false), 7, 5);
        assertEquals(B, next.winner());
        assertEquals(new Position(3, 5), next.winningLine().getFirst());
    }

    @Test
    // 이어진 3 두 개가 동시에 생기면 쌍삼 금지 판에서 흑백 모두 둘 수 없습니다.
    void continuousDoubleThreeIsForbiddenForBothColors() {
        for (String color : new String[] { B, W }) {
            String[][] board = empty();
            put(
                board,
                color,
                new int[] { 7, 5 },
                new int[] { 7, 6 },
                new int[] { 5, 7 },
                new int[] { 6, 7 }
            );
            var before = game(board, color, false);
            var exception = assertThrows(IllegalArgumentException.class, () ->
                OmokRules.play(before, 7, 7)
            );
            assertEquals(OmokRules.DOUBLE_THREE_MESSAGE, exception.getMessage());
            assertNull(board[7][7]);
            // 같은 자리라도 쌍삼 허용 판이면 둘 수 있습니다.
            var allowed = OmokRules.play(game(board, color, true), 7, 7);
            assertEquals(color, allowed.board()[7][7]);
            assertEquals("playing", allowed.status());
        }
    }

    @Test
    // ●●_● 처럼 한 칸 띄어진 3도 열린 3으로 셉니다.
    void gappedThreeCountsTowardDoubleThree() {
        String[][] board = empty();
        // 가로: (7,4) (7,5) _ (7,7)에 둘 차례 → 띄어진 3, 세로: (5,7) (6,7) + (7,7) → 이어진 3
        put(
            board,
            B,
            new int[] { 7, 4 },
            new int[] { 7, 5 },
            new int[] { 5, 7 },
            new int[] { 6, 7 }
        );
        assertThrows(IllegalArgumentException.class, () ->
            OmokRules.play(game(board, B, false), 7, 7)
        );
        // 대각선 방향 띄어진 3 두 개(●_●● 형태)도 금지합니다.
        String[][] diagonal = empty();
        put(
            diagonal,
            W,
            new int[] { 4, 4 },
            new int[] { 6, 6 },
            new int[] { 4, 10 },
            new int[] { 6, 8 }
        );
        assertThrows(IllegalArgumentException.class, () ->
            OmokRules.play(game(diagonal, W, false), 7, 7)
        );
    }

    @Test
    // 상대 돌이나 판 끝에 막혀 열린 4가 될 수 없는 3은 세지 않으므로 둘 수 있습니다.
    void blockedThreesAreNotCounted() {
        String[][] byStone = empty();
        put(
            byStone,
            B,
            new int[] { 7, 5 },
            new int[] { 7, 6 },
            new int[] { 5, 7 },
            new int[] { 6, 7 }
        );
        byStone[7][4] = W;
        assertEquals(B, OmokRules.play(game(byStone, B, false), 7, 7).board()[7][7]);

        // 세로 3이 판 위쪽 끝에 붙어 있어 한쪽이 막힌 경우입니다.
        String[][] byEdge = empty();
        put(
            byEdge,
            B,
            new int[] { 0, 7 },
            new int[] { 1, 7 },
            new int[] { 2, 5 },
            new int[] { 2, 6 }
        );
        assertEquals(B, OmokRules.play(game(byEdge, B, false), 2, 7).board()[2][7]);

        // ● _ _ ●●● _ ○ (열 2~9): 왼쪽으로 열린 4를 만들면 끝점이 장목이 되고, 오른쪽은 백에 막힙니다.
        // 정확한 다섯 개로 이어질 열린 4를 만들 수 없으므로 이 가로줄은 열린 3이 아닙니다.
        String[][] overline = empty();
        put(
            overline,
            B,
            new int[] { 7, 2 },
            new int[] { 7, 5 },
            new int[] { 7, 6 },
            new int[] { 5, 7 },
            new int[] { 6, 7 }
        );
        overline[7][9] = W;
        assertEquals(B, OmokRules.play(game(overline, B, false), 7, 7).board()[7][7]);
    }

    @Test
    // 사삼(4-3)과 사사(4-4)는 쌍삼 금지 판에서도 둘 수 있습니다.
    void fourThreeAndFourFourAreAllowed() {
        String[][] fourThree = empty();
        put(
            fourThree,
            B,
            new int[] { 7, 4 },
            new int[] { 7, 5 },
            new int[] { 7, 6 },
            new int[] { 5, 7 },
            new int[] { 6, 7 }
        );
        assertEquals("playing", OmokRules.play(game(fourThree, B, false), 7, 7).status());

        String[][] fourFour = empty();
        put(
            fourFour,
            B,
            new int[] { 7, 4 },
            new int[] { 7, 5 },
            new int[] { 7, 6 },
            new int[] { 4, 7 },
            new int[] { 5, 7 },
            new int[] { 6, 7 }
        );
        assertEquals("playing", OmokRules.play(game(fourFour, B, false), 7, 7).status());
    }

    @Test
    // 쌍삼 자리라도 그 수로 정확히 다섯 개가 완성되면 승리가 우선합니다.
    void exactFiveWinsOverDoubleThree() {
        String[][] board = empty();
        put(
            board,
            B,
            new int[] { 7, 3 },
            new int[] { 7, 4 },
            new int[] { 7, 5 },
            new int[] { 7, 6 },
            new int[] { 5, 7 },
            new int[] { 6, 7 },
            new int[] { 5, 5 },
            new int[] { 6, 6 }
        );
        var next = OmokRules.play(game(board, B, false), 7, 7);
        assertEquals(B, next.winner());
        assertEquals("finished", next.status());
    }

    @Test
    // 다섯 개 없이 판이 가득 차면 무승부입니다. 패턴은 어느 방향으로도 세 개 이상 이어지지 않습니다.
    void fullBoardWithoutFiveIsDraw() {
        String[][] board = empty();
        for (int row = 0; row < OmokRules.SIZE; row++) {
            for (int col = 0; col < OmokRules.SIZE; col++) {
                board[row][col] = (col / 2 + row) % 2 == 0 ? B : W;
            }
        }
        String last = board[14][14];
        board[14][14] = null;
        var next = OmokRules.play(game(board, last, false), 14, 14);
        assertEquals("finished", next.status());
        assertNull(next.winner());
        assertNull(next.currentTurn());
        assertTrue(next.winningLine().isEmpty());
    }

    @Test
    // 초기 상태, 차례 교대, 잘못된 입력과 첫 수 이후의 규칙 변경을 확인합니다.
    void turnsAlternateAndInvalidInputsAreRejected() {
        var initial = OmokRules.initial();
        assertEquals(B, initial.currentTurn());
        assertFalse(initial.allowDoubleThree());
        assertEquals(0, initial.moveCount());
        var allowed = OmokRules.withDoubleThree(initial, true);
        assertTrue(allowed.allowDoubleThree());
        assertFalse(initial.allowDoubleThree());

        var first = OmokRules.play(allowed, 7, 7);
        assertEquals(W, first.currentTurn());
        assertEquals(1, first.moveCount());
        assertEquals(new Position(7, 7), first.lastMove());
        assertTrue(first.allowDoubleThree());
        assertThrows(IllegalStateException.class, () -> OmokRules.withDoubleThree(first, false));
        assertThrows(IllegalArgumentException.class, () -> OmokRules.play(first, 7, 7));
        assertThrows(IllegalArgumentException.class, () -> OmokRules.play(first, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> OmokRules.play(first, 0, 15));

        var copy = OmokRules.copy(first);
        copy.board()[0][0] = B;
        assertNull(first.board()[0][0]);
    }

    @Test
    // 끝난 판에는 더 둘 수 없습니다.
    void finishedGameRejectsMoves() {
        String[][] board = empty();
        put(
            board,
            B,
            new int[] { 0, 0 },
            new int[] { 0, 1 },
            new int[] { 0, 2 },
            new int[] { 0, 3 }
        );
        var finished = OmokRules.play(game(board, B, false), 0, 4);
        assertThrows(IllegalArgumentException.class, () -> OmokRules.play(finished, 5, 5));
    }
}
