package com.example.backend.jumptower;

import static com.example.backend.jumptower.JumpTowerPhysics.APEX_CLEARANCE;
import static com.example.backend.jumptower.JumpTowerPhysics.CAMERA_BELOW;
import static com.example.backend.jumptower.JumpTowerPhysics.GENERATION_ATTEMPTS;
import static com.example.backend.jumptower.JumpTowerPhysics.GRAVITY;
import static com.example.backend.jumptower.JumpTowerPhysics.HOP_ATTEMPTS;
import static com.example.backend.jumptower.JumpTowerPhysics.HOP_MAX_POWER;
import static com.example.backend.jumptower.JumpTowerPhysics.HOP_POWER_STEP;
import static com.example.backend.jumptower.JumpTowerPhysics.LANDING_EDGE_MARGIN;
import static com.example.backend.jumptower.JumpTowerPhysics.MAX_PLATFORM_WIDTH;
import static com.example.backend.jumptower.JumpTowerPhysics.MAX_SPEED_Y;
import static com.example.backend.jumptower.JumpTowerPhysics.MIN_PLATFORM_WIDTH;
import static com.example.backend.jumptower.JumpTowerPhysics.MIN_SPEED_Y;
import static com.example.backend.jumptower.JumpTowerPhysics.PLANNED_MAX_POWER;
import static com.example.backend.jumptower.JumpTowerPhysics.PLAYER_WIDTH;
import static com.example.backend.jumptower.JumpTowerPhysics.POWER_SCAN_STEP;
import static com.example.backend.jumptower.JumpTowerPhysics.POWER_TOLERANCE;
import static com.example.backend.jumptower.JumpTowerPhysics.RISE_MAX;
import static com.example.backend.jumptower.JumpTowerPhysics.RISE_MIN;
import static com.example.backend.jumptower.JumpTowerPhysics.SAFE_MIN_WIDTH;
import static com.example.backend.jumptower.JumpTowerPhysics.SHRINK_EVERY_STAGES;
import static com.example.backend.jumptower.JumpTowerPhysics.SHRINK_START_STAGE;
import static com.example.backend.jumptower.JumpTowerPhysics.SHRINK_STEP;
import static com.example.backend.jumptower.JumpTowerPhysics.SPIKE_CHANCE;
import static com.example.backend.jumptower.JumpTowerPhysics.SPIKE_MAX_WIDTH;
import static com.example.backend.jumptower.JumpTowerPhysics.SPIKE_MIN_WIDTH;
import static com.example.backend.jumptower.JumpTowerPhysics.SPIKE_START_STAGE;
import static com.example.backend.jumptower.JumpTowerPhysics.WORLD_WIDTH;
import static com.example.backend.jumptower.JumpTowerPhysics.ZONE_WIDTH;

