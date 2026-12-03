package com.example.backend.jumptower;

import static com.example.backend.jumptower.JumpTowerPhysics.*;
import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.jumptower.JumpTowerSimulator.Flight;
import com.example.backend.jumptower.JumpTowerSimulator.Outcome;
import com.example.backend.jumptower.JumpTowerState.Platform;
import com.example.backend.jumptower.JumpTowerState.Point;
import java.util.List;
import org.junit.jupiter.api.Test;

// 물리 상수의 역산과 고정 간격 시뮬레이션(벽 반사·옆면·아랫면·가시·추락)을 Spring 없이 검사합니다.
class JumpTowerPhysicsTests {

    // 벽 사이를 모두 덮는 바닥입니다. 점프 거리와 높이를 잴 때 씁니다.
    private static final Platform FLOOR = new Platform(0, 0, 0, WORLD_WIDTH, null, 0);

    private static Flight fly(
        Point start,
        JumpDirection direction,
        double power,
        Platform... platforms
    ) {
        return JumpTowerSimulator.fly(start, direction, power, List.of(platforms), -CAMERA_BELOW);
    }

    private static double apex(Flight flight) {
        return flight.frames().stream().mapToDouble(Point::y).max().orElseThrow();
    }

    @Test
    // 최소·최대 힘으로 평평한 바닥에서 뛰면 요청한 높이(키의 0.5배·6배)와 거리(너비의 1배·8배)가 나옵니다.
    void derivedSpeedsReproduceTheRequestedMinimumAndMaximumJumps() {
        Flight weakest = fly(new Point(1, 0), JumpDirection.RIGHT, 0, FLOOR);
        assertEquals(Outcome.LANDED, weakest.outcome());
        assertEquals(1.0 * PLAYER_WIDTH, weakest.end().x() - 1, 0.05);
        assertEquals(0.5 * PLAYER_HEIGHT, apex(weakest), 0.02);

        Flight strongest = fly(new Point(1, 0), JumpDirection.RIGHT, 1, FLOOR);
        assertEquals(Outcome.LANDED, strongest.outcome());
        assertEquals(8.0 * PLAYER_WIDTH, strongest.end().x() - 1, 0.05);
        assertEquals(6.0 * PLAYER_HEIGHT, apex(strongest), 0.02);
        // 최대 점프가 꼭대기까지 오르는 시간이 MAX_JUMP_RISE_SECONDS이므로 같은 높이로 돌아오면 그 두 배입니다.
        assertEquals(2 * MAX_JUMP_RISE_SECONDS * 1000, strongest.durationMillis(), 10);
        // 힘이 클수록 더 높이, 더 멀리 뜁니다.
        Flight middle = fly(new Point(1, 0), JumpDirection.RIGHT, 0.5, FLOOR);
        assertTrue(apex(weakest) < apex(middle) && apex(middle) < apex(strongest));
        assertTrue(weakest.end().x() < middle.end().x() && middle.end().x() < strongest.end().x());
    }

    @Test
    // 누른 시간은 0~최대 차지 시간으로 보정하고, 그 안에서는 힘과 선형 관계입니다.
    void chargeIsClampedAndLinear() {
        assertEquals(0, clampCharge(-100));
        assertEquals(0, clampCharge(Double.NEGATIVE_INFINITY));
        assertEquals(0, clampCharge(Double.NaN));
        assertEquals(MAX_CHARGE_MILLIS, clampCharge(MAX_CHARGE_MILLIS + 1));
        assertEquals(MAX_CHARGE_MILLIS, clampCharge(Double.POSITIVE_INFINITY));
        assertEquals(300, clampCharge(300));
        assertEquals(0, powerOf(-5));
        assertEquals(1, powerOf(10_000));
        assertEquals(0.5, powerOf(MAX_CHARGE_MILLIS / 2), 1e-12);
        // 아주 짧게 눌러도 최소 초속은 보장합니다.
        assertEquals(MIN_SPEED_X, speedX(powerOf(0)));
        assertEquals(MIN_SPEED_Y, speedY(powerOf(0)));
        assertEquals(MAX_SPEED_X, speedX(powerOf(MAX_CHARGE_MILLIS * 3)), 1e-12);
        assertEquals((MIN_SPEED_Y + MAX_SPEED_Y) / 2, speedY(0.5), 1e-12);
    }

    @Test
    // 벽에 부딪히면 가로 속도가 반사 계수만큼 줄어 반대로 바뀌고, 세로 움직임은 그대로 이어집니다.
    void wallsReflectHorizontalSpeedAndKeepVerticalMotion() {
        double power = 0.5;
        Flight flight = fly(new Point(1.5, 0), JumpDirection.LEFT, power, FLOOR);
        List<Point> frames = flight.frames();
        // 가장 왼쪽에 간 순간이 벽에 닿아 방향이 바뀐 때입니다.
        int turn = 0;
        for (int i = 1; i < frames.size(); i++) {
            if (frames.get(i).x() < frames.get(turn).x()) {
                turn = i;
            }
        }
        assertEquals(PLAYER_WIDTH / 2, frames.get(turn).x(), 0.1, "왼쪽 벽까지 가야 합니다.");
        // 벽에 닿기 전과 후의 프레임 사이 가로 이동량으로 속도를 비교합니다.
        double frameSeconds = FRAME_MILLIS / 1000;
        double before = (frames.get(1).x() - frames.get(0).x()) / frameSeconds;
        double after = (frames.get(turn + 3).x() - frames.get(turn + 2).x()) / frameSeconds;
        assertEquals(-speedX(power), before, 0.1);
        assertEquals(speedX(power) * BOUNCE, after, 0.1);
        // 세로 위치는 벽과 관계없이 같은 포물선을 따릅니다. 벽이 없을 때(반대 방향 점프)의 높이와 비교합니다.
        Flight free = fly(new Point(7, 0), JumpDirection.RIGHT, power, FLOOR);
        for (int i = 0; i < Math.min(frames.size(), free.frames().size()) - 1; i++) {
            assertEquals(free.frames().get(i).y(), frames.get(i).y(), 1e-3);
        }
        // 튕겨 나와 바닥에 다시 섭니다.
        assertEquals(Outcome.LANDED, flight.outcome());
        assertTrue(flight.end().x() > PLAYER_WIDTH / 2);
    }

