package com.example.backend.snake;

import java.util.List;

// 뱀 한 판의 공개 상태입니다. 서버 내부의 가변 목록은 snapshot에서 복사합니다.
// draw는 두 뱀이 같은 틱에 쓰러져 승자 없이 끝났는지를 나타냅니다(finished=true이고 winnerPlayerId=null).
public record SnakeState(
    int width,
    int height,
    int tickMillis,
    List<Snake> snakes,
    List<Point> foods,
    int countdownRemainingMillis,
    boolean paused,
    boolean finished,
    String winnerPlayerId,
    boolean draw
) {
    // body의 첫 칸이 머리, 마지막 칸이 꼬리입니다. score는 먹은 먹이 수입니다.
    public record Snake(
        String playerId,
        List<Point> body,
        Direction direction,
        boolean alive,
        int score
    ) {}

    // 격자 칸 좌표입니다. (0, 0)이 왼쪽 위입니다.
    public record Point(int x, int y) {}
}
