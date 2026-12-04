package com.example.backend.connectfour;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.game.board.Position;
import java.util.List;
import org.junit.jupiter.api.Test;

// Spring 서버 없이 순수 규칙 엔진만 검사합니다. 각 상황은 필요한 말만 직접 놓아 재현합니다.
class ConnectFourRulesTests {

    private static final String B = "black";
    private static final String W = "white";
    private static final int BOTTOM = ConnectFourRules.ROWS - 1;

    // 빈 판에 {행, 열} 좌표 목록으로 같은 색 말을 놓습니다.
    private static void put(String[][] board, String color, int[]... positions) {
        for (int[] position : positions) {
            board[position[0]][position[1]] = color;
        }
    }

    // 직접 놓은 말의 개수를 moveCount로 맞춰 무승부 판정이 실제 판과 같게 합니다.
    private static ConnectFourState game(String[][] board, String turn) {
        int count = 0;
        for (String[] row : board) {
            for (String cell : row) {
                if (cell != null) count++;
            }
        }
        return new ConnectFourState(board, turn, "playing", null, null, List.of(), count);
    }

    private static String[][] empty() {
        return new String[ConnectFourRules.ROWS][ConnectFourRules.COLUMNS];
    }

    @Test
    // 새 판은 비어 있고 선공(black)부터 둡니다.
    void initialBoardIsEmptyAndBlackStarts() {
        var initial = ConnectFourRules.initial();
        assertEquals(6, initial.board().length);
        assertEquals(7, initial.board()[0].length);
        assertEquals(B, initial.currentTurn());
        assertEquals("playing", initial.status());
        assertEquals(0, initial.moveCount());
        assertNull(initial.lastMove());
    }

    @Test
    // 말은 고른 열의 가장 아래 빈 칸에 놓이고, 같은 열에 두면 그 위에 쌓입니다.
    void piecesFallToTheLowestEmptyCellAndStack() {
        var first = ConnectFourRules.drop(ConnectFourRules.initial(), 3);
        assertEquals(B, first.board()[BOTTOM][3]);
        assertEquals(new Position(BOTTOM, 3), first.lastMove());
        assertEquals(W, first.currentTurn());
        assertEquals(1, first.moveCount());

        var second = ConnectFourRules.drop(first, 3);
        assertEquals(W, second.board()[BOTTOM - 1][3]);
        assertEquals(new Position(BOTTOM - 1, 3), second.lastMove());
        assertEquals(B, second.currentTurn());
        // 원래 상태의 보드는 바뀌지 않습니다.
        assertNull(first.board()[BOTTOM - 1][3]);
    }

    @Test
    // 가로·세로·두 대각선 모두 네 개가 이어지면 승리하고, 승리한 칸을 알려줍니다.
    void fourInARowWinsInAllFourDirections() {
        // 각 경우: 미리 놓을 같은 색 말 세 개, 그리고 마지막으로 떨어뜨릴 열과 예상 착지 행입니다.
        record Case(int[][] pieces, int[][] support, int col, int row) {}
        List<Case> cases = List.of(
            // 가로: 맨 아래 0~2열 + 3열
            new Case(new int[][] { { 5, 0 }, { 5, 1 }, { 5, 2 } }, new int[][] {}, 3, 5),
            // 세로: 0열 아래 세 칸 + 그 위
            new Case(new int[][] { { 5, 0 }, { 4, 0 }, { 3, 0 } }, new int[][] {}, 0, 2),
            // ↘ 대각선: (2,0) (3,1) (4,2) + (5,3)
            new Case(
                new int[][] { { 2, 0 }, { 3, 1 }, { 4, 2 } },
                new int[][] { { 5, 0 }, { 4, 0 }, { 3, 0 }, { 5, 1 }, { 4, 1 }, { 5, 2 } },
                3,
                5
            ),
            // ↗ 대각선: (5,0) (4,1) (3,2) + (2,3)
            new Case(
                new int[][] { { 5, 0 }, { 4, 1 }, { 3, 2 } },
                new int[][] { { 5, 1 }, { 5, 2 }, { 4, 2 }, { 5, 3 }, { 4, 3 }, { 3, 3 } },
                3,
                2
            )
        );
        for (Case c : cases) {
            String[][] board = empty();
            // 대각선을 받치는 아래 칸은 상대 말로 채워 실제 판처럼 쌓인 모양을 만듭니다.
            put(board, W, c.support());
            put(board, B, c.pieces());
            var next = ConnectFourRules.drop(game(board, B), c.col());
            assertEquals("finished", next.status());
            assertEquals(B, next.winner());
            assertNull(next.currentTurn());
            assertEquals(new Position(c.row(), c.col()), next.lastMove());
            assertEquals(4, next.winningLine().size());
            assertTrue(next.winningLine().contains(new Position(c.row(), c.col())));
            for (int[] piece : c.pieces()) {
                assertTrue(next.winningLine().contains(new Position(piece[0], piece[1])));
            }
        }
    }