import com.example.backend.jumptower.JumpTowerSimulator.Flight;
import com.example.backend.jumptower.JumpTowerSimulator.Outcome;
import com.example.backend.jumptower.JumpTowerState.Platform;
import com.example.backend.jumptower.JumpTowerState.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * 발판 규칙(너비·가시)과 다음 발판 생성을 담당하는 순수 계산입니다.
 *
 * <p>다음 발판은 "닿을 것 같은 위치"가 아니라 "실제로 뛰어서 닿는지 시뮬레이션으로 확인한 위치"에만 만듭니다.
 * <ol>
 *   <li>높이 차이·힘·방향을 고르고, 그 힘으로 실제로 뛰었을 때 그 높이를 내려오며 지나는 가로 위치(착지 예정 지점)를
 *       시뮬레이션으로 구합니다. 벽에 튕겨 돌아오는 궤적도 그대로 반영됩니다.</li>
 *   <li>착지 예정 지점이 발판의 안전 구역(가시를 뺀 곳) 안쪽에 오도록 발판을 놓습니다.</li>
 *   <li>그 힘 주변을 POWER_SCAN_STEP 간격으로 실제로 뛰어 보고, 가시에 닿지 않고 새 발판 윗면에 안착하는 힘이
 *       2 × POWER_TOLERANCE 폭(누른 시간 약 48ms) 이상 끊김 없이 이어질 때만 채택합니다(여유 마진).
 *       벽·발판 옆면·아랫면 충돌도 실제 점프와 같은 계산으로 포함됩니다.</li>
 * </ol>
 *
 * <p>1P·2P 존: 화면을 반으로 나눠 왼쪽 절반은 1P 존, 오른쪽 절반은 2P 존입니다. 1P가 올라갈 발판(홀수 번째)은
 * 1P 존, 2P가 올라갈 발판(짝수 번째)은 2P 존을 벗어나지 않게 만듭니다. 그래서 매 점프가 가운데 선을 넘는
 * 지그재그가 되고, 두 사람은 서로 좌우를 뒤집은 것과 같은 조건에서 뜁니다.
 *
 * <p>한 단계 앞 확인: 존 바깥쪽 벽 근처의 발판에 서면 반대 존까지 바로 건너기 어렵습니다. 그래서 새 발판을 채택하기 전에
 * "그 발판 위 어딘가에서 반대 존으로 건너갈 수 있는지"(crossable)를 같은 시뮬레이터로 확인합니다.
 *
 * <p>찾는 순서
 * <ol>
 *   <li>지금 선 자리에서 바로 닿는 배치를 무작위로 찾고, 없으면 정해진 후보를 차례로 검사합니다.</li>
 *   <li>가시 바로 옆처럼 바로 벗어날 수 없는 자리라면, 짧은 위치 조정 점프 한 번으로 옮길 수 있는 자리에서
 *       닿는 배치를 같은 방법으로 찾습니다.</li>
 *   <li>그래도 없으면(존 바깥쪽 끝에 선 경우 등) 지금 발판의 다른 자리에서 건너는 가장 쉬운 배치(crossing)를 씁니다.
 *       플레이어는 같은 발판 위 짧은 점프(차례 유지)로 그 자리까지 옮겨 갈 수 있습니다.
 *       직전 발판을 만들 때 한 단계 앞 확인을 했으므로 이 배치는 항상 있습니다.</li>
 * </ol>
 */
final class JumpTowerCourse {

    private static final double EPSILON = 1e-9;
    // 정해진 후보를 고를 때 높이 차이·힘·착지 위치를 나누는 칸 수입니다.
    private static final int GRID_STEPS = 8;
    // 가장 쉬운 건너기 배치(crossing)에서 새 발판을 가운데 선으로부터 띄우는 간격 후보입니다(가까운 것부터).
    // 0.5 이상 띄우므로, 플레이어가 지금 발판 끝에 몸을 걸치고 위치를 옮겨도 새 발판에 부딪히지 않습니다.
    static final double[] CROSSING_GAPS = { 0.5, 1.0, 2.0, 3.0 };
    // 건너기 출발 자리를 지금 발판 위에서 고르는 간격입니다.
    private static final double SPOT_STEP = 0.25;

    private JumpTowerCourse() {}

    // 첫 판의 시작 발판입니다. 가장 넓은 너비로 화면 가운데에 놓고 가시는 두지 않습니다.
    static Platform start() {
        return new Platform(
            0,
            (WORLD_WIDTH - MAX_PLATFORM_WIDTH) / 2,
            0,
            MAX_PLATFORM_WIDTH,
            null,
            0
        );
    }

    // 카메라 아래 경계입니다. 지금 서 있는 발판을 기준으로 정하며, 이보다 아래로 떨어지면 추락입니다.
    static double cameraBottom(Platform current) {
        return current.top() - CAMERA_BELOW;
    }

    // 높이 단계가 height일 때 새로 만드는 발판의 너비입니다.
    // 예: 단계 0~7은 5배, 8~13은 4.5배, 14~19는 4배 … 32 이상은 2.5배에서 더 줄지 않습니다.
    static double widthAt(int height) {
        int shrinks = Math.max(0, height - SHRINK_START_STAGE) / SHRINK_EVERY_STAGES;
        return Math.max(MIN_PLATFORM_WIDTH, MAX_PLATFORM_WIDTH - shrinks * SHRINK_STEP);
    }

