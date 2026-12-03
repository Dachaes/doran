package com.example.backend.jumptower;

import static com.example.backend.jumptower.JumpTowerPhysics.*;
import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.jumptower.JumpTowerState.Platform;
import com.example.backend.jumptower.JumpTowerState.Point;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

// 발판 너비·가시 규칙과 다음 발판 생성(도달 가능성·안전 구역)을 여러 난수 시드로 반복 검사합니다.
class JumpTowerCourseTests {

    @Test
    // 첫 라운드까지 5배를 유지하고, 가시 단계 뒤 3라운드(높이 단계 6)마다 0.5배씩 줄며 2.5배 아래로는 줄지 않습니다.
    void platformWidthShrinksEverySixStagesAfterSpikesStartAndStopsAtTheMinimum() {
        for (int height = 0; height <= 7; height++) {
            assertEquals(5.0, JumpTowerCourse.widthAt(height), "높이 " + height);
        }
        assertEquals(4.5, JumpTowerCourse.widthAt(8));
        assertEquals(4.5, JumpTowerCourse.widthAt(13));
        assertEquals(4.0, JumpTowerCourse.widthAt(14));
        assertEquals(3.5, JumpTowerCourse.widthAt(20));
        assertEquals(3.0, JumpTowerCourse.widthAt(26));
        assertEquals(2.5, JumpTowerCourse.widthAt(32));
        for (int height = 32; height <= 200; height++) {
            assertEquals(MIN_PLATFORM_WIDTH, JumpTowerCourse.widthAt(height), "높이 " + height);
        }
        // 2, 8, 14, … 단계에서만 바뀝니다(2는 가시 단계 시작이며 5배 유지).
        for (int height = 1; height <= 40; height++) {
            boolean changed = JumpTowerCourse.widthAt(height) < JumpTowerCourse.widthAt(height - 1);
            assertEquals(
                height >= 8 && height <= 32 && (height - 2) % 6 == 0,
                changed,
                "높이 " + height
            );
        }
    }

    @Test
    // 높이 단계 2 미만에서 만드는 발판에는 가시가 없고, 그 뒤로는 약 SPIKE_CHANCE 확률로 나옵니다.
    void spikesNeverAppearBeforeStageTwoAndThenAppearAboutHalfTheTime() {
        Platform current = JumpTowerCourse.start();
        Point player = new Point(WORLD_WIDTH / 2, 0);
        for (long seed = 0; seed < 300; seed++) {
            for (int height = 0; height < SPIKE_START_STAGE; height++) {
                Platform next = JumpTowerCourse.next(
                    new SplittableRandom(seed),
                    current,
                    player,
                    height
                );
                assertNull(next.spikeSide(), "시드 " + seed);
                assertEquals(0, next.spikeWidth());
            }
        }
        int spiky = 0;
        int total = 400;
        for (long seed = 0; seed < total; seed++) {
            Platform next = JumpTowerCourse.next(new SplittableRandom(seed), current, player, 2);
            if (next.spikeSide() != null) {
                spiky++;
            }
        }
        assertTrue(spiky > total * 0.4 && spiky < total * 0.6, "가시 발판 " + spiky + "개");
    }

    @Test
    // 홀수 번째(1P가 올라갈) 발판은 왼쪽 절반, 짝수 번째(2P가 올라갈) 발판은 오른쪽 절반이 존입니다.
    void zonesSplitTheWorldInHalfByWhoClimbsNext() {
        assertEquals(WORLD_WIDTH / 2, ZONE_WIDTH);
        for (int level = 1; level <= 40; level++) {
            boolean firstPlayer = level % 2 == 1;
            assertEquals(firstPlayer ? 0 : ZONE_WIDTH, JumpTowerCourse.zoneLeft(level));
            assertEquals(firstPlayer ? ZONE_WIDTH : WORLD_WIDTH, JumpTowerCourse.zoneRight(level));
            assertEquals(
                firstPlayer ? JumpDirection.LEFT : JumpDirection.RIGHT,
                JumpTowerCourse.towardZone(level)
            );
        }
        // 시작 발판만 두 존에 걸쳐 가운데에 놓입니다.
        Platform start = JumpTowerCourse.start();
        assertEquals(ZONE_WIDTH, start.left() + start.width() / 2, 1e-9);
    }

