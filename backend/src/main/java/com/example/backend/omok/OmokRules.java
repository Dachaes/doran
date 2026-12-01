package com.example.backend.omok;

import com.example.backend.omok.OmokState.Position;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 오목의 최종 착수 판정을 담당하는 순수 규칙 엔진입니다. HTTP나 방 인증에 의존하지 않습니다.
 *
 * <p>적용 규칙
 *
 * <ul>
 *   <li>15×15 교차점에 흑부터 번갈아 둡니다. 패스는 없습니다.
 *   <li>가로·세로·대각선으로 정확히 다섯 개가 이어지면 승리합니다. 여섯 개 이상(장목)은 승리가 아닙니다.
 *   <li>사사(4-4)와 사삼(4-3)은 흑백 모두 허용합니다.
 *   <li>쌍삼 금지 판에서는 흑백 모두 한 수로 열린 3을 두 방향 이상 만들 수 없습니다. 단, 오목 완성이 우선합니다.
 *   <li>판이 가득 차거나 다음 차례가 둘 수 있는 자리가 없으면 무승부입니다.
 * </ul>
 */
public final class OmokRules {

    public static final int SIZE = 15;
    public static final String DOUBLE_THREE_MESSAGE = "쌍삼 자리에는 둘 수 없어요.";

    // 한 줄을 이루는 네 방향입니다. 반대 방향은 같은 줄이므로 부호만 바꿔 함께 셉니다.
    private static final int[][] DIRECTIONS = { { 0, 1 }, { 1, 0 }, { 1, 1 }, { 1, -1 } };

    // 상태를 저장하지 않는 static 함수 모음이므로 인스턴스 생성을 막습니다.
    private OmokRules() {}

    // 빈 판에서 흑이 먼저 시작합니다. 쌍삼은 기본적으로 금지입니다.
    public static OmokState initial() {
        return new OmokState(
            new String[SIZE][SIZE],
            "black",
            "playing",
            null,
            null,
            List.of(),
            false,
            0
        );
    }

    // 바깥 배열과 각 행 배열을 모두 복사합니다. 문자열·Position·불변 목록은 공유해도 안전합니다.
    public static OmokState copy(OmokState game) {
        return new OmokState(
            copyBoard(game.board()),
            game.currentTurn(),
            game.status(),
            game.lastMove(),
            game.winner(),
            game.winningLine(),
            game.allowDoubleThree(),
            game.moveCount()
        );
    }

    // 첫 수를 두기 전에만 쌍삼 허용 여부를 바꿉니다. 나머지 상태는 그대로 둡니다.
    public static OmokState withDoubleThree(OmokState game, boolean allowDoubleThree) {
        if (game.moveCount() > 0 || !"playing".equals(game.status())) {
            throw new IllegalStateException("첫 수를 둔 뒤에는 규칙을 바꿀 수 없어요.");
        }
        return new OmokState(
            copyBoard(game.board()),
            game.currentTurn(),
            game.status(),
            game.lastMove(),
            game.winner(),
            game.winningLine(),
            allowDoubleThree,
            game.moveCount()
        );
    }

    // 기존 상태를 보존하면서 한 수를 적용한 새 상태를 만듭니다. 둘 수 없는 수는 예외로 알립니다.
    public static OmokState play(OmokState game, int row, int col) {
        if (!"playing".equals(game.status())) {
            throw new IllegalArgumentException("이미 끝난 게임입니다.");
        }
        if (!inside(row, col)) {
            throw new IllegalArgumentException("판 안의 교차점을 골라 주세요.");
        }
        if (game.board()[row][col] != null) {
            throw new IllegalArgumentException("이미 돌이 놓인 자리입니다.");
        }
        String color = game.currentTurn();
        String[][] board = copyBoard(game.board());
        board[row][col] = color;

        // 1) 정확히 다섯 개가 이어지면 금수 여부와 관계없이 바로 승리합니다.
        List<Position> five = exactFive(board, row, col);
        if (!five.isEmpty()) {
            return new OmokState(
                board,
                null,
                "finished",
                new Position(row, col),
                color,
                List.copyOf(five),
                game.allowDoubleThree(),
                game.moveCount() + 1
            );
        }
        // 2) 쌍삼 금지 판이면 열린 3이 두 방향 이상 생기는 수를 거절합니다. 원래 상태는 바뀌지 않습니다.
        if (!game.allowDoubleThree() && openThreeCount(board, row, col) >= 2) {
            throw new IllegalArgumentException(DOUBLE_THREE_MESSAGE);
        }
        // 3) 다음 사람이 둘 곳이 없으면(판이 가득 찬 경우 포함) 무승부로 끝냅니다.
        String opponent = opposite(color);
        boolean playing = hasLegalMove(board, opponent, game.allowDoubleThree());
        return new OmokState(
            board,
            playing ? opponent : null,
            playing ? "playing" : "finished",
            new Position(row, col),
            null,
            List.of(),
            game.allowDoubleThree(),
            game.moveCount() + 1
        );
    }

    // 빈 교차점 중 하나라도 둘 수 있으면 true입니다. 대부분 첫 빈칸에서 바로 끝납니다.
    public static boolean hasLegalMove(String[][] board, String color, boolean allowDoubleThree) {
        for (int row = 0; row < SIZE; row++) {
            for (int col = 0; col < SIZE; col++) {
                if (board[row][col] == null && canPlace(board, color, row, col, allowDoubleThree)) {
                    return true;
                }
            }
        }
        return false;
    }

