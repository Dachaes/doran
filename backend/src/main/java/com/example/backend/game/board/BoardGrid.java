package com.example.backend.game.board;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 판 게임(오델로·오목·커넥트 4)의 규칙 엔진이 함께 쓰는 판 계산 도구입니다.
 * 판은 String[행][열]이며 "black"/"white"는 돌, null은 빈칸입니다.
 * 판 크기는 배열에서 읽으므로 8×8, 15×15, 6×7 판 모두 같은 함수를 씁니다.
 */
public final class BoardGrid {

    // 상태를 저장하지 않는 static 함수 모음이므로 인스턴스 생성을 막습니다.
    private BoardGrid() {}

    // 바깥 배열과 각 행 배열을 모두 복사합니다. 복사본을 바꿔도 원래 판은 그대로입니다.
    public static String[][] copy(String[][] board) {
        return Arrays.stream(board)
            .map(String[]::clone)
            .toArray(String[][]::new);
    }

    // 배열에 접근하기 전에 (row, col)이 판 안인지 확인합니다.
    public static boolean inside(String[][] board, int row, int col) {
        return row >= 0 && row < board.length && col >= 0 && col < board[0].length;
    }

    // 상대 색상입니다. 흑(선공)과 백(후공) 두 가지만 있습니다.
    public static String opposite(String color) {
        return "black".equals(color) ? "white" : "black";
    }

    // (row, col)을 지나며 color가 끊김 없이 이어진 칸을 한쪽 끝부터 순서대로 반환합니다.
    // (dr, dc)는 줄의 방향입니다. 예: (0, 1)은 가로, (1, 1)은 ↘ 대각선. 반대 방향도 같은 줄로 함께 셉니다.
    public static List<Position> run(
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
            inside(board, startRow - dr, startCol - dc) &&
            color.equals(board[startRow - dr][startCol - dc])
        ) {
            startRow -= dr;
            startCol -= dc;
        }
        List<Position> line = new ArrayList<>();
        for (
            int r = startRow, c = startCol;
            inside(board, r, c) && color.equals(board[r][c]);
            r += dr, c += dc
        ) {
            line.add(new Position(r, c));
        }
        return line;
    }
}
