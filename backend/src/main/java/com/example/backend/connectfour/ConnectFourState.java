package com.example.backend.connectfour;

import java.util.List;

// 커넥트 4 한 판의 공개 상태입니다. 말은 "black"(선공)/"white"(후공), 빈 칸은 null입니다.
// 색 이름은 참가자 color와 같은 값을 써서 차례 확인을 오셀로·오목과 똑같이 합니다.
// 화면에서는 black을 빨간 말, white를 노란 말로 그립니다.
// board는 [행][열]이며 0행이 맨 위, 5행이 맨 아래입니다. 말은 아래(5행)부터 쌓입니다.
// currentTurn은 종료 시 null, winner는 무승부이거나 진행 중이면 null입니다.
// winningLine은 승리한 줄(4칸 이상)의 위치이며, 승자가 없으면 빈 목록입니다.
// record라도 내부 배열은 바뀔 수 있으므로 외부 응답에는 ConnectFourRules.copy로 복사합니다.
public record ConnectFourState(
    String[][] board,
    String currentTurn,
    String status,
    Position lastMove,
    String winner,
    List<Position> winningLine,
    int moveCount
) {
    // 좌표는 [행][열]이며 행은 0~5, 열은 0~6입니다. 프런트엔드의 Position과 같은 JSON 구조입니다.
    public record Position(int row, int col) {}
}