    @Test
    // 시드마다 실제로 탑을 쌓듯 발판을 이어 만들고, 매번 다음 사람이 새 발판의 아무 안전한 곳에나 내려앉았다고 봅니다.
    // 새 발판은 규칙(너비·높이·가시 안전 구역·자기 존 안)을 지키고, 생성기와 따로 다시 계산해도 최대 힘의 85% 이하에서
    // ±0.04 힘(약 ±24ms) 폭으로 닿습니다. 대부분 지금 자리에서 바로 닿고, 드물게 같은 발판 위에서 위치를 옮긴 뒤 닿습니다.
    void climbingATowerKeepsEveryPlatformInItsZoneAndReachable() {
        int total = 0;
        int needingMove = 0;
        for (long seed = 0; seed < 40; seed++) {
            SplittableRandom random = new SplittableRandom(seed);
            Platform current = JumpTowerCourse.start();
            Point player = new Point(WORLD_WIDTH / 2, 0);
            for (int height = 0; height <= 40; height++) {
                Platform next = JumpTowerCourse.next(random, current, player, height);
                total++;

                String where = "시드 " + seed + ", 높이 " + height;
                assertEquals(height + 1, next.level(), where);
                assertEquals(JumpTowerCourse.widthAt(height), next.width(), where);
                double rise = next.top() - current.top();
                assertTrue(rise >= RISE_MIN - 1e-9 && rise <= RISE_MAX + 1e-9, where);
                // 1P·2P 존을 벗어나지 않습니다.
                assertTrue(next.left() >= JumpTowerCourse.zoneLeft(next.level()) - 1e-9, where);
                assertTrue(next.right() <= JumpTowerCourse.zoneRight(next.level()) + 1e-9, where);
                if (height < SPIKE_START_STAGE) {
                    assertNull(next.spikeSide(), where);
                }
                if (next.spikeSide() != null) {
                    assertTrue(List.of("LEFT", "RIGHT").contains(next.spikeSide()), where);
                    assertTrue(next.spikeWidth() >= SPIKE_MIN_WIDTH - 1e-9, where);
                    // 가시가 있어도 플레이어 너비의 1.5배 이상 안전하게 설 공간이 남습니다.
                    assertTrue(next.width() - next.spikeWidth() >= SAFE_MIN_WIDTH - 1e-9, where);
                }
                if (!reachableFrom(current, next, player)) {
                    needingMove++;
                    assertTrue(reachableAfterMoving(current, next, player), where);
                }
                player = standingSpot(random, next);
                current = next;
            }
        }
        // 위치를 옮겨야 하는 경우는 드문 예외여야 합니다.
        assertTrue(
            needingMove < total / 10,
            "위치 조정이 필요한 경우 " + needingMove + "/" + total
        );
    }

    @Test
    // 처음 시작 자리(시작 발판 가운데)에서는 어떤 시드든 위치 조정 없이 바로 닿습니다.
    void firstPlatformIsReachableDirectlyFromTheStart() {
        Platform start = JumpTowerCourse.start();
        Point player = new Point(start.left() + start.width() / 2, start.top());
        for (long seed = 0; seed < 200; seed++) {
            Platform next = JumpTowerCourse.next(new SplittableRandom(seed), start, player, 0);
            assertTrue(reachableFrom(start, next, player), "시드 " + seed);
        }
    }

    @Test
    // 한 단계 앞 확인: 존 바깥쪽 벽에 붙어 있고 가운데 쪽 끝이 가시인 발판에서는 반대 존으로 건널 수 없으므로
    // 이런 발판은 만들지 않습니다. 가운데 선 가까운 발판은 건널 수 있습니다.
    void platformsThatCannotBeCrossedAreRejected() {
        Platform walledIn = new Platform(31, 0, 90, 2.5, "RIGHT", 1);
        assertFalse(JumpTowerCourse.crossable(walledIn, 32));
        Platform nearMiddle = new Platform(31, ZONE_WIDTH - 3, 90, 2.5, null, 0);
        assertTrue(JumpTowerCourse.crossable(nearMiddle, 32));
    }

    @Test
    // 존 바깥쪽 끝에 선 사람에게도 다음 발판을 만듭니다. 바로 닿지 않으면 같은 발판 위에서 위치를 옮긴 뒤 닿습니다.
    void playersAtTheOuterEndStillGetAReachablePlatform() {
        Platform outer = new Platform(31, 0, 90, 5, null, 0);
        assertTrue(JumpTowerCourse.crossable(outer, 32));
        Point atWall = new Point(PLAYER_WIDTH / 2, outer.top());
        for (long seed = 0; seed < 20; seed++) {
            Platform next = JumpTowerCourse.next(new SplittableRandom(seed), outer, atWall, 32);
            assertTrue(next.left() >= ZONE_WIDTH - 1e-9, "시드 " + seed);
            assertTrue(reachableAfterMoving(outer, next, atWall), "시드 " + seed);
        }
    }

