package com.example.backend.pong;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** 서버 전용 퐁 규칙입니다. 클라이언트는 목표 x만 보내며 위치·충돌·점수는 여기서 계산합니다. */
public final class PongMatch {

    public static final double WIDTH = 800;
    public static final double HEIGHT = 1000;
    public static final double PADDLE_WIDTH = 160;
    public static final double PADDLE_HEIGHT = 16;
    public static final double PADDLE_INSET = 56;
    public static final double BALL_RADIUS = 12;
    public static final double PADDLE_SPEED = 850;
    public static final double INITIAL_SPEED = 420;
    public static final double MAX_SPEED = 1000;
    public static final int WINNING_SCORE = 7;
    public static final double SERVE_SECONDS = 1.2;
    private static final double MAX_ANGLE = Math.PI / 3;
    private static final double STEP_SECONDS = 1.0 / 240;
    private static final double EPSILON = 1e-9;

    // 첫 참가자는 방장이며 아래쪽을 맡습니다. 상대 화면은 프런트엔드가 세로로 뒤집습니다.
    private final List<String> playerIds;
    private final double[] paddles = { WIDTH / 2, WIDTH / 2 };
    private final double[] targets = { WIDTH / 2, WIDTH / 2 };
    private final int[] scores = { 0, 0 };
    private double ballX = WIDTH / 2;
    private double ballY;
    private double velocityX;
    private double velocityY;
    private double speed = INITIAL_SPEED;
    private int server;
    private double serveRemaining = SERVE_SECONDS;
    private boolean paused = true;
    private boolean finished;
    private String winnerPlayerId;
    private Instant lastTick;

    public PongMatch(List<String> playerIds) {
        if (playerIds.size() != 2 || playerIds.get(0).equals(playerIds.get(1))) {
            throw new IllegalArgumentException("퐁은 서로 다른 두 참가자가 필요합니다.");
        }
        this.playerIds = List.copyOf(playerIds);
        attachBall();
    }

    public void target(String playerId, double x) {
        int index = playerIds.indexOf(playerId);
        if (index < 0 || !Double.isFinite(x)) {
            throw new IllegalArgumentException("참가자와 패들 위치를 확인해 주세요.");
        }
        // 요청 횟수로 이동 거리를 늘릴 수 없습니다. 실제 이동은 tick의 경과 시간만 사용합니다.
        targets[index] = Math.clamp(x, PADDLE_WIDTH / 2, WIDTH - PADDLE_WIDTH / 2);
    }

    public boolean tick(Instant now, boolean connected) {
        if (finished) {
            return false;
        }
        if (!connected || paused || lastTick == null) {
            boolean changed = paused == connected;
            paused = !connected;
            lastTick = now;
            if (paused) {
                // 복구 후 예전 손가락 위치를 향해 패들이 혼자 움직이지 않도록 입력도 멈춥니다.
                System.arraycopy(paddles, 0, targets, 0, paddles.length);
            }
            return changed;
        }
        // 시계 역행은 무시합니다. 긴 서버 지연은 최대 100ms만 진행해 복귀 순간 득점하지 않습니다.
        if (!now.isAfter(lastTick)) {
            return false;
        }
        double elapsed = Math.min(0.1, Duration.between(lastTick, now).toNanos() / 1_000_000_000.0);
        lastTick = now;
        while (elapsed > EPSILON && !finished) {
            double step = Math.min(STEP_SECONDS, elapsed);
            for (int i = 0; i < paddles.length; i++) {
                paddles[i] += Math.clamp(
                    targets[i] - paddles[i],
                    -PADDLE_SPEED * step,
                    PADDLE_SPEED * step
                );
            }
            if (serveRemaining > 0) {
                attachBall();
                double waiting = Math.min(serveRemaining, step);
                serveRemaining = Math.max(0, serveRemaining - waiting);
                if (serveRemaining < EPSILON) {
                    serveRemaining = 0;
                    velocityX = 0;
                    velocityY = server == 0 ? -speed : speed;
                    advanceBall(step - waiting);
                }
            } else {
                advanceBall(step);
            }
            elapsed -= step;
        }
        return true;
    }

