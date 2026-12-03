package com.example.backend.jumptower;

import static com.example.backend.jumptower.JumpTowerPhysics.BOUNCE;
import static com.example.backend.jumptower.JumpTowerPhysics.GRAVITY;
import static com.example.backend.jumptower.JumpTowerPhysics.MAX_FLIGHT_SECONDS;
import static com.example.backend.jumptower.JumpTowerPhysics.PLAYER_HEIGHT;
import static com.example.backend.jumptower.JumpTowerPhysics.PLAYER_WIDTH;
import static com.example.backend.jumptower.JumpTowerPhysics.SPIKE_HEIGHT;
import static com.example.backend.jumptower.JumpTowerPhysics.STEPS_PER_FRAME;
import static com.example.backend.jumptower.JumpTowerPhysics.STEP_SECONDS;
import static com.example.backend.jumptower.JumpTowerPhysics.WORLD_WIDTH;

import com.example.backend.jumptower.JumpTowerState.Platform;
import com.example.backend.jumptower.JumpTowerState.Point;
import java.util.ArrayList;
import java.util.List;

/**
 * 점프 한 번을 고정 시간 간격(STEP_SECONDS)으로 시뮬레이션합니다. 상태를 갖지 않는 순수 계산입니다.
 * 판(JumpTowerMatch)과 발판 생성기(JumpTowerCourse)가 같은 계산을 쓰므로,
 * 생성기가 "닿는다"고 확인한 궤적과 실제 점프의 궤적이 똑같습니다.
 *
 * <p>한 간격의 처리 순서
 * <ol>
 *   <li>가로로 움직입니다. 벽이나 발판 옆면에 부딪히면 그 면에 붙이고 가로 속도를 반대로 바꿉니다(세로 속도는 유지).</li>
 *   <li>세로로 움직입니다. 발판 윗면을 위에서 아래로 지나치면 안착하고,
 *       아랫면을 아래에서 위로 지나치면 머리가 부딪혀 더 오르지 못하고 떨어지기 시작합니다.</li>
 *   <li>가시에 닿았는지, 화면 아래로 떨어졌는지 확인합니다.</li>
 * </ol>
 * 가로와 세로를 나누어 움직이면 모서리에 비스듬히 부딪혀도 어느 면에 닿았는지 분명해집니다.
 * 한 간격 안의 세로 이동은 포물선 공식(y + vy·t − g·t²/2)으로 계산해 간격 크기에 따른 오차가 없습니다.
 */
final class JumpTowerSimulator {

    // 실수 계산 오차 때문에 "딱 맞닿은" 상태를 겹침으로 오해하지 않도록 두는 아주 작은 여유입니다.
    private static final double EPSILON = 1e-9;
    private static final double HALF_WIDTH = PLAYER_WIDTH / 2;

    private JumpTowerSimulator() {}

    enum Outcome {
        // 어느 발판의 윗면에 안전하게 섰습니다. 어느 발판인지는 Flight.landedOn입니다.
        LANDED,
        // 가시에 닿았습니다.
        SPIKE,
        // 발판에 서지 못하고 화면 아래로 떨어졌습니다.
        FELL,
    }

    // 점프 한 번의 결과입니다. landedOn은 LANDED일 때만 있고, end는 마지막 위치입니다.
    // frames는 화면 재생용으로 1/60초마다 기록한 위치이며, 마지막 점은 durationMillis 시각의 위치입니다.
    record Flight(
        Outcome outcome,
        Platform landedOn,
        Point end,
        List<Point> frames,
        long durationMillis
    ) {}