    @Test
    // 위치를 옮겨 건너는 가장 쉬운 배치(crossing)로 만든 발판은 다시 반대 존으로 건널 수 있습니다.
    // 모든 높이 단계(너비·가시 조합)와 두 존에서 확인하므로, 이 배치를 써도 탑이 끊기지 않습니다.
    void crossingPlatformsCanAlwaysBeCrossedAgain() {
        // 높이 단계 height-1에서 만드는 건너기 발판은 height번째 발판이며, 존과 너비·가시는 높이로 정해집니다.
        // 위치는 간격 후보(CROSSING_GAPS)로만 달라지므로 모든 간격을 직접 만들어 확인합니다.
        for (int height = 1; height <= 40; height++) {
            double width = JumpTowerCourse.widthAt(height - 1);
            JumpDirection toward = JumpTowerCourse.towardZone(height);
            for (double gap : JumpTowerCourse.CROSSING_GAPS) {
                double left =
                    toward == JumpDirection.LEFT ? ZONE_WIDTH - gap - width : ZONE_WIDTH + gap;
                for (boolean spiky : List.of(false, JumpTowerCourse.spikesAt(height - 1))) {
                    Platform crossing = new Platform(
                        height,
                        left,
                        3.0 * height,
                        width,
                        spiky ? toward.name() : null,
                        spiky ? SPIKE_MIN_WIDTH : 0
                    );
                    String where = "높이 " + height + ", 간격 " + gap + ", 가시 " + spiky;
                    assertTrue(JumpTowerCourse.crossable(crossing, height), where);
                }
            }
        }
    }

    @Test
    // 같은 난수 시드면 같은 발판이 나와 판을 재현할 수 있습니다.
    void sameSeedMakesTheSamePlatform() {
        Platform start = JumpTowerCourse.start();
        Point player = new Point(7, 0);
        for (long seed = 0; seed < 20; seed++) {
            assertEquals(
                JumpTowerCourse.next(new SplittableRandom(seed), start, player, 3),
                JumpTowerCourse.next(new SplittableRandom(seed), start, player, 3)
            );
        }
    }

    // 생성기와 따로, 두 방향의 0~PLANNED_MAX_POWER 모든 힘을 검사해 여유 있게 닿는 구간이 있는지 확인합니다.
    private static boolean reachableFrom(Platform current, Platform next, Point player) {
        for (JumpDirection direction : JumpDirection.values()) {
            if (
                JumpTowerCourse.hasLandingWindow(
                    current,
                    next,
                    player,
                    direction,
                    0,
                    PLANNED_MAX_POWER
                )
            ) {
                return true;
            }
        }
        return false;
    }

    // 바로 닿지 않을 때: 짧은 위치 조정 점프 한 번 뒤, 또는 같은 발판의 다른 안전한 자리(여러 번 옮겨 감)에서 닿는지 확인합니다.
    private static boolean reachableAfterMoving(Platform current, Platform next, Point player) {
        boolean viaHop = JumpTowerCourse.hopStarts(current, player)
            .stream()
            .anyMatch(spot -> reachableFrom(current, next, spot.at()));
        if (viaHop) {
            return true;
        }
        return JumpTowerCourse.standingSpots(current, JumpDirection.LEFT)
            .stream()
            .anyMatch(spot -> reachableFrom(current, next, spot));
    }

    // 발판 위에서 가시에 닿지 않고 설 수 있는 아무 자리입니다. 발판 끝에 몸이 일부 걸친 자리도 포함합니다.
    private static Point standingSpot(SplittableRandom random, Platform platform) {
        while (true) {
            double x = platform.left() - 0.49 + random.nextDouble() * (platform.width() + 0.98);
            boolean insideWalls = x >= PLAYER_WIDTH / 2 && x <= WORLD_WIDTH - PLAYER_WIDTH / 2;
            if (
                insideWalls &&
                !JumpTowerSimulator.touchesSpike(x, platform.top(), List.of(platform))
            ) {
                return new Point(x, platform.top());
            }
        }
    }
}