    @Test
    // 발판 옆면에 부딪히면 튕겨 나오고, 아래에서 위로는 통과하지 못합니다.
    void platformSidesBounceAndUndersidesBlock() {
        // 오른쪽에 높은 벽처럼 선 발판의 옆면으로 낮게 뛰면 튕겨서 바닥으로 돌아옵니다.
        Platform wall = new Platform(1, 4, 3, 2, null, 0);
        Platform floor = new Platform(0, 0, 0, 4, null, 0);
        Flight side = fly(new Point(2.5, 0), JumpDirection.RIGHT, 0.3, floor, wall);
        assertTrue(
            side
                .frames()
                .stream()
                .allMatch(point -> point.x() <= wall.left() - 0.5 + 1e-3)
        );
        assertEquals(Outcome.LANDED, side.outcome());
        assertEquals(0, side.landedOn().level());

        // 바로 위에 넓은 발판이 있으면 머리가 아랫면에 막혀 그 위로 올라가지 못합니다.
        Platform ceiling = new Platform(1, 2, 3, 6, null, 0);
        Flight bonk = fly(new Point(5, 0), JumpDirection.RIGHT, 1, FLOOR, ceiling);
        assertTrue(
            bonk
                .frames()
                .stream()
                .allMatch(point -> point.y() + PLAYER_HEIGHT <= ceiling.bottom() + 1e-3)
        );
        assertEquals(Outcome.LANDED, bonk.outcome());
        assertEquals(0, bonk.landedOn().level());
    }

    @Test
    // 발판 윗면에 위에서 내려앉아야 안착입니다. 다음 발판에 닿으면 그 발판이 결과에 담깁니다.
    void landingRequiresComingDownOntoTheTopSurface() {
        Platform start = new Platform(0, 0, 0, 4, null, 0);
        Platform target = new Platform(1, 6, 2, 4, null, 0);
        Flight flight = fly(new Point(2, 0), JumpDirection.RIGHT, 0.65, start, target);
        assertEquals(Outcome.LANDED, flight.outcome());
        assertEquals(1, flight.landedOn().level());
        assertEquals(target.top(), flight.end().y(), 1e-9);
        // 마지막 궤적 점이 착지 위치이며, 재생 시간은 프레임 간격과 맞습니다.
        assertEquals(flight.end().x(), flight.frames().getLast().x(), 1e-3);
        int frames = flight.frames().size();
        assertTrue(flight.durationMillis() <= (frames - 1) * FRAME_MILLIS + 1);
        assertTrue(flight.durationMillis() > (frames - 2) * FRAME_MILLIS - 1);
    }

    @Test
    // 가시 상자에 닿으면 바로 끝납니다. 내려앉는 자리가 가시 위이거나 옆에서 걸어 들어가도 같습니다.
    void spikesEndTheJumpAndSafeGroundDoesNot() {
        Platform start = new Platform(0, 0, 0, 4, null, 0);
        Platform spiky = new Platform(1, 5, 0.5, 5, "LEFT", 1.5);
        assertEquals(spiky.left(), spiky.spikeStart());
        assertEquals(spiky.left() + 1.5, spiky.spikeEnd());
        Flight hit = null;
        Flight safe = null;
        for (int i = 0; i <= 100; i++) {
            Flight flight = fly(new Point(2, 0), JumpDirection.RIGHT, i / 100.0, start, spiky);
            if (flight.outcome() == Outcome.SPIKE && hit == null) {
                hit = flight;
            }
            if (flight.outcome() == Outcome.LANDED && flight.landedOn().level() == 1) {
                safe = flight;
            }
        }
        assertNotNull(hit, "가시에 닿는 힘이 있어야 합니다.");
        assertNotNull(safe, "가시를 넘어 안전하게 서는 힘이 있어야 합니다.");
        // 안전하게 선 자리는 몸 전체가 가시 구간 밖입니다.
        assertTrue(safe.end().x() - PLAYER_WIDTH / 2 >= spiky.spikeEnd() - 1e-9);
        // 오른쪽 가시도 같은 규칙입니다.
        Platform right = new Platform(1, 5, 0, 5, "RIGHT", 2);
        assertEquals(right.right() - 2, right.spikeStart());
        assertEquals(right.right(), right.spikeEnd());
        assertTrue(JumpTowerSimulator.touchesSpike(right.right() - 1, 0, List.of(right)));
        assertFalse(JumpTowerSimulator.touchesSpike(right.left() + 1, 0, List.of(right)));
    }

    @Test
    // 발판을 벗어나 화면 아래 경계 밑으로 떨어지면 추락입니다.
    void fallingBelowTheViewIsAFall() {
        Platform narrow = new Platform(0, 6, 0, 2, null, 0);
        Flight flight = fly(new Point(7, 0), JumpDirection.RIGHT, 0.4, narrow);
        assertEquals(Outcome.FELL, flight.outcome());
        assertNull(flight.landedOn());
        assertTrue(flight.end().y() + PLAYER_HEIGHT < -CAMERA_BELOW);
    }
}