    /**
     * start에서 direction 쪽으로 power(0~1)의 힘으로 뛰었을 때의 궤적을 계산합니다.
     * platforms는 화면에 있는 발판들이고, fallLine은 화면 아래 경계의 높이입니다.
     */
    static Flight fly(
        Point start,
        JumpDirection direction,
        double power,
        List<Platform> platforms,
        double fallLine
    ) {
        double x = start.x();
        double y = start.y();
        double vx = direction.sign() * JumpTowerPhysics.speedX(power);
        double vy = JumpTowerPhysics.speedY(power);
        double dt = STEP_SECONDS;
        List<Point> frames = new ArrayList<>();
        frames.add(rounded(x, y));
        int maxSteps = (int) Math.ceil(MAX_FLIGHT_SECONDS / dt);
        for (int step = 1; step <= maxSteps; step++) {
            // 1. 가로 이동과 벽·옆면 반사
            double nextX = x + vx * dt;
            if (nextX - HALF_WIDTH < 0) {
                nextX = HALF_WIDTH;
                vx = -vx * BOUNCE;
            } else if (nextX + HALF_WIDTH > WORLD_WIDTH) {
                nextX = WORLD_WIDTH - HALF_WIDTH;
                vx = -vx * BOUNCE;
            }
            for (Platform platform : platforms) {
                // 몸이 발판 두께 높이에 걸쳐 있는데, 이번 간격에 처음으로 가로로 겹치게 되면 옆면에 부딪힌 것입니다.
                boolean sideHit =
                    overlapsBody(y, platform) &&
                    !overlapsAcross(x, platform) &&
                    overlapsAcross(nextX, platform);
                if (sideHit) {
                    nextX =
                        x < platform.left()
                            ? platform.left() - HALF_WIDTH
                            : platform.right() + HALF_WIDTH;
                    vx = -vx * BOUNCE;
                }
            }
            x = nextX;

            // 2. 세로 이동과 윗면 안착·아랫면 충돌
            double nextY = y + vy * dt - 0.5 * GRAVITY * dt * dt;
            double nextVy = vy - GRAVITY * dt;
            Platform landed = null;
            for (Platform platform : platforms) {
                if (!overlapsAcross(x, platform)) {
                    continue;
                }
                if (y >= platform.top() - EPSILON && nextY < platform.top()) {
                    // 발이 윗면보다 위에 있다가 아래로 지나치려 하면 윗면에 세웁니다.
                    nextY = platform.top();
                    landed = platform;
                } else if (
                    y + PLAYER_HEIGHT <= platform.bottom() + EPSILON &&
                    nextY + PLAYER_HEIGHT > platform.bottom()
                ) {
                    // 아래에서 위로는 통과하지 못합니다. 머리를 아랫면에 붙이고 세로 속도를 0으로 만듭니다.
                    nextY = platform.bottom() - PLAYER_HEIGHT;
                    nextVy = 0;
                }
            }
            y = nextY;
            vy = nextVy;

            // 3. 판정: 가시가 가장 우선이고, 그다음 안착, 추락 순입니다.
            Outcome outcome = null;
            if (touchesSpike(x, y, platforms)) {
                outcome = Outcome.SPIKE;
            } else if (landed != null) {
                outcome = Outcome.LANDED;
            } else if (y + PLAYER_HEIGHT < fallLine || step == maxSteps) {
                // 머리까지 화면 아래 경계 밑으로 내려가면 추락입니다.
                // 안전 한도까지 끝나지 않는 일은 없지만, 생기더라도 추락으로 처리해 판이 멈추지 않게 합니다.
                outcome = Outcome.FELL;
            }
            boolean frameStep = step % STEPS_PER_FRAME == 0;
            if (frameStep || outcome != null) {
                frames.add(rounded(x, y));
            }
            if (outcome != null) {
                return new Flight(
                    outcome,
                    outcome == Outcome.LANDED ? landed : null,
                    new Point(x, y),
                    List.copyOf(frames),
                    Math.round(step * dt * 1000)
                );
            }
        }
        // for 문의 마지막 간격에서 항상 반환하므로 여기에 오지 않습니다.
        throw new IllegalStateException("점프 계산이 끝나지 않았습니다.");
    }

    // 플레이어 몸(x-0.5 ~ x+0.5)과 발판이 가로로 겹치는지입니다. 끝이 딱 맞닿은 것은 겹침이 아닙니다.
    static boolean overlapsAcross(double x, Platform platform) {
        return (
            x - HALF_WIDTH < platform.right() - EPSILON &&
            x + HALF_WIDTH > platform.left() + EPSILON
        );
    }

    // 플레이어 몸(y ~ y+키)이 발판 두께 구간(아랫면 ~ 윗면)에 걸쳐 있는지입니다.
    // 발판 위에 서 있으면(y = 윗면) 걸친 것이 아니므로 옆면 충돌로 보지 않습니다.
    private static boolean overlapsBody(double y, Platform platform) {
        return y < platform.top() - EPSILON && y + PLAYER_HEIGHT > platform.bottom() + EPSILON;
    }

    // 플레이어 몸이 어느 발판의 가시 상자(가시 구간 × 윗면 ~ 윗면+가시 높이)와 겹치는지입니다.
    // 지금 서 있는 발판의 가시도 똑같이 검사하므로 위치를 조정하다 닿아도 패배입니다.
    static boolean touchesSpike(double x, double y, List<Platform> platforms) {
        for (Platform platform : platforms) {
            if (platform.spikeSide() == null) {
                continue;
            }
            boolean across =
                x - HALF_WIDTH < platform.spikeEnd() - EPSILON &&
                x + HALF_WIDTH > platform.spikeStart() + EPSILON;
            boolean upDown =
                y < platform.top() + SPIKE_HEIGHT - EPSILON &&
                y + PLAYER_HEIGHT > platform.top() + EPSILON;
            if (across && upDown) {
                return true;
            }
        }
        return false;
    }

    // 화면으로 보내는 궤적은 소수 셋째 자리까지만 남겨 응답 크기를 줄입니다. 판정은 반올림 전 값으로 합니다.
    private static Point rounded(double x, double y) {
        return new Point(Math.round(x * 1000) / 1000.0, Math.round(y * 1000) / 1000.0);
    }
}
