package com.example.backend.jumptower;

import static com.example.backend.jumptower.JumpTowerPhysics.*;
import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.jumptower.JumpTowerInputs.Goal;
import com.example.backend.jumptower.JumpTowerInputs.Input;
import com.example.backend.jumptower.JumpTowerState.Jump;
import com.example.backend.jumptower.JumpTowerState.Platform;
import java.time.Instant;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

// 한 판의 규칙(차례·안착·높이 단계·패배·기권·재대결·재현)을 서버 없이 검사합니다.
class JumpTowerMatchTests {

    private static final String ONE = "one";
    private static final String TWO = "two";
    private Instant now = Instant.parse("2026-12-03T00:00:00Z");

    private JumpTowerMatch match(long seed) {
        return new JumpTowerMatch(List.of(ONE, TWO), seed);
    }

    // 원하는 결과가 나오는 입력으로 현재 차례의 참가자가 뜁니다. 직전 점프 재생이 끝난 뒤의 시각을 씁니다.
    private Jump jump(JumpTowerMatch match, Goal goal) {
        Input input = JumpTowerInputs.find(match.snapshot(), goal);
        assertNotNull(input, goal + " 입력이 있어야 합니다.");
        return jump(match, input);
    }

    private Jump jump(JumpTowerMatch match, Input input) {
        now = now.plusSeconds(10);
        match.jump(match.currentPlayerId(), input.direction(), input.chargeMillis(), now);
        return match.snapshot().lastJump();
    }

    // 다음 발판으로 올라갑니다. 지금 자리에서 바로 닿지 않으면(존 바깥쪽 끝 등) 같은 발판 위에서 위치를 옮긴 뒤 뜁니다.
    private Jump climb(JumpTowerMatch match) {
        for (int tries = 0; tries < 10; tries++) {
            if (JumpTowerInputs.find(match.snapshot(), Goal.NEXT) != null) {
                return jump(match, Goal.NEXT);
            }
            Input hop = JumpTowerInputs.reposition(match.snapshot());
            assertNotNull(hop, "위치를 옮길 입력이 있어야 합니다.");
            assertEquals("same", jump(match, hop).outcome());
        }
        return fail("다음 발판으로 올라갈 입력을 찾지 못했습니다.");
    }

    // 1P가 첫 발판에 오른 뒤, 2P 자리에서 떨어지는 점프가 있는 첫 시드의 판입니다.
    // 배치에 따라 다음 발판과 벽이 막아 떨어지는 점프가 없는 경우도 있습니다.
    private JumpTowerMatch fallableAfterFirstClimb() {
        for (long seed = 0; seed < 50; seed++) {
            JumpTowerMatch match = match(seed);
            climb(match);
            if (JumpTowerInputs.find(match.snapshot(), Goal.FALL) != null) {
                return match;
            }
        }
        return fail("떨어질 수 있는 배치가 있어야 합니다.");
    }

    @Test
    // 첫 상태: 1P 차례, 높이 0, 시작 발판 가운데에 캐릭터 하나, 다음 발판은 가시 없이 하나 있습니다.
    void startsWithFirstPlayerOnTheStartPlatform() {
        JumpTowerState state = match(1).snapshot();
        assertEquals(0, state.height());
        assertEquals(ONE, state.currentPlayerId());
        assertEquals(
            List.of(ONE, TWO),
            state
                .climbers()
                .stream()
                .map(c -> c.playerId())
                .toList()
        );
        assertTrue(
            state
                .climbers()
                .stream()
                .allMatch(c -> c.landings() == 0)
        );
        assertEquals(2, state.platforms().size());
        Platform start = state.platforms().get(0);
        assertEquals(0, start.level());
        assertEquals(MAX_PLATFORM_WIDTH, start.width());
        assertNull(start.spikeSide());
        assertEquals(WORLD_WIDTH / 2, state.player().x(), 1e-9);
        assertEquals(0, state.player().y());
        assertEquals(1, state.platforms().get(1).level());
        assertNull(state.platforms().get(1).spikeSide());
        assertNull(state.lastJump());
        assertFalse(state.finished());
        assertFalse(state.spikesActive());
        assertNull(state.winnerPlayerId());
        assertEquals(WORLD_WIDTH, state.world().width());
        assertEquals(MAX_CHARGE_MILLIS, state.world().maxChargeMillis());
    }