    // 빈 교차점에 color를 두는 것이 규칙상 허용되는지 확인합니다. 보드는 잠시 바꿨다가 되돌립니다.
    static boolean canPlace(
        String[][] board,
        String color,
        int row,
        int col,
        boolean allowDoubleThree
    ) {
        if (allowDoubleThree) {
            return true;
        }
        board[row][col] = color;
        try {
            return !exactFive(board, row, col).isEmpty() || openThreeCount(board, row, col) < 2;
        } finally {
            board[row][col] = null;
        }
    }

    // 방금 둔 돌을 지나는 줄 중 정확히 다섯 개인 줄을 찾습니다. 여섯 개 이상은 승리가 아닙니다.
    static List<Position> exactFive(String[][] board, int row, int col) {
        String color = board[row][col];
        for (int[] direction : DIRECTIONS) {
            List<Position> line = run(board, row, col, direction[0], direction[1], color);
            if (line.size() == 5) {
                return line;
            }
        }
        return List.of();
    }

    // 방금 둔 돌이 포함된 열린 3의 방향 수를 셉니다. 한 방향은 최대 한 번만 셉니다.
    static int openThreeCount(String[][] board, int row, int col) {
        String color = board[row][col];
        int count = 0;
        for (int[] direction : DIRECTIONS) {
            if (hasOpenThree(board, row, col, direction[0], direction[1], color)) {
                count++;
            }
        }
        return count;
    }

    // 열린 3: 같은 줄의 빈칸 하나에 돌을 더 두면 방금 둔 돌을 포함한 열린 4가 되는 형태입니다.
    // ●●●처럼 이어진 3과 ●●_●처럼 한 칸 띄어진 3을 모두 포함합니다.
    // 그 빈칸이 다시 금수인지까지는 재귀적으로 검사하지 않습니다.
    private static boolean hasOpenThree(
        String[][] board,
        int row,
        int col,
        int dr,
        int dc,
        String color
    ) {
        // 열린 4는 방금 둔 돌로부터 최대 네 칸 안에서만 만들어질 수 있습니다.
        for (int step = -4; step <= 4; step++) {
            int r = row + dr * step;
            int c = col + dc * step;
            if (step == 0 || !inside(r, c) || board[r][c] != null) {
                continue;
            }
            board[r][c] = color;
            try {
                if (isOpenFour(board, r, c, dr, dc, color, row, col)) {
                    return true;
                }
            } finally {
                board[r][c] = null;
            }
        }
        return false;
    }

    // 열린 4: (r, c)를 지나는 연속 4개이며 원래 돌(originRow, originCol)을 포함하고,
    // 양 끝 빈칸 어느 쪽에 두어도 정확히 다섯 개가 되는 형태입니다.
    private static boolean isOpenFour(
        String[][] board,
        int r,
        int c,
        int dr,
        int dc,
        String color,
        int originRow,
        int originCol
    ) {
        List<Position> line = run(board, r, c, dr, dc, color);
        if (line.size() != 4 || !line.contains(new Position(originRow, originCol))) {
            return false;
        }
        Position first = line.getFirst();
        Position last = line.getLast();
        return (
            makesExactFive(board, first.row() - dr, first.col() - dc, -dr, -dc, color) &&
            makesExactFive(board, last.row() + dr, last.col() + dc, dr, dc, color)
        );
    }

    // 줄 끝의 (r, c)가 빈칸이고, 그 바깥 칸이 같은 색이 아니어야 두었을 때 정확히 다섯 개가 됩니다.
    // 바깥 칸에 같은 색이 있으면 여섯 개 이상(장목)이 되므로 열린 끝으로 보지 않습니다.
    private static boolean makesExactFive(
        String[][] board,
        int r,
        int c,
        int dr,
        int dc,
        String color
    ) {
        if (!inside(r, c) || board[r][c] != null) {
            return false;
        }
        int beyondRow = r + dr;
        int beyondCol = c + dc;
        return !inside(beyondRow, beyondCol) || !color.equals(board[beyondRow][beyondCol]);
    }

    // (row, col)을 지나며 같은 색이 끊김 없이 이어진 돌을 한쪽 끝부터 순서대로 반환합니다.
    private static List<Position> run(
        String[][] board,
        int row,
        int col,
        int dr,
        int dc,
        String color
    ) {
        int startRow = row;
        int startCol = col;
        // 반대 방향으로 끝까지 이동해 시작점을 찾은 뒤, 정방향으로 모읍니다.
        while (
            inside(startRow - dr, startCol - dc) &&
            color.equals(board[startRow - dr][startCol - dc])
        ) {
            startRow -= dr;
            startCol -= dc;
        }
        List<Position> line = new ArrayList<>();
        for (
            int r = startRow, c = startCol;
            inside(r, c) && color.equals(board[r][c]);
            r += dr, c += dc
        ) {
            line.add(new Position(r, c));
        }
        return line;
    }

    private static String[][] copyBoard(String[][] board) {
        return Arrays.stream(board)
            .map(String[]::clone)
            .toArray(String[][]::new);
    }

    // 배열 접근 전에 경계를 확인하고, 반대 색상 계산을 공통화합니다.
    private static boolean inside(int row, int col) {
        return row >= 0 && row < SIZE && col >= 0 && col < SIZE;
    }

    private static String opposite(String color) {
        return "black".equals(color) ? "white" : "black";
    }
}
