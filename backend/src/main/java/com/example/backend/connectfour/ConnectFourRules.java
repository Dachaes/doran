package com.example.backend.connectfour;

import com.example.backend.connectfour.ConnectFourState.Position;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 커넥트 4의 최종 착수 판정을 담당하는 순수 규칙 엔진입니다. HTTP나 방 인증에 의존하지 않습니다.
 *
 * <p>적용 규칙
 *
 * <ul>
 *   <li>세로로 세운 7열 × 6행 판에 선공(black)부터 번갈아 말을 떨어뜨립니다. 패스는 없습니다.
 *   <li>플레이어는 열만 고르고, 말은 그 열의 가장 아래 빈 칸에 놓입니다. 가득 찬 열은 고를 수 없습니다.
 *   <li>가로·세로·대각선으로 같은 색 말이 4개 이상 이어지면 승리합니다.
 *   <li>42칸이 모두 찰 때까지 승자가 없으면 무승부입니다.
 * </ul>
 */
public final class ConnectFourRules {

    public static final int ROWS = 6;
    public static final int COLUMNS = 7;
    // 승리에 필요한 연속 말의 수입니다.
    private static final int CONNECT = 4;

    // 한 줄을 이루는 네 방향(가로, 세로, ↘ 대각선, ↗ 대각선)입니다.
    // 반대 방향은 같은 줄이므로 run이 양쪽을 함께 셉니다.
    private static final int[][] DIRECTIONS = { { 0, 1 }, { 1, 0 }, { 1, 1 }, { -1, 1 } };

    // 상태를 저장하지 않는 static 함수 모음이므로 인스턴스 생성을 막습니다.
    private ConnectFourRules() {}

    // 빈 판에서 선공(black)이 먼저 시작합니다.
    public static ConnectFourState initial() {
        return new ConnectFourState(
            new String[ROWS][COLUMNS],
            "black",
            "playing",
            null,
            null,
            List.of(),
            0
        );
    }

    // 바깥 배열과 각 행 배열을 모두 복사합니다. 문자열·Position·불변 목록은 공유해도 안전합니다.
    public static ConnectFourState copy(ConnectFourState game) {
        return new ConnectFourState(
            copyBoard(game.board()),
            game.currentTurn(),
            game.status(),
            game.lastMove(),
            game.winner(),
            game.winningLine(),
            game.moveCount()
        );
    }

    // 고른 열에 현재 차례의 말을 떨어뜨린 새 상태를 만듭니다. 원래 상태는 바꾸지 않습니다.
    // 둘 수 없는 수(끝난 게임, 판 밖의 열, 가득 찬 열)는 예외로 알립니다.
    public static ConnectFourState drop(ConnectFourState game, int col) {
        if (!"playing".equals(game.status())) {
            throw new IllegalArgumentException("이미 끝난 게임입니다.");
        }
        if (col < 0 || col >= COLUMNS) {
            throw new IllegalArgumentException("판 안의 열을 골라 주세요.");
        }
        int row = landingRow(game.board(), col);
        if (row < 0) {
            throw new IllegalArgumentException("가득 찬 열에는 둘 수 없어요.");
        }
        String color = game.currentTurn();
        String[][] board = copyBoard(game.board());
        board[row][col] = color;
        Position move = new Position(row, col);
        int moveCount = game.moveCount() + 1;

        // 1) 방금 놓은 말을 지나는 줄 중 4개 이상 이어진 줄이 있으면 바로 승리입니다.
        List<Position> line = winningLine(board, row, col);
        if (!line.isEmpty()) {
            return new ConnectFourState(board, null, "finished", move, color, line, moveCount);
        }
        // 2) 승자 없이 판이 가득 차면 무승부입니다. 말은 한 칸씩만 채워지므로 수의 개수로 확인합니다.
        if (moveCount == ROWS * COLUMNS) {
            return new ConnectFourState(board, null, "finished", move, null, List.of(), moveCount);
        }
        // 3) 그 밖에는 상대 차례로 넘깁니다.
        return new ConnectFourState(
            board,
            opposite(color),
            "playing",
            move,
            null,
            List.of(),
            moveCount
        );
    }

    // 열의 가장 아래 빈 칸의 행 번호입니다. 아래(5행)부터 위로 찾고, 가득 찼으면 -1입니다.
    static int landingRow(String[][] board, int col) {
        for (int row = ROWS - 1; row >= 0; row--) {
            if (board[row][col] == null) {
                return row;
            }
        }
        return -1;
    }

    // 방금 놓은 말을 지나며 4개 이상 이어진 모든 줄의 위치를 모읍니다.
    // 한 수로 가로와 대각선을 동시에 완성할 수도 있으므로 해당하는 줄을 모두 합치고, 겹치는 칸은 한 번만 넣습니다.
    static List<Position> winningLine(String[][] board, int row, int col) {
        String color = board[row][col];
        Set<Position> cells = new LinkedHashSet<>();
        for (int[] direction : DIRECTIONS) {
            List<Position> line = run(board, row, col, direction[0], direction[1], color);
            if (line.size() >= CONNECT) {
                cells.addAll(line);
            }
        }
        return List.copyOf(cells);
    }

    // (row, col)을 지나며 같은 색이 끊김 없이 이어진 말을 한쪽 끝부터 순서대로 반환합니다.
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
        return row >= 0 && row < ROWS && col >= 0 && col < COLUMNS;
    }

    private static String opposite(String color) {
        return "black".equals(color) ? "white" : "black";
    }
}