    @Test
    // 네 개를 넘어 다섯 개 이상 이어져도 승리이며, 이어진 칸을 모두 강조합니다.
    void fiveOrMoreInARowAlsoWinsWithEveryConnectedCell() {
        String[][] board = empty();
        put(
            board,
            W,
            new int[] { 5, 0 },
            new int[] { 5, 1 },
            new int[] { 5, 3 },
            new int[] { 5, 4 }
        );
        var next = ConnectFourRules.drop(game(board, W), 2);
        assertEquals(W, next.winner());
        assertEquals(5, next.winningLine().size());
    }

    @Test
    // 한 수로 두 줄을 동시에 완성하면 두 줄의 칸을 겹침 없이 모두 알려줍니다.
    void oneDropCompletingTwoLinesHighlightsBoth() {
        String[][] board = empty();
        // 3열에 떨어뜨린 말은 (2,3)에 놓이며, 세로 (2~5행, 3열)과 가로 (2행, 0~3열)을 동시에 완성합니다.
        put(board, B, new int[] { 5, 3 }, new int[] { 4, 3 }, new int[] { 3, 3 });
        put(board, B, new int[] { 2, 0 }, new int[] { 2, 1 }, new int[] { 2, 2 });
        // 가로 줄을 받치는 아래 칸은 상대 말로 채웁니다.
        for (int col = 0; col < 3; col++) {
            put(board, W, new int[] { 5, col }, new int[] { 4, col }, new int[] { 3, col });
        }
        var next = ConnectFourRules.drop(game(board, B), 3);
        assertEquals(B, next.winner());
        assertEquals(7, next.winningLine().size());
        assertEquals(7, next.winningLine().stream().distinct().count());
    }

    @Test
    // 판 밖의 열과 가득 찬 열은 거절하고, 실패한 요청은 상태를 바꾸지 않습니다.
    void outOfRangeAndFullColumnsAreRejected() {
        var initial = ConnectFourRules.initial();
        assertThrows(IllegalArgumentException.class, () -> ConnectFourRules.drop(initial, -1));
        assertThrows(IllegalArgumentException.class, () -> ConnectFourRules.drop(initial, 7));

        String[][] board = empty();
        // 0열을 번갈아 채워 승자 없이 가득 찬 열을 만듭니다.
        for (int row = 0; row < ConnectFourRules.ROWS; row++) {
            board[row][0] = row % 2 == 0 ? B : W;
        }
        var full = game(board, B);
        var exception = assertThrows(IllegalArgumentException.class, () ->
            ConnectFourRules.drop(full, 0)
        );
        assertEquals("가득 찬 열에는 둘 수 없어요.", exception.getMessage());
        assertEquals(-1, ConnectFourRules.landingRow(board, 0));
        // 다른 열에는 여전히 둘 수 있습니다.
        assertEquals(B, ConnectFourRules.drop(full, 1).board()[BOTTOM][1]);
    }

    @Test
    // 끝난 판에는 더 둘 수 없습니다.
    void finishedGameRejectsMoreDrops() {
        var finished = new ConnectFourState(empty(), null, "finished", null, null, List.of(), 0);
        assertThrows(IllegalArgumentException.class, () -> ConnectFourRules.drop(finished, 0));
    }

    @Test
    // 승자 없이 마지막 42번째 칸이 채워지면 무승부입니다.
    void fillingTheBoardWithoutAWinnerIsADraw() {
        // 어느 방향으로도 같은 색이 네 개 이어지지 않는 가득 찬 판입니다(흑·백 21개씩). 위가 0행입니다.
        String[] rows = { "WBWBWB.", "BWBWBWB", "WBWBWBW", "WBWBWBW", "WBWBWBB", "BWBWBWB" };
        String[][] board = empty();
        for (int row = 0; row < rows.length; row++) {
            for (int col = 0; col < ConnectFourRules.COLUMNS; col++) {
                char cell = rows[row].charAt(col);
                board[row][col] = cell == 'B' ? B : cell == 'W' ? W : null;
            }
        }
        // 비워 둔 맨 위 오른쪽 칸(0행 6열)에 백이 마지막 42번째 수를 둡니다.
        var next = ConnectFourRules.drop(game(board, W), 6);
        assertEquals(42, next.moveCount());
        assertEquals("finished", next.status());
        assertNull(next.winner());
        assertNull(next.currentTurn());
        assertTrue(next.winningLine().isEmpty());
    }

    @Test
    // 외부로 내보내는 복사본을 바꿔도 원래 상태의 보드는 바뀌지 않습니다.
    void copyDoesNotShareTheBoard() {
        var match = new ConnectFourMatch();
        // 방 서비스와 같은 공통 착수 경로를 씁니다. 커넥트 4는 행(첫 인자)을 쓰지 않습니다.
        match.play(0, 0);
        var snapshot = match.snapshot();
        snapshot.board()[BOTTOM][0] = W;
        assertEquals(B, match.snapshot().board()[BOTTOM][0]);
        assertEquals(W, match.currentTurn());
        assertFalse(match.finished());
    }
}