    @Test
    // 다음 발판에 안착하면 높이 단계 +1, 아래 발판 제거, 새 다음 발판 생성, 차례 넘김 순으로 바뀝니다.
    void landingOnTheNextPlatformRaisesHeightReplacesPlatformsAndPassesTheTurn() {
        JumpTowerMatch match = match(2);
        JumpTowerState before = match.snapshot();
        Jump jump = jump(match, Goal.NEXT);
        JumpTowerState after = match.snapshot();

        assertEquals("next", jump.outcome());
        assertEquals(ONE, jump.playerId());
        assertEquals(1, after.height());
        assertEquals(TWO, after.currentPlayerId());
        assertEquals(1, after.climbers().get(0).landings());
        assertEquals(0, after.climbers().get(1).landings());
        // 지난 다음 발판이 지금 발판이 되고, 그 위에 새 발판이 생깁니다. 시작 발판은 사라집니다.
        assertEquals(before.platforms().get(1), after.platforms().get(0));
        assertEquals(2, after.platforms().get(1).level());
        assertTrue(after.platforms().get(1).top() > after.platforms().get(0).top());
        assertEquals(after.platforms().get(0).top(), after.player().y(), 1e-9);
        // 화면은 점프를 시작할 때의 두 발판으로 궤적을 재생합니다.
        assertEquals(before.platforms(), jump.platforms());
        assertEquals(SETTLE_MILLIS, jump.settleMillis());
        assertFalse(jump.frames().isEmpty());
        assertEquals(before.player().x(), jump.frames().getFirst().x(), 1e-3);
        assertEquals(after.player().x(), jump.frames().getLast().x(), 1e-3);

        // 2P도 올라가면 두 사람이 한 번씩 성공해 높이 2(1라운드)가 됩니다.
        Jump second = climb(match);
        assertEquals(TWO, second.playerId());
        JumpTowerState round = match.snapshot();
        assertEquals(2, round.height());
        assertEquals(ONE, round.currentPlayerId());
        assertEquals(1, round.climbers().get(1).landings());
    }

    @Test
    // 같은 발판에 다시 내려앉는 짧은 점프는 위치만 바꾸고 차례와 높이는 그대로 둡니다.
    void landingBackOnTheSamePlatformKeepsTheTurn() {
        JumpTowerMatch match = match(3);
        JumpTowerState before = match.snapshot();
        Jump jump = jump(match, Goal.SAME);
        JumpTowerState after = match.snapshot();
        assertEquals("same", jump.outcome());
        assertEquals(0, jump.settleMillis());
        assertEquals(0, after.height());
        assertEquals(ONE, after.currentPlayerId());
        assertEquals(0, after.climbers().get(0).landings());
        assertEquals(before.platforms(), after.platforms());
        assertNotEquals(before.player().x(), after.player().x());
        assertFalse(after.finished());
        // 같은 사람이 다시 뛸 수 있습니다.
        assertEquals("same", jump(match, Goal.SAME).outcome());
        assertEquals(ONE, match.snapshot().currentPlayerId());
    }

    @Test
    // 자기 차례에 발판에 서지 못하고 떨어지면 그 사람이 지고 상대가 이깁니다.
    void fallingLosesForTheJumper() {
        JumpTowerMatch match = fallableAfterFirstClimb();
        Jump jump = jump(match, Goal.FALL);
        JumpTowerState state = match.snapshot();
        assertEquals("fall", jump.outcome());
        assertEquals(TWO, jump.playerId());
        assertTrue(state.finished());
        assertEquals("fall", state.endReason());
        assertEquals(ONE, state.winnerPlayerId());
        assertNull(state.currentPlayerId());
        assertTrue(
            state.player().y() + PLAYER_HEIGHT < state.platforms().get(0).top() - CAMERA_BELOW
        );
        assertThrows(IllegalStateException.class, () ->
            match.jump(ONE, JumpDirection.LEFT, 100, now.plusSeconds(100))
        );
    }

