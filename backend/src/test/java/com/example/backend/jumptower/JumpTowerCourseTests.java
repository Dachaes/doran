package com.example.backend.jumptower;

import static com.example.backend.jumptower.JumpTowerPhysics.*;
import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.jumptower.JumpTowerCourse.Start;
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
    // 시드를 바꿔 가며 여러 높이·위치에서 만들어도, 새 발판은 규칙(너비·높이·가시 안전 구역·벽 안)을 지키고
    // 생성기와 따로 다시 계산해도 최대 힘의 85% 이하에서 ±0.04 힘(약 ±24ms) 폭으로 안전하게 닿습니다.
    void generatedPlatformsAreReachableWithMarginAndKeepASafeArea() {
        int[] heights = { 0, 1, 2, 7, 8, 14, 20, 26, 32, 45 };
        int needingHop = 0;
        for (long seed = 0; seed < 120; seed++) {
            SplittableRandom random = new SplittableRandom(seed);
            for (int height : heights) {
                double width = JumpTowerCourse.widthAt(Math.max(0, height - 1));
                double left = random.nextDouble() * (WORLD_WIDTH - width);
                // 지금 발판에도 가시가 있을 수 있습니다(직전에 다음 발판이었을 때 생긴 가시).
                String side =
                    height >= 3 && random.nextBoolean()
                        ? random.nextBoolean()
                            ? "LEFT"
                            : "RIGHT"
                        : null;
                Platform current = new Platform(
                    height,
                    left,
                    height * 3.0,
                    width,
                    side,
                    side == null ? 0 : 1
                );
                Point player = standingSpot(random, current);

                Platform next = JumpTowerCourse.next(random, current, player, height);

                String where = "시드 " + seed + ", 높이 " + height;
                assertEquals(height + 1, next.level(), where);
                assertEquals(JumpTowerCourse.widthAt(height), next.width(), where);
                double rise = next.top() - current.top();
                assertTrue(rise >= RISE_MIN - 1e-9 && rise <= RISE_MAX + 1e-9, where);
                assertTrue(next.left() >= -1e-9 && next.right() <= WORLD_WIDTH + 1e-9, where);
                if (next.spikeSide() != null) {
                    assertTrue(List.of("LEFT", "RIGHT").contains(next.spikeSide()), where);
                    assertTrue(next.spikeWidth() >= SPIKE_MIN_WIDTH - 1e-9, where);
                    // 가시가 있어도 플레이어 너비의 1.5배 이상 안전하게 설 공간이 남습니다.
                    assertTrue(next.width() - next.spikeWidth() >= SAFE_MIN_WIDTH - 1e-9, where);
                }
                boolean direct = reachableFrom(current, next, player);
                if (!direct) {
                    // 가시 바로 옆처럼 바로 벗어날 수 없는 자리라면, 짧은 위치 조정 점프 한 번 뒤에는 닿아야 합니다.
                    needingHop++;
                    boolean viaHop = JumpTowerCourse.hopStarts(current, player)
                        .stream()
                        .map(Start::at)
                        .anyMatch(spot -> reachableFrom(current, next, spot));
                    assertTrue(viaHop, where);
                }
            }
        }
        // 대부분은 지금 자리에서 바로 닿습니다. 위치 조정이 필요한 경우는 드문 예외여야 합니다.
        assertTrue(
            needingHop < (120 * heights.length) / 20,
            "위치 조정이 필요한 경우 " + needingHop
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
    // 가시 바로 옆이면서 반대쪽 벽도 가까운 자리처럼, 바로 벗어날 수 없는 자리에서도 다음 발판을 만듭니다.
    void trappedSpotsStillGetAReachablePlatform() {
        // 왼쪽 벽까지 약 2칸, 오른쪽 바로 옆이 가시인 자리입니다. 최대 힘으로도 가시를 바로 넘을 수 없습니다.
        Platform current = new Platform(32, 1.59, 96, 2.5, "RIGHT", 1);
        Point player = new Point(current.spikeStart() - PLAYER_WIDTH / 2 - 0.01, current.top());
        for (long seed = 0; seed < 20; seed++) {
            Platform next = JumpTowerCourse.next(new SplittableRandom(seed), current, player, 32);
            boolean viaHop = JumpTowerCourse.hopStarts(current, player)
                .stream()
                .anyMatch(spot -> reachableFrom(current, next, spot.at()));
            assertTrue(reachableFrom(current, next, player) || viaHop, "시드 " + seed);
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