    // 높이 단계가 height일 때 새로 만드는 발판에 가시가 나올 수 있는지입니다(가시 단계).
    static boolean spikesAt(int height) {
        return height >= SPIKE_START_STAGE;
    }

    // level번째 발판이 놓일 존의 왼쪽·오른쪽 끝입니다. 높이 단계 h에서는 [1P, 2P] 중 h % 2번째가 뛰므로
    // 홀수 번째 발판은 1P가, 짝수 번째 발판은 2P가 올라갈 발판입니다. 1P 존은 왼쪽, 2P 존은 오른쪽 절반입니다.
    static double zoneLeft(int level) {
        return level % 2 == 1 ? 0 : ZONE_WIDTH;
    }

    static double zoneRight(int level) {
        return level % 2 == 1 ? ZONE_WIDTH : WORLD_WIDTH;
    }

    // level번째 발판의 존으로 가려면 뛰어야 하는 방향입니다. 1P 존(왼쪽)이면 LEFT입니다.
    static JumpDirection towardZone(int level) {
        return level % 2 == 1 ? JumpDirection.LEFT : JumpDirection.RIGHT;
    }

    /**
     * 지금 발판(current)에 선 플레이어(player)가 닿을 수 있는 다음 발판을 만듭니다.
     * height는 방금 안착을 반영한 높이 단계이며, 너비와 가시 여부를 정합니다.
     * 같은 난수 상태와 같은 입력이면 항상 같은 발판이 나옵니다.
     */
    static Platform next(RandomGenerator random, Platform current, Point player, int height) {
        double width = widthAt(height);
        // 가시 여부는 배치 시도와 따로 한 번만 뽑습니다. 그래야 등장 확률이 정확히 SPIKE_CHANCE가 됩니다.
        boolean spiky = spikesAt(height) && random.nextDouble() < SPIKE_CHANCE;
        Start here = new Start(player, null);
        Platform found = searchRandom(
            random,
            current,
            here,
            width,
            spiky,
            height,
            GENERATION_ATTEMPTS
        );
        if (found == null) {
            found = searchGrid(current, here, width, spiky, height);
        }
        if (found != null) {
            return found;
        }
        // 바로 벗어날 수 없는 자리입니다. 짧은 위치 조정 점프 한 번 뒤의 자리에서 찾습니다(가까운 자리부터).
        List<Start> hops = hopStarts(current, player);
        for (Start hop : hops) {
            found = searchRandom(random, current, hop, width, spiky, height, HOP_ATTEMPTS);
            if (found != null) {
                return found;
            }
        }
        for (Start hop : hops) {
            found = searchGrid(current, hop, width, spiky, height);
            if (found != null) {
                return found;
            }
        }
        // 존 바깥쪽 끝처럼 멀리 선 경우입니다. 지금 발판의 다른 자리에서 건너는 가장 쉬운 배치를 씁니다.
        found = crossing(current, height, spiky);
        if (found != null) {
            return found;
        }
        // 직전 발판을 만들 때 crossable로 확인했으므로 생성기가 만든 발판에서는 일어나지 않습니다
        // (JumpTowerCourseTests가 여러 시드로 탑을 쌓아 확인).
        throw new IllegalStateException("닿을 수 있는 다음 발판을 만들지 못했습니다.");
    }