    @Test
    // 가시에 닿으면 그 사람이 집니다. 이미 지나온(지금 선) 발판의 가시도 똑같이 패배입니다.
    void touchingASpikeLosesEvenOnTheCurrentPlatform() {
        Platform current = new Platform(5, 3, 15, 5, null, 0);
        // 다음 발판은 지금 발판 오른쪽 위에 있고 왼쪽 1.5칸이 가시입니다(8.5~10).
        Platform spiky = new Platform(6, 8.5, 17.5, 4, "LEFT", 1.5);
        JumpTowerMatch onNext = new JumpTowerMatch(List.of(ONE, TWO), 5, current, spiky);
        Jump jump = jump(onNext, Goal.SPIKE);
        assertEquals("spike", jump.outcome());
        assertEquals("spike", onNext.snapshot().endReason());
        assertEquals(TWO, onNext.snapshot().winnerPlayerId());

        // 지금 서 있는 발판 오른쪽 끝의 가시로 걸어 들어가도(짧은 점프) 패배입니다.
        Platform standing = new Platform(5, 3, 15, 5, "RIGHT", 1.5);
        Platform far = new Platform(6, 9, 19, 4, null, 0);
        JumpTowerMatch onCurrent = new JumpTowerMatch(List.of(ONE, TWO), 6, standing, far);
        JumpTowerState state = onCurrent.snapshot();
        // 가운데(5.5)에서 오른쪽으로 아주 약하게 뛰면 1칸 옆의 가시(6.5~8)에 내려앉습니다.
        now = now.plusSeconds(10);
        onCurrent.jump(ONE, JumpDirection.RIGHT, 0, now);
        assertEquals(5.5, state.player().x(), 1e-9);
        assertEquals("spike", onCurrent.snapshot().lastJump().outcome());
        assertEquals(TWO, onCurrent.snapshot().winnerPlayerId());
    }

    @Test
    // 기권하면 자기 차례가 아니어도 바로 끝나고 상대가 이깁니다.
    void forfeitEndsTheGameForEitherPlayer() {
        JumpTowerMatch match = match(7);
        match.forfeit(TWO, "white");
        JumpTowerState state = match.snapshot();
        assertTrue(state.finished());
        assertEquals("forfeit", state.endReason());
        assertEquals(ONE, state.winnerPlayerId());
        assertNull(state.currentPlayerId());
        assertThrows(IllegalArgumentException.class, () -> match(8).forfeit("stranger", null));
    }

    @Test
    // 음수·너무 긴 누른 시간은 서버가 최소·최대 힘으로 보정합니다.
    void abnormalChargeIsClampedToTheMinimumAndMaximum() {
        JumpTowerMatch weak = match(9);
        weak.jump(ONE, JumpDirection.RIGHT, -250, now);
        assertEquals(0, weak.snapshot().lastJump().chargeMillis());
        assertEquals(0, weak.snapshot().lastJump().power());

        JumpTowerMatch strong = match(9);
        strong.jump(ONE, JumpDirection.RIGHT, 60_000, now);
        assertEquals(MAX_CHARGE_MILLIS, strong.snapshot().lastJump().chargeMillis());
        assertEquals(1, strong.snapshot().lastJump().power());

        JumpTowerMatch normal = match(9);
        normal.jump(ONE, JumpDirection.LEFT, 150, now);
        assertEquals(150, normal.snapshot().lastJump().chargeMillis());
        assertEquals(0.25, normal.snapshot().lastJump().power(), 1e-12);
    }

    @Test
    // 자기 차례가 아니거나 직전 점프를 재생하는 동안의 입력은 판을 바꾸지 않습니다.
    void outOfTurnJumpsAndJumpsDuringPlaybackAreRejected() {
        JumpTowerMatch match = match(10);
        JumpTowerState start = match.snapshot();
        assertThrows(IllegalStateException.class, () ->
            match.jump(TWO, JumpDirection.LEFT, 300, now)
        );
        assertEquals(start, match.snapshot());

        Jump hop = jump(match, Goal.SAME);
        assertTrue(match.jumping(now));
        assertTrue(match.jumping(now.plusMillis(hop.durationMillis() - 1)));
        Instant during = now.plusMillis(hop.durationMillis() - 1);
        assertThrows(IllegalStateException.class, () ->
            match.jump(ONE, JumpDirection.LEFT, 0, during)
        );
        assertEquals(1, match.snapshot().jumpCount());
        assertFalse(match.jumping(now.plusMillis(hop.durationMillis())));
    }

