package com.example.backend.stacktower;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.stacktower.StackTowerState.Moving;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

// 스택 타워의 위치 계산·잘림·완벽·실패·차례·기권을 규칙 단위로 검사합니다.
class StackTowerMatchTests {

    private static final Instant T0 = Instant.parse("2026-12-03T00:00:00Z");

    private final StackTowerMatch match = new StackTowerMatch(List.of("one", "two"));

    // 첫 tick으로 출발 시각을 정하고, 그 시각을 돌려줍니다.
    private Instant start() {
        assertTrue(match.tick(T0, true));
        return match.snapshot().moving().startsAt();
    }

    // 움직이는 층의 왼쪽 끝이 left가 되는 시각을 구해 거기서 떨어뜨립니다.
    // 1층은 오른쪽(maxLeft)에서 출발하므로 경과 0ms가 maxLeft이며, 필요한 위치는 시각을 찾아 맞춥니다.
    private Instant timeWhenLeftIs(double left) {
        Moving moving = match.snapshot().moving();
        for (long millis = 0; millis <= moving.sweepMillis() * 2; millis++) {
            Instant at = moving.startsAt().plusMillis(millis);
            if (Math.abs(StackTowerMatch.leftAt(moving, at) - left) < 0.05) {
                return at;
            }
        }
        throw new AssertionError("그 위치에 놓을 수 있는 시각이 없습니다: " + left);
    }

    @Test
    // 시작 직후에는 받침만 있고 출발 시각이 없습니다. 첫 tick에서 1.5초 뒤로 정해지고 한 번만 바뀝니다.
    void startsWithBaseAndFixesStartTimeOnFirstConnectedTick() {
        var initial = match.snapshot();
        assertEquals(0, initial.height());
        assertEquals(1, initial.tower().size());
        assertEquals(25, initial.tower().getFirst().left());
        assertEquals(50, initial.tower().getFirst().width());
        assertNull(initial.moving().startsAt());
        assertEquals("one", initial.currentPlayerId());

        assertFalse(match.tick(T0, false), "연결이 끊긴 동안은 시작하지 않습니다.");
        assertNull(match.snapshot().moving().startsAt());
        assertTrue(match.tick(T0, true));
        assertEquals(T0.plusMillis(1500), match.snapshot().moving().startsAt());
        assertFalse(match.tick(T0.plusSeconds(1), true), "출발 시각은 한 번만 정합니다.");
    }

    @Test
    // 위치는 시작 시각 전에는 출발 가장자리, 이후에는 삼각파로 오갑니다.
    void leftPositionFollowsATriangleWave() {
        Instant startsAt = start();
        Moving moving = match.snapshot().moving();
        // 1층은 오른쪽(최댓값)에서 출발합니다.
        assertEquals(
            moving.maxLeft(),
            StackTowerMatch.leftAt(moving, startsAt.minusSeconds(1)),
            1e-9
        );
        assertEquals(moving.maxLeft(), StackTowerMatch.leftAt(moving, startsAt), 1e-9);
        assertEquals(
            moving.minLeft(),
            StackTowerMatch.leftAt(moving, startsAt.plusMillis(moving.sweepMillis())),
            1e-9
        );
        assertEquals(
            moving.maxLeft(),
            StackTowerMatch.leftAt(moving, startsAt.plusMillis(moving.sweepMillis() * 2)),
            1e-9
        );
        double middle = StackTowerMatch.leftAt(
            moving,
            startsAt.plusMillis(moving.sweepMillis() / 2)
        );
        assertEquals((moving.minLeft() + moving.maxLeft()) / 2, middle, 1e-9);
    }

    @Test
    // 출발 전에는 떨어뜨릴 수 없고, 상대 차례의 입력은 규칙 단계에서도 막습니다.
    void rejectsDropsBeforeStartAndOutOfTurn() {
        assertThrows(IllegalStateException.class, () -> match.drop("one", T0));
        Instant startsAt = start();
        assertFalse(match.ready(startsAt.minusMillis(1)));
        assertTrue(match.ready(startsAt));
        assertThrows(IllegalStateException.class, () -> match.drop("two", startsAt));
        assertEquals(0, match.dropCount());
    }

