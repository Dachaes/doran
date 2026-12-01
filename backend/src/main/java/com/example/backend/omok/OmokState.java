package com.example.backend.omok;

import java.util.List;

// 오목 한 판의 공개 상태입니다. 돌은 "black"/"white", 빈 교차점은 null입니다.
// currentTurn은 종료 시 null, winner는 무승부이거나 진행 중이면 null입니다.
// winningLine은 승리한 정확히 다섯 개의 돌 위치이며, 승자가 없으면 빈 목록입니다.
// allowDoubleThree는 이번 판의 쌍삼 허용 여부이고 moveCount가 0일 때만 바꿀 수 있습니다.
// record라도 내부 배열은 바뀔 수 있으므로 외부 응답에는 OmokRules.copy로 복사합니다.
public record OmokState(
    String[][] board,
    String currentTurn,
    String status,
    Position lastMove,
    String winner,
    List<Position> winningLine,
    boolean allowDoubleThree,
    int moveCount
) {
    // 좌표는 [행][열]이며 각각 0~14입니다. 프런트엔드의 Position과 같은 JSON 구조입니다.
    public record Position(int row, int col) {}
}
