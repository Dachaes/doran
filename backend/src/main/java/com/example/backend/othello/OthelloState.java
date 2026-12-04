package com.example.backend.othello;

import com.example.backend.game.board.Position;

// 게임 규칙 상태를 전달하는 값 객체입니다. currentTurn은 종료 시 null,
// passedPlayer는 직전에 자동 패스한 색상, moveCount는 초기 돌을 제외한 착수 횟수입니다.
// winner는 이긴 색("black"/"white")이며 진행 중이거나 무승부면 null입니다. 오목·커넥트 4와 같은 형식입니다.
// 정상 종료는 돌이 더 많은 색, 기권 종료는 기권하지 않은 색이 이기며 서버(OthelloRules)가 정합니다.
// 좌표(Position)는 판 게임 공통 타입이며 행·열 모두 0~7입니다.
// record라도 내부 배열까지 불변은 아니므로 외부 응답에는 OthelloRules.copy로 복사합니다.
public record OthelloState(
    String[][] board,
    String currentTurn,
    String status,
    Position lastMove,
    String passedPlayer,
    int moveCount,
    String winner
) {}