    @Test
    // 받침(25~75)에 오른쪽으로 10 어긋나게 놓으면 겹친 40만 남고 오른쪽 10이 잘려 떨어집니다.
    void cutsTheOverhangAndNarrowsTheTower() {
        start();
        Instant at = timeWhenLeftIs(35);
        match.drop("one", at);

        var state = match.snapshot();
        assertEquals(1, state.height());
        assertEquals("two", state.currentPlayerId(), "쌓으면 차례가 넘어갑니다.");
        var top = state.tower().getLast();
        assertEquals(35, top.left(), 0.05);
        assertEquals(40, top.width(), 0.05);
        assertEquals("one", top.playerId());
        var drop = state.lastDrop();
        assertEquals("cut", drop.outcome());
        assertEquals(75, drop.cutLeft(), 0.05);
        assertEquals(10, drop.cutWidth(), 0.05);
        assertEquals(0, state.combo());
        // 다음 층은 좁아진 너비로 SETTLE 뒤에 움직입니다.
        assertEquals(40, state.moving().width(), 0.05);
        assertEquals(at.plusMillis(900), state.moving().startsAt());
        assertFalse(match.ready(at.plusMillis(899)), "장면이 재생되는 동안은 받지 않습니다.");
    }

    @Test
    // 요청이 네트워크 지연만큼 늦게 도착해도, 화면에서 누른 시각으로 판정해 본 그대로 완벽이 됩니다.
    // 다음 층의 출발 시각은 누른 시각이 아니라 도착 시각 기준입니다.
    void lateArrivalIsJudgedAtThePressedTime() {
        start();
        Instant pressed = timeWhenLeftIs(25.8);
        Instant arrived = pressed.plusMillis(120);
        match.drop("one", arrived, pressed);
        var state = match.snapshot();
        assertEquals("perfect", state.lastDrop().outcome());
        assertEquals(arrived.plusMillis(900), state.moving().startsAt());
    }

    @Test
    // 누른 시각은 [도착 − 250ms, 도착] 안으로만 믿습니다. 층이 움직이기 전으로는 당기지 않습니다.
    void pressedTimeIsClampedToTheLatencyWindow() {
        Instant startsAt = start();
        Moving moving = match.snapshot().moving();
        Instant now = startsAt.plusMillis(1000);
        assertEquals(
            now.minusMillis(100),
            StackTowerMatch.judgedAt(moving, now, now.minusMillis(100))
        );
        assertEquals(
            now.minusMillis(250),
            StackTowerMatch.judgedAt(moving, now, now.minusMillis(5000))
        );
        assertEquals(now, StackTowerMatch.judgedAt(moving, now, now.plusMillis(500)));
        Instant early = startsAt.plusMillis(100);
        assertEquals(startsAt, StackTowerMatch.judgedAt(moving, early, startsAt.minusMillis(50)));
    }

    @Test
    // 왼쪽으로 삐져나와도 겹친 부분만 남고 왼쪽 조각이 잘립니다.
    void cutsTheLeftOverhang() {
        start();
        match.drop("one", timeWhenLeftIs(15));
        var drop = match.snapshot().lastDrop();
        assertEquals("cut", drop.outcome());
        assertEquals(15, drop.cutLeft(), 0.05);
        assertEquals(10, drop.cutWidth(), 0.05);
        assertEquals(25, match.snapshot().tower().getLast().left(), 0.05);
        assertEquals(40, match.snapshot().tower().getLast().width(), 0.05);
    }

    @Test
    // 오차 1.2 이내면 아래 층에 딱 맞춰 너비를 그대로 두고 완벽 연속 횟수가 오릅니다.
    void perfectDropKeepsWidthAndCountsCombo() {
        start();
        match.drop("one", timeWhenLeftIs(25.8));
        var state = match.snapshot();
        assertEquals("perfect", state.lastDrop().outcome());
        assertEquals(25, state.tower().getLast().left());
        assertEquals(50, state.tower().getLast().width());
        assertEquals(0, state.lastDrop().cutWidth());
        assertEquals(1, state.combo());
        assertEquals(1, state.builders().getFirst().perfects());
        assertEquals(1, state.builders().getFirst().placed());
        assertEquals(0, state.builders().get(1).placed());
    }

