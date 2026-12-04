package com.example.backend.game;

/**
 * 흑(선공)·백(후공)이 번갈아 한 수씩 두는 판 게임(오델로·오목·커넥트 4)의 공통 기능입니다.
 * 착수 입력(room/RoomGameInputs.move)은 게임 종류를 따로 확인하지 않고 이 인터페이스로 차례 확인과 착수를 처리합니다.
 * 새 턴제 판 게임은 이 인터페이스를 구현하고 GameType에서 turnBoard를 true로 지정합니다.
 */
public interface TurnBoardMatch<S> extends GameMatch<S> {
    // 지금 둘 차례인 색("black"/"white")입니다. 끝난 판은 null입니다.
    String currentTurn();

    // 열만 고르면 놓일 칸을 서버가 정하는 게임(커넥트 4)이면 true입니다. 이때 착수 요청의 row는 받지 않습니다.
    default boolean columnOnly() {
        return false;
    }

    // 현재 차례의 돌을 (row, col)에 둡니다. columnOnly 게임은 row를 쓰지 않습니다.
    // 둘 수 없는 수는 IllegalArgumentException으로 알리며, 이때 판은 바뀌지 않습니다.
    void play(int row, int col);
}
