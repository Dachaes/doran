package com.example.backend.pong;

import java.util.List;

// 퐁 한 판의 공개 상태입니다. 서버 내부의 가변 배열과 컬렉션은 snapshot에서 복사합니다.
public record PongState(
    double width,
    double height,
    double paddleWidth,
    double paddleHeight,
    double ballRadius,
    int winningScore,
    List<Paddle> paddles,
    Ball ball,
    double speed,
    String servingPlayerId,
    int serveRemainingMillis,
    boolean paused,
    boolean finished,
    String winnerPlayerId
) {
    // 패들 중심 좌표와 해당 참가자의 서버 확정 점수입니다.
    public record Paddle(String playerId, double x, double y, int score) {}

    // 공의 서버 좌표입니다. 클라이언트는 속도로 다음 위치를 예측하지 않습니다.
    public record Ball(double x, double y) {}
}
