package com.example.backend.jumptower;

import com.example.backend.jumptower.JumpTowerSimulator.Flight;
import com.example.backend.jumptower.JumpTowerSimulator.Outcome;
import com.example.backend.jumptower.JumpTowerState.Platform;
import com.example.backend.jumptower.JumpTowerState.Point;
import java.util.function.Predicate;

/**
 * 테스트에서 "원하는 결과가 나오는 점프 입력"을 찾는 도우미입니다. 다른 패키지(방 서비스 테스트)에서도 씁니다.
 * 서버와 같은 시뮬레이터로 0~100% 힘을 1%씩 두 방향 모두 뛰어 보고, 원하는 결과가 이어지는 힘 구간의 가운데를 고릅니다.
 * 구간 가운데를 고르면 누른 시간 → 힘 변환의 미세한 반올림 차이로 결과가 바뀌지 않습니다.
 */
public final class JumpTowerInputs {

    private JumpTowerInputs() {}

    // 서버로 보낼 점프 입력입니다.
    public record Input(JumpDirection direction, double chargeMillis) {}

    public enum Goal {
        NEXT,
        SAME,
        SPIKE,
        FALL,
    }

    // state에서 goal 결과가 나오는 입력을 찾습니다. 없으면 null입니다.
    public static Input find(JumpTowerState state, Goal goal) {
        Platform current = state.platforms().get(0);
        Platform next = state.platforms().get(1);
        return find(
            state,
            flight ->
                switch (goal) {
                    case NEXT -> flight.outcome() == Outcome.LANDED &&
                        flight.landedOn().level() == next.level();
                    case SAME -> flight.outcome() == Outcome.LANDED &&
                        flight.landedOn().level() == current.level();
                    case SPIKE -> flight.outcome() == Outcome.SPIKE;
                    case FALL -> flight.outcome() == Outcome.FELL;
                }
        );
    }

    /**
     * 다음 발판에 바로 닿지 않을 때 쓰는 위치 조정 점프입니다(같은 발판에 다시 내려앉아 차례 유지).
     * 내려앉은 자리에서 다음 발판에 닿는 점프를 먼저 고르고, 없으면 다음 발판 쪽으로 0.5 이상 다가가는 점프를 고릅니다.
     * 둘 다 없으면 null입니다.
     */
    public static Input reposition(JumpTowerState state) {
        Platform current = state.platforms().get(0);
        Platform next = state.platforms().get(1);
        Predicate<Flight> same = flight ->
            flight.outcome() == Outcome.LANDED && flight.landedOn().level() == current.level();
        Input ready = find(
            state,
            flight -> same.test(flight) && find(standingAt(state, flight.end()), Goal.NEXT) != null
        );
        if (ready != null) {
            return ready;
        }
        double target = next.left() + next.width() / 2;
        double distance = Math.abs(state.player().x() - target);
        return find(
            state,
            flight -> same.test(flight) && Math.abs(flight.end().x() - target) < distance - 0.5
        );
    }

    // 같은 화면에서 캐릭터 위치만 spot으로 옮긴 상태입니다.
    private static JumpTowerState standingAt(JumpTowerState state, Point spot) {
        return new JumpTowerState(
            state.world(),
            spot,
            state.platforms(),
            state.height(),
            state.climbers(),
            state.currentPlayerId(),
            state.jumpCount(),
            state.lastJump(),
            state.spikesActive(),
            state.finished(),
            state.winnerPlayerId(),
            state.endReason()
        );
    }

    static Input find(JumpTowerState state, Predicate<Flight> wanted) {
        Input best = null;
        int bestRun = 0;
        for (JumpDirection direction : JumpDirection.values()) {
            int runStart = -1;
            for (int i = 0; i <= 101; i++) {
                boolean ok = i <= 100 && wanted.test(fly(state, direction, i / 100.0));
                if (ok && runStart < 0) {
                    runStart = i;
                }
                if (!ok && runStart >= 0) {
                    int run = i - runStart;
                    if (run > bestRun) {
                        bestRun = run;
                        double middle = (runStart + i - 1) / 200.0;
                        best = new Input(direction, middle * JumpTowerPhysics.MAX_CHARGE_MILLIS);
                    }
                    runStart = -1;
                }
            }
        }
        return best;
    }

    // 지금 화면(두 발판)에서 power로 뛴 결과입니다. 서버의 점프와 같은 계산입니다.
    static Flight fly(JumpTowerState state, JumpDirection direction, double power) {
        Platform current = state.platforms().get(0);
        return JumpTowerSimulator.fly(
            state.player(),
            direction,
            power,
            state.platforms(),
            JumpTowerCourse.cameraBottom(current)
        );
    }
}