    @Test
    // 올라가는 동안 가시 단계 시작(높이 2)과 발판이 좁아지는 순간(높이 8)을 점프 결과로 알립니다.
    void climbingAnnouncesSpikesAndNarrowerPlatforms() {
        JumpTowerMatch match = match(11);
        for (int height = 1; height <= 8; height++) {
            String jumper = match.snapshot().currentPlayerId();
            Jump jump = climb(match);
            JumpTowerState state = match.snapshot();
            assertEquals(height, state.height());
            assertEquals(jumper, jump.playerId());
            // 차례가 번갈아 넘어가고 두 사람의 성공 횟수 합이 높이 단계입니다.
            assertNotEquals(jumper, state.currentPlayerId());
            assertEquals(
                height,
                state
                    .climbers()
                    .stream()
                    .mapToInt(c -> c.landings())
                    .sum()
            );
            assertEquals(height == 2, jump.spikesBegan(), "높이 " + height);
            assertEquals(height == 8, jump.narrowed(), "높이 " + height);
            assertEquals(height >= 2, state.spikesActive());
            assertEquals(JumpTowerCourse.widthAt(height), state.platforms().get(1).width());
            if (height < 2) {
                assertNull(state.platforms().get(1).spikeSide());
            }
        }
        assertEquals(4.5, match.snapshot().platforms().get(1).width());
    }

    @Test
    // 같은 시드와 같은 입력이면 같은 판이 재현됩니다.
    void sameSeedAndInputsReplayTheSameGame() {
        JumpTowerMatch first = match(12);
        JumpTowerMatch second = match(12);
        assertEquals(first.seed(), second.seed());
        assertEquals(first.snapshot(), second.snapshot());
        for (int i = 0; i < 4; i++) {
            Input input = JumpTowerInputs.find(first.snapshot(), Goal.NEXT);
            if (input == null) {
                input = JumpTowerInputs.find(first.snapshot(), Goal.SAME);
            }
            Instant at = now.plusSeconds(10L * (i + 1));
            first.jump(first.currentPlayerId(), input.direction(), input.chargeMillis(), at);
            second.jump(second.currentPlayerId(), input.direction(), input.chargeMillis(), at);
            assertEquals(first.snapshot(), second.snapshot());
        }
        assertNotEquals(match(13).snapshot().platforms(), match(12).snapshot().platforms());
    }

    @Test
    // 재대결은 직전 판의 2P가 1P가 되어 먼저 뛰고, 새 시드로 시작합니다.
    void rematchSwapsWhoJumpsFirst() {
        JumpTowerMatch match = new JumpTowerMatch(List.of(ONE, TWO), new SplittableRandom(14));
        JumpTowerMatch rematch = match.rematch(new SplittableRandom(15));
        JumpTowerState state = rematch.snapshot();
        assertEquals(
            List.of(TWO, ONE),
            state
                .climbers()
                .stream()
                .map(c -> c.playerId())
                .toList()
        );
        assertEquals(TWO, state.currentPlayerId());
        assertEquals(0, state.height());
        assertNotEquals(match.seed(), rematch.seed());
    }

    @Test
    // 외부로 내보낸 상태의 목록은 고칠 수 없어 판 내부가 바뀌지 않습니다.
    void snapshotsCannotChangeTheMatch() {
        JumpTowerMatch match = match(16);
        jump(match, Goal.SAME);
        JumpTowerState state = match.snapshot();
        assertThrows(UnsupportedOperationException.class, () -> state.platforms().clear());
        assertThrows(UnsupportedOperationException.class, () -> state.climbers().clear());
        assertThrows(UnsupportedOperationException.class, () -> state.lastJump().frames().clear());
        assertEquals(state, match.snapshot());
    }
}