    /**
     * 존 바깥쪽 끝에 선 경우에 쓰는 가장 쉬운 다음 발판입니다. 없으면 null입니다.
     * 다음 발판의 존에서 가운데 선 가까이(CROSSING_GAPS만큼 띄워) 가장 낮은 높이(RISE_MIN)에 놓고, 가시는 먼 쪽 끝에 둡니다.
     * 지금 발판의 안전한 자리를 가운데 선 쪽부터 차례로 출발점으로 삼아, 여유 마진을 두고 닿는 첫 배치를 고릅니다.
     * 같은 입력이면 항상 같은 결과입니다. 이렇게 만든 발판은 다시 반대 존으로 건널 수 있습니다(JumpTowerCourseTests가
     * 모든 너비·가시·간격 조합으로 확인).
     */
    static Platform crossing(Platform current, int height, boolean spiky) {
        int level = current.level() + 1;
        double width = widthAt(height);
        JumpDirection toward = towardZone(level);
        double spikeWidth = spiky ? SPIKE_MIN_WIDTH : 0;
        for (Point spot : standingSpots(current, toward)) {
            for (double gap : CROSSING_GAPS) {
                double left =
                    toward == JumpDirection.LEFT ? ZONE_WIDTH - gap - width : ZONE_WIDTH + gap;
                if (left < zoneLeft(level) - EPSILON || left + width > zoneRight(level) + EPSILON) {
                    continue;
                }
                Platform candidate = new Platform(
                    level,
                    left,
                    current.top() + RISE_MIN,
                    width,
                    spiky ? toward.name() : null,
                    spikeWidth
                );
                if (hasLandingWindow(current, candidate, spot, toward, 0, PLANNED_MAX_POWER)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    /**
     * 한 단계 앞 확인입니다. platform(높이 단계 height-1에 만든 발판)에 선 사람이, 높이 단계 height가 되어
     * 반대 존에 생길 발판으로 건너갈 수 있는지 확인합니다. 가시가 나올 수 있는 단계면 가시가 있는 경우로 확인합니다.
     * 가시가 있는 배치에 닿는 점프는 같은 자리의 가시 없는 발판에도 그대로 닿으므로 이쪽이 더 엄격합니다.
     */
    static boolean crossable(Platform platform, int height) {
        return crossing(platform, height, spikesAt(height)) != null;
    }

    // 발판 위에서 몸 전체가 발판 위에 있고 가시에 닿지 않는 자리들입니다. toward 쪽 끝 자리부터 SPOT_STEP 간격으로 담습니다.
    static List<Point> standingSpots(Platform platform, JumpDirection toward) {
        double half = PLAYER_WIDTH / 2;
        double low =
            platform.left() +
            ("LEFT".equals(platform.spikeSide()) ? platform.spikeWidth() : 0) +
            half;
        double high =
            platform.right() -
            ("RIGHT".equals(platform.spikeSide()) ? platform.spikeWidth() : 0) -
            half;
        List<Point> spots = new ArrayList<>();
        int count = (int) Math.floor((high - low) / SPOT_STEP + EPSILON);
        for (int i = 0; i <= count; i++) {
            double x = toward == JumpDirection.LEFT ? low + i * SPOT_STEP : high - i * SPOT_STEP;
            spots.add(new Point(x, platform.top()));
        }
        return spots;
    }

    // 무작위 배치를 attempts번 시도합니다. 통과한 발판이 없으면 null입니다.
    private static Platform searchRandom(
        RandomGenerator random,
        Platform current,
        Start start,
        double width,
        boolean spiky,
        int height,
        int attempts
    ) {
        for (int attempt = 0; attempt < attempts; attempt++) {
            String side = null;
            double spikeWidth = 0;
            if (spiky) {
                side = random.nextBoolean() ? "LEFT" : "RIGHT";
                spikeWidth = between(
                    random,
                    SPIKE_MIN_WIDTH,
                    Math.min(SPIKE_MAX_WIDTH, width - SAFE_MIN_WIDTH)
                );
            }
            double rise = between(random, RISE_MIN, RISE_MAX);
            Plan plan = new Plan(
                random.nextBoolean() ? JumpDirection.RIGHT : JumpDirection.LEFT,
                rise,
                between(random, lowestPlannedPower(rise), highestPlannedPower()),
                side,
                spikeWidth,
                random.nextDouble()
            );
            Platform candidate = tryPlan(plan, current, start, width, height);
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    // 정해진 후보를 다음 발판의 존 쪽 방향부터 차례로 검사합니다. 같은 입력이면 항상 같은 결과가 나옵니다.
    private static Platform searchGrid(
        Platform current,
        Start start,
        double width,
        boolean spiky,
        int height
    ) {
        JumpDirection toward = towardZone(current.level() + 1);
        JumpDirection other =
            toward == JumpDirection.RIGHT ? JumpDirection.LEFT : JumpDirection.RIGHT;
        double spikeWidth = spiky ? SPIKE_MIN_WIDTH : 0;
        // List.of는 null을 담지 못하므로, 가시가 없는 경우는 null 하나만 담은 목록을 따로 만듭니다.
        List<String> sides = spiky ? List.of("RIGHT", "LEFT") : Collections.singletonList(null);
        for (JumpDirection direction : List.of(toward, other)) {
            for (String side : sides) {
                for (int r = 0; r <= GRID_STEPS; r++) {
                    double rise = RISE_MIN + ((RISE_MAX - RISE_MIN) * r) / GRID_STEPS;
                    double low = lowestPlannedPower(rise);
                    for (int p = 0; p <= GRID_STEPS; p++) {
                        double power = low + ((highestPlannedPower() - low) * p) / GRID_STEPS;
                        for (int o = 0; o <= GRID_STEPS; o++) {
                            Plan plan = new Plan(
                                direction,
                                rise,
                                power,
                                side,
                                spikeWidth,
                                (double) o / GRID_STEPS
                            );
                            Platform candidate = tryPlan(plan, current, start, width, height);
                            if (candidate != null) {
                                return candidate;
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * 한 가지 배치 계획(plan)으로 발판을 놓아 보고, 실제로 닿는지 확인되면 그 발판을, 아니면 null을 돌려줍니다.
     * plan.offset은 0~1이며 착지 예정 지점을 안전 구역의 어디쯤에 둘지 정합니다(0이면 안쪽 왼쪽 끝).
     */
    private static Platform tryPlan(
        Plan plan,
        Platform current,
        Start start,
        double width,
        int height
    ) {
        if (plan.power() > highestPlannedPower() + EPSILON) {
            return null;
        }
        double landingX = plannedLandingX(
            current,
            start.at(),
            plan.direction(),
            plan.power(),
            current.top() + plan.rise()
        );
        if (Double.isNaN(landingX)) {
            return null;
        }
        double[] range = landingRange(width, plan.spikeSide(), plan.spikeWidth());
        double offset = range[0] + (range[1] - range[0]) * plan.offset();
        // 발판이 자기 존(1P 존·2P 존)을 벗어나면 존 안쪽으로 밀어 넣습니다. 밀어도 착지 예정 지점이 안전 구역 안에 남아야 합니다.
        int level = current.level() + 1;
        double left = Math.clamp(landingX - offset, zoneLeft(level), zoneRight(level) - width);
        double shifted = landingX - left;
        if (shifted < range[0] - EPSILON || shifted > range[1] + EPSILON) {
            return null;
        }
        Platform candidate = new Platform(
            level,
            left,
            current.top() + plan.rise(),
            width,
            plan.spikeSide(),
            plan.spikeWidth()
        );
        // 위치 조정 점프가 필요한 경우, 새 발판이 생긴 뒤에도 그 점프가 같은 자리에 내려앉아야 합니다.
        if (start.hop() != null && !hopStillLands(current, candidate, start)) {
            return null;
        }
        if (!reachable(current, candidate, start.at(), plan.direction(), plan.power())) {
            return null;
        }
        // 한 단계 앞 확인: 이 발판에서 다음 차례 사람이 반대 존으로 건너갈 수 있어야 합니다.
        return crossable(candidate, height + 1) ? candidate : null;
    }

    /**
     * 여유 마진을 포함한 도달 가능 검사입니다. 계획한 힘(power) 앞뒤 3 × POWER_TOLERANCE 범위에서
     * 다음 발판에 안전하게 안착하는 힘이 2 × POWER_TOLERANCE 폭 이상 이어지는지 확인합니다.
     */
    static boolean reachable(
        Platform current,
        Platform next,
        Point player,
        JumpDirection direction,
        double power
    ) {
        return hasLandingWindow(
            current,
            next,
            player,
            direction,
            power - 3 * POWER_TOLERANCE,
            power + 3 * POWER_TOLERANCE
        );
    }

    /**
     * from~to 힘(0~PLANNED_MAX_POWER로 자름)을 POWER_SCAN_STEP의 배수마다 실제로 뛰어 보고, 가시에 닿지 않고
     * next 윗면에 안착하는 힘이 2 × POWER_TOLERANCE 폭 이상 끊김 없이 이어지는 구간이 있는지 확인합니다.
     * 검사하는 힘을 항상 같은 배수(0.00, 0.01, …)로 맞추므로, 좁은 범위에서 찾은 구간은 넓은 범위에서도 찾습니다.
     * PLANNED_MAX_POWER를 넘는 힘은 쓰지 않으므로 "최대 힘으로 딱 한 번만 닿는" 배치는 통과하지 못합니다.
     * 테스트는 이 검사를 0~PLANNED_MAX_POWER 전체에 적용해 생성된 발판을 독립적으로 다시 확인합니다.
     */
    static boolean hasLandingWindow(
        Platform current,
        Platform next,
        Point player,
        JumpDirection direction,
        double from,
        double to
    ) {
        List<Platform> platforms = List.of(current, next);
        // 예: 허용 오차 0.04, 간격 0.01이면 0.08 폭을 덮는 연속 9개의 힘이 모두 성공해야 합니다.
        int needed = (int) Math.round((2 * POWER_TOLERANCE) / POWER_SCAN_STEP) + 1;
        int first = (int) Math.ceil(Math.max(0, from) / POWER_SCAN_STEP - EPSILON);
        int last = (int) Math.floor(Math.min(PLANNED_MAX_POWER, to) / POWER_SCAN_STEP + EPSILON);
        int run = 0;
        for (int i = first; i <= last; i++) {
            Flight flight = JumpTowerSimulator.fly(
                player,
                direction,
                i * POWER_SCAN_STEP,
                platforms,
                cameraBottom(current)
            );
            boolean landed =
                flight.outcome() == Outcome.LANDED && flight.landedOn().level() == next.level();
            run = landed ? run + 1 : 0;
            if (run >= needed) {
                return true;
            }
        }
        return false;
    }

    // 지금 자리에서 짧은 점프 한 번으로 같은 발판에 안전하게 다시 설 수 있는 자리들입니다. 약한 점프(가까운 자리)부터 담습니다.
    static List<Start> hopStarts(Platform current, Point player) {
        List<Start> starts = new ArrayList<>();
        int steps = (int) Math.round(HOP_MAX_POWER / HOP_POWER_STEP);
        for (int i = 0; i <= steps; i++) {
            for (JumpDirection direction : JumpDirection.values()) {
                double power = i * HOP_POWER_STEP;
                Flight flight = JumpTowerSimulator.fly(
                    player,
                    direction,
                    power,
                    List.of(current),
                    cameraBottom(current)
                );
                if (flight.outcome() == Outcome.LANDED) {
                    starts.add(new Start(flight.end(), new Hop(direction, power, player)));
                }
            }
        }
        return starts;
    }

    // 새 발판(candidate)이 생긴 화면에서도 위치 조정 점프가 같은 자리에 내려앉는지 확인합니다.
    // 새 발판 아랫면에 머리를 부딪히는 등 궤적이 바뀌면 그 자리에서 출발하는 계획은 쓸 수 없습니다.
    private static boolean hopStillLands(Platform current, Platform candidate, Start start) {
        Hop hop = start.hop();
        Flight flight = JumpTowerSimulator.fly(
            hop.from(),
            hop.direction(),
            hop.power(),
            List.of(current, candidate),
            cameraBottom(current)
        );
        return (
            flight.outcome() == Outcome.LANDED &&
            flight.landedOn().level() == current.level() &&
            Math.abs(flight.end().x() - start.at().x()) < EPSILON
        );
    }

    // 지금 발판에서 power로 뛰었을 때, 높이 targetTop을 "내려오면서" 지나는 순간의 플레이어 중심 x입니다.
    // 다음 발판이 없는 화면(지금 발판과 벽만)에서 실제 점프를 계산하므로 벽 반사까지 반영됩니다.
    // 그 높이까지 오르지 못하거나, 내려오기 전에 다른 결과(가시·추락·지금 발판 착지)로 끝나면 NaN입니다.
    // 궤적 점(1/60초 간격) 사이를 직선으로 이어 찾으므로 약간의 오차가 있지만, 채택 여부는 실제 점프 검사가 정합니다.
    static double plannedLandingX(
        Platform current,
        Point player,
        JumpDirection direction,
        double power,
        double targetTop
    ) {
        List<Point> frames = JumpTowerSimulator.fly(
            player,
            direction,
            power,
            List.of(current),
            cameraBottom(current)
        ).frames();
        for (int i = 1; i < frames.size(); i++) {
            Point before = frames.get(i - 1);
            Point after = frames.get(i);
            if (before.y() >= targetTop && after.y() < targetTop) {
                double ratio = (before.y() - targetTop) / (before.y() - after.y());
                return before.x() + (after.x() - before.x()) * ratio;
            }
        }
        return Double.NaN;
    }

    // 착지 예정 지점(플레이어 중심 x)을 둘 범위입니다. 발판 왼쪽 끝을 0으로 잽니다.
    // 몸 중심이 발판 위에 있고, 몸이 가시에서 떨어져 있으며, 양 끝에서 LANDING_EDGE_MARGIN만큼 안쪽인 곳입니다.
    // 범위가 너무 좁으면 가운데 한 점이 됩니다.
    static double[] landingRange(double width, String spikeSide, double spikeWidth) {
        double half = PLAYER_WIDTH / 2;
        double low = "LEFT".equals(spikeSide) ? spikeWidth + half : 0;
        double high = "RIGHT".equals(spikeSide) ? width - spikeWidth - half : width;
        low += LANDING_EDGE_MARGIN;
        high -= LANDING_EDGE_MARGIN;
        if (low > high) {
            double middle = (low + high) / 2;
            return new double[] { middle, middle };
        }
        return new double[] { low, high };
    }

    // 최고점이 rise + APEX_CLEARANCE 이상이 되는 가장 작은 힘입니다. 최고점 h = vy²/2g 에서 vy를 거꾸로 구합니다.
    private static double lowestPlannedPower(double rise) {
        double speed = Math.sqrt(2 * GRAVITY * (rise + APEX_CLEARANCE));
        double power = (speed - MIN_SPEED_Y) / (MAX_SPEED_Y - MIN_SPEED_Y);
        return Math.max(0, power);
    }

    // 계획의 중심으로 쓰는 가장 큰 힘입니다. 이보다 POWER_TOLERANCE 큰 힘까지 검사 구간에 들어가므로 그만큼 빼 둡니다.
    private static double highestPlannedPower() {
        return PLANNED_MAX_POWER - POWER_TOLERANCE;
    }

    // min~max 사이의 균등한 난수입니다. 두 값이 같거나 뒤집혀 있으면 min을 돌려줍니다.
    private static double between(RandomGenerator random, double min, double max) {
        if (max <= min) {
            return min;
        }
        return min + random.nextDouble() * (max - min);
    }

    // 다음 발판 하나를 놓는 방법입니다. 무작위 시도와 정해진 후보 검사가 같은 형식을 씁니다.
    private record Plan(
        JumpDirection direction,
        double rise,
        double power,
        String spikeSide,
        double spikeWidth,
        double offset
    ) {}

    // 위치 조정 점프 한 번입니다. from에서 direction 쪽으로 power의 힘으로 뜁니다.
    record Hop(JumpDirection direction, double power, Point from) {}

    // 다음 점프를 출발하는 자리입니다. 지금 자리에서 바로 뛰면 hop이 null이고,
    // 위치 조정 점프 뒤에 뛰는 경우 hop이 그 점프입니다.
    record Start(Point at, Hop hop) {}
}