    @Test
    // 하나도 걸치지 못하면 떨어뜨린 사람이 지고 층 전체가 떨어집니다.
    void missEndsTheGameAndTheDropperLoses() {
        start();
        // 받침은 25~75, 층 너비 50이므로 왼쪽 끝이 0이면 0~50으로 걸칩니다. 걸치지 못하는 자리는 범위 밖이라 두 번 쌓아 좁힙니다.
        match.drop("one", timeWhenLeftIs(40)); // 받침 25~75 → 층 40~90: 겹침 35, 오른쪽 15 잘림
        match.drop("two", timeWhenLeftIs(0)); // 층 너비 35, 위층 40~75 → 0~35: 겹침 없음
        var state = match.snapshot();
        assertTrue(state.finished());
        assertEquals("miss", state.lastDrop().outcome());
        assertEquals(0, state.lastDrop().placedWidth());
        assertEquals(35, state.lastDrop().cutWidth(), 0.05);
        assertEquals("one", state.winnerPlayerId());
        assertEquals("miss", state.endReason());
        assertNull(state.currentPlayerId());
        assertNull(state.moving());
        assertThrows(IllegalStateException.class, () -> match.drop("one", T0.plusSeconds(60)));
    }

    @Test
    // 층이 쌓일수록 한 번 오가는 시간이 줄어 최소 600ms에서 멈춥니다.
    void sweepGetsFasterUntilTheMinimum() {
        start();
        long first = match.snapshot().moving().sweepMillis();
        assertEquals(1600, first);
        // 완벽만 이어서 쌓아 너비를 유지하며 속도만 올립니다.
        long previous = first;
        for (int i = 0; i < 40 && !match.finished(); i++) {
            String player = match.currentPlayerId();
            Moving moving = match.snapshot().moving();
            // 항상 받침과 같은 왼쪽 위치에서 떨어뜨립니다.
            match.drop(player, timeWhenLeftIs(25));
            Moving next = match.snapshot().moving();
            assertTrue(next.sweepMillis() <= previous);
            previous = next.sweepMillis();
            assertEquals(moving.level() + 1, next.level());
        }
        assertEquals(600, previous);
        assertEquals(40, match.snapshot().height());
    }

    @Test
    // 응답에는 위쪽 12개 층만 담고, 층 수는 전체 높이로 알려 줍니다.
    void snapshotKeepsOnlyTheTopLayers() {
        start();
        for (int i = 0; i < 20; i++) {
            match.drop(match.currentPlayerId(), timeWhenLeftIs(25));
        }
        var state = match.snapshot();
        assertEquals(20, state.height());
        assertEquals(12, state.tower().size());
        assertEquals(20, state.tower().getLast().level());
        // 응답을 고쳐도 판이 바뀌지 않아야 합니다.
        assertThrows(UnsupportedOperationException.class, () -> state.tower().clear());
    }

    @Test
    // 기권하면 상대가 이기고 움직이던 층이 사라집니다. 차례가 아니어도 기권할 수 있습니다.
    void forfeitMakesTheOpponentWin() {
        start();
        match.forfeit("two", null);
        var state = match.snapshot();
        assertTrue(state.finished());
        assertEquals("one", state.winnerPlayerId());
        assertEquals("forfeit", state.endReason());
        assertNull(state.moving());
        assertThrows(IllegalArgumentException.class, () -> match.forfeit("three", null));
    }

    @Test
    // 재대결은 직전 판의 2P가 먼저 쌓고 받침부터 새로 시작합니다.
    void rematchSwapsTheFirstBuilder() {
        StackTowerMatch next = match.rematch();
        assertEquals("two", next.currentPlayerId());
        assertEquals(0, next.snapshot().height());
        assertEquals("two", next.snapshot().builders().getFirst().playerId());
    }
}