    // 충돌 지점까지 먼저 이동한 후 남은 시간을 계산하므로 빠른 공도 패들을 통과하지 않습니다.
    private void advanceBall(double remaining) {
        boolean missedPaddle = false;
        while (remaining > EPSILON && !finished && serveRemaining == 0) {
            int defender = velocityY > 0 ? 0 : 1;
            double face = paddleFace(defender);
            double wallTime =
                velocityX == 0
                    ? Double.POSITIVE_INFINITY
                    : ((velocityX > 0 ? WIDTH - BALL_RADIUS : BALL_RADIUS) - ballX) / velocityX;
            double paddleTime = (face - ballY) / velocityY;
            if (paddleTime < -EPSILON || missedPaddle) {
                paddleTime = Double.POSITIVE_INFINITY;
            }
            double goalTime =
                ((velocityY > 0 ? HEIGHT + BALL_RADIUS : -BALL_RADIUS) - ballY) / velocityY;
            double collision = Math.max(0, Math.min(wallTime, Math.min(paddleTime, goalTime)));
            double travel = Math.min(remaining, collision);
            ballX += velocityX * travel;
            ballY += velocityY * travel;
            remaining -= travel;
            if (collision > travel + EPSILON) {
                break;
            }
            if (wallTime <= paddleTime && wallTime <= goalTime) {
                velocityX = -velocityX;
            } else if (paddleTime <= goalTime) {
                if (Math.abs(ballX - paddles[defender]) <= PADDLE_WIDTH / 2 + BALL_RADIUS) {
                    // 중앙은 수직, 양 끝은 최대 60도입니다. 수평에 갇히지 않도록 각도를 제한합니다.
                    double hit = Math.clamp(
                        (ballX - paddles[defender]) / (PADDLE_WIDTH / 2),
                        -1,
                        1
                    );
                    speed = Math.min(MAX_SPEED, speed * 1.02);
                    velocityX = Math.sin(hit * MAX_ANGLE) * speed;
                    velocityY = Math.cos(hit * MAX_ANGLE) * speed * (defender == 0 ? -1 : 1);
                } else {
                    missedPaddle = true;
                }
            } else {
                score(1 - defender);
            }
        }
    }

    private double paddleFace(int index) {
        return index == 0
            ? HEIGHT - PADDLE_INSET - PADDLE_HEIGHT / 2 - BALL_RADIUS
            : PADDLE_INSET + PADDLE_HEIGHT / 2 + BALL_RADIUS;
    }

    private void attachBall() {
        ballX = paddles[server];
        ballY = paddleFace(server);
    }

    private void score(int scorer) {
        scores[scorer]++;
        velocityX = 0;
        velocityY = 0;
        if (scores[scorer] == WINNING_SCORE) {
            finished = true;
            winnerPlayerId = playerIds.get(scorer);
            return;
        }
        server = scorer;
        speed = INITIAL_SPEED;
        serveRemaining = SERVE_SECONDS;
        attachBall();
    }

    public boolean finished() {
        return finished;
    }

    public View snapshot() {
        return new View(
            WIDTH,
            HEIGHT,
            PADDLE_WIDTH,
            PADDLE_HEIGHT,
            BALL_RADIUS,
            WINNING_SCORE,
            List.of(
                new Paddle(playerIds.get(0), paddles[0], HEIGHT - PADDLE_INSET, scores[0]),
                new Paddle(playerIds.get(1), paddles[1], PADDLE_INSET, scores[1])
            ),
            new Ball(ballX, ballY),
            speed,
            playerIds.get(server),
            (int) Math.ceil(serveRemaining * 1000),
            paused,
            finished,
            winnerPlayerId
        );
    }

    public record Paddle(String playerId, double x, double y, int score) {}

    public record Ball(double x, double y) {}

    public record View(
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
    ) {}
}
