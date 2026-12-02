package com.example.backend.snake;

import static com.example.backend.snake.SnakeMatch.*;
import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.snake.SnakeState.Point;
import com.example.backend.snake.SnakeState.Snake;
import java.time.Instant;
import java.util.List;
import java.util.Random;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class SnakeMatchTests {

    private Instant now = Instant.parse("2026-12-02T00:00:00Z");

    private static Point p(int x, int y) {
        return new Point(x, y);
    }

    // 몸통·방향·먹이를 직접 정한 판을 만들고, 연결 후 카운트다운을 끝내 바로 전진할 수 있게 합니다.
    private SnakeMatch started(
        List<Point> host,
        Direction hostDirection,
        List<Point> guest,
        Direction guestDirection,
        List<Point> foods
    ) {
        SnakeMatch game = new SnakeMatch(
            List.of("host", "guest"),
            new Random(7),
            List.of(host, guest),
            List.of(hostDirection, guestDirection),
            foods
        );
        game.tick(now, true);
        advance(game, COUNTDOWN_MILLIS);
        return game;
    }

    // 실제 스케줄러처럼 25ms 단위로 시간을 흘립니다.
    private void advance(SnakeMatch game, long millis) {
        for (long passed = 0; passed < millis; passed += 25) {
            now = now.plusMillis(Math.min(25, millis - passed));
            game.tick(now, true);
        }
    }

    // 정확히 한 칸 전진할 만큼 시간을 흘립니다.
    private SnakeState step(SnakeMatch game) {
        advance(game, TICK_MILLIS);
        return game.snapshot();
    }

    private static Snake host(SnakeState state) {
        return state.snakes().getFirst();
    }

    private static Snake guest(SnakeState state) {
        return state.snakes().getLast();
    }

    @Test
    void startsPausedWithMirroredSnakesAndFoodsThenCountsDownBeforeMoving() {
        SnakeMatch game = new SnakeMatch(List.of("host", "guest"), new Random(3));
        SnakeState initial = game.snapshot();
        assertTrue(initial.paused());
        assertEquals(COUNTDOWN_MILLIS, initial.countdownRemainingMillis());
        assertEquals(List.of(p(4, 5), p(3, 5), p(2, 5)), host(initial).body());
        assertEquals(List.of(p(15, 14), p(16, 14), p(17, 14)), guest(initial).body());
        assertEquals(Direction.RIGHT, host(initial).direction());
        assertEquals(Direction.LEFT, guest(initial).direction());
        // 첫 먹이 두 개는 판 중심 기준 점대칭이고 뱀 몸통과 겹치지 않습니다.
        assertEquals(FOOD_COUNT, initial.foods().size());
        Point first = initial.foods().getFirst();
        assertEquals(p(WIDTH - 1 - first.x(), HEIGHT - 1 - first.y()), initial.foods().getLast());
        for (Snake snake : initial.snakes()) {
            assertTrue(snake.body().stream().noneMatch(initial.foods()::contains));
        }
        // 연결 전에는 시간이 흘러도 카운트다운이 줄지 않습니다.
        now = now.plusSeconds(10);
        assertFalse(game.tick(now, false));
        assertEquals(initial, game.snapshot());
        assertTrue(game.tick(now, true));
        assertFalse(game.snapshot().paused());
        // 카운트다운 중에는 남은 초가 바뀔 때만 변경으로 알리고 뱀은 움직이지 않습니다.
        advance(game, 975);
        assertEquals(2025, game.snapshot().countdownRemainingMillis());
        now = now.plusMillis(25);
        assertTrue(game.tick(now, true));
        assertEquals(2000, game.snapshot().countdownRemainingMillis());
        now = now.plusMillis(25);
        assertFalse(game.tick(now, true));
        advance(game, 1975);
        assertEquals(0, game.snapshot().countdownRemainingMillis());
        assertEquals(initial.snakes(), game.snapshot().snakes());
        SnakeState moved = step(game);
        assertEquals(p(5, 5), host(moved).body().getFirst());
        assertEquals(p(14, 14), guest(moved).body().getFirst());
        assertEquals(3, host(moved).body().size());
    }

    @Test
    void movesExactlyOneCellPerTickAndLongDelaysDoNotFastForward() {
        SnakeMatch game = started(
            List.of(p(2, 2), p(1, 2), p(0, 2)),
            Direction.RIGHT,
            List.of(p(17, 17), p(18, 17), p(19, 17)),
            Direction.LEFT,
            List.of()
        );
        // 149ms까지는 그대로이고 150ms가 되는 순간 한 칸 움직입니다.
        now = now.plusMillis(149);
        assertFalse(game.tick(now, true));
        assertEquals(p(2, 2), host(game.snapshot()).body().getFirst());
        now = now.plusMillis(1);
        assertTrue(game.tick(now, true));
        assertEquals(p(3, 2), host(game.snapshot()).body().getFirst());
        // 서버가 10초 멈췄다가 돌아와도 한 칸만 전진합니다.
        now = now.plusSeconds(10);
        assertTrue(game.tick(now, true));
        assertEquals(p(4, 2), host(game.snapshot()).body().getFirst());
        // 시계가 뒤로 가면 아무것도 바뀌지 않습니다.
        SnakeState before = game.snapshot();
        assertFalse(game.tick(now.minusSeconds(5), true));
        assertEquals(before, game.snapshot());
    }

    @Test
    void reverseAndRepeatedTurnsAreIgnoredAndUpToTwoTurnsAreQueued() {
        SnakeMatch game = started(
            List.of(p(5, 5), p(4, 5), p(3, 5)),
            Direction.RIGHT,
            List.of(p(15, 15), p(16, 15), p(17, 15)),
            Direction.LEFT,
            List.of()
        );
        // 진행 방향과 같거나 정반대인 입력은 무시합니다.
        assertFalse(game.turn("host", Direction.RIGHT));
        assertFalse(game.turn("host", Direction.LEFT));
        // 위 → 왼쪽은 위를 기준으로 검사하므로 둘 다 예약됩니다. 세 번째 입력은 넘칩니다.
        assertTrue(game.turn("host", Direction.UP));
        assertFalse(game.turn("host", Direction.DOWN));
        assertTrue(game.turn("host", Direction.LEFT));
        assertFalse(game.turn("host", Direction.DOWN));
        assertThrows(IllegalArgumentException.class, () -> game.turn("outsider", Direction.UP));
        assertThrows(IllegalArgumentException.class, () -> game.turn("host", null));
        SnakeState first = step(game);
        assertEquals(p(5, 4), host(first).body().getFirst());
        assertEquals(Direction.UP, host(first).direction());
        SnakeState second = step(game);
        assertEquals(p(4, 4), host(second).body().getFirst());
        assertEquals(Direction.LEFT, host(second).direction());
        // 예약이 비면 마지막 방향으로 계속 갑니다.
        assertEquals(p(3, 4), host(step(game)).body().getFirst());
    }

    @Test
    void eatingGrowsScoresAndRespawnsFoodOnlyOnEmptyCells() {
        // 항상 첫 빈 칸을 고르는 난수로 새 먹이 위치를 예측할 수 있게 합니다.
        RandomGenerator firstEmpty = new RandomGenerator() {
            @Override
            public long nextLong() {
                return 0;
            }

            @Override
            public int nextInt(int bound) {
                return 0;
            }
        };
        SnakeMatch game = new SnakeMatch(
            List.of("host", "guest"),
            firstEmpty,
            List.of(List.of(p(1, 0), p(0, 0), p(0, 1)), List.of(p(15, 15), p(16, 15), p(17, 15))),
            List.of(Direction.RIGHT, Direction.LEFT),
            List.of(p(2, 0), p(10, 10))
        );
        game.tick(now, true);
        advance(game, COUNTDOWN_MILLIS);
        SnakeState ate = step(game);
        assertEquals(List.of(p(2, 0), p(1, 0), p(0, 0), p(0, 1)), host(ate).body());
        assertEquals(1, host(ate).score());
        assertEquals(0, guest(ate).score());
        // (0,0)~(2,0)은 몸통이므로 새 먹이는 그다음 빈 칸인 (3,0)에 놓입니다.
        assertEquals(List.of(p(10, 10), p(3, 0)), ate.foods());
        // 바로 앞의 새 먹이를 이어서 먹으면 한 칸 더 길어지고, 다음 먹이는 (4,0)에 놓입니다.
        SnakeState again = step(game);
        assertEquals(5, host(again).body().size());
        assertEquals(2, host(again).score());
        assertEquals(List.of(p(10, 10), p(4, 0)), again.foods());
        // 먹이가 없는 칸으로 가면 길이와 점수가 그대로입니다.
        game.turn("host", Direction.DOWN);
        SnakeState plain = step(game);
        assertEquals(p(3, 1), host(plain).body().getFirst());
        assertEquals(5, host(plain).body().size());
        assertEquals(2, host(plain).score());
        assertEquals(again.foods(), plain.foods());
    }

    @Test
    void wallCollisionEndsTheGameWithTheOtherPlayerAsWinner() {
        SnakeMatch game = started(
            List.of(p(19, 3), p(18, 3), p(17, 3)),
            Direction.RIGHT,
            List.of(p(10, 15), p(11, 15), p(12, 15)),
            Direction.LEFT,
            List.of()
        );
        SnakeState ended = step(game);
        assertTrue(ended.finished());
        assertFalse(ended.draw());
        assertEquals("guest", ended.winnerPlayerId());
        assertFalse(host(ended).alive());
        assertTrue(guest(ended).alive());
        // 충돌한 틱에는 아무도 움직이지 않아 직전 모습을 보여 줍니다.
        assertEquals(p(19, 3), host(ended).body().getFirst());
        assertEquals(p(10, 15), guest(ended).body().getFirst());
        // 끝난 판은 더 진행되지 않고 입력도 받지 않습니다.
        assertFalse(game.turn("guest", Direction.UP));
        assertEquals(ended, step(game));
    }

    @Test
    void runningIntoOwnBodyOrOpponentBodyLoses() {
        // 방장은 ㄷ자로 꺾여 있어 아래로 가면 자기 몸에 부딪힙니다.
        SnakeMatch self = started(
            List.of(p(5, 5), p(6, 5), p(6, 6), p(5, 6), p(4, 6)),
            Direction.LEFT,
            List.of(p(15, 15), p(16, 15), p(17, 15)),
            Direction.LEFT,
            List.of()
        );
        self.turn("host", Direction.DOWN);
        SnakeState selfEnded = step(self);
        assertEquals("guest", selfEnded.winnerPlayerId());
        assertFalse(host(selfEnded).alive());

        // 손님은 방장 몸통의 가운데로 들어가 패배합니다. 방장은 다른 방향으로 무사히 움직입니다.
        SnakeMatch opponent = started(
            List.of(p(5, 5), p(5, 6), p(5, 7)),
            Direction.UP,
            List.of(p(6, 6), p(7, 6), p(8, 6)),
            Direction.LEFT,
            List.of()
        );
        SnakeState opponentEnded = step(opponent);
        assertEquals("host", opponentEnded.winnerPlayerId());
        assertTrue(host(opponentEnded).alive());
        assertFalse(guest(opponentEnded).alive());
    }

    @Test
    void headOnCollisionsAndEnteringTheSameCellAreDraws() {
        // 한 칸 사이를 두고 마주 보면 같은 칸으로 동시에 들어가 무승부입니다.
        SnakeMatch sameCell = started(
            List.of(p(8, 5), p(7, 5), p(6, 5)),
            Direction.RIGHT,
            List.of(p(10, 5), p(11, 5), p(12, 5)),
            Direction.LEFT,
            List.of(p(9, 5))
        );
        SnakeState draw = step(sameCell);
        assertTrue(draw.finished());
        assertTrue(draw.draw());
        assertNull(draw.winnerPlayerId());
        assertTrue(draw.snakes().stream().noneMatch(Snake::alive));
        // 먹이를 동시에 노렸어도 점수는 오르지 않습니다.
        assertTrue(
            draw
                .snakes()
                .stream()
                .allMatch(snake -> snake.score() == 0)
        );

        // 머리가 바로 붙어 마주 보면 서로 자리를 바꿀 수 없으므로 역시 무승부입니다.
        SnakeMatch swap = started(
            List.of(p(9, 5), p(8, 5), p(7, 5)),
            Direction.RIGHT,
            List.of(p(10, 5), p(11, 5), p(12, 5)),
            Direction.LEFT,
            List.of()
        );
        assertTrue(step(swap).draw());
    }

    @Test
    void enteringATailCellIsAllowedOnlyWhenThatTailMovesAway() {
        // 방장은 손님의 꼬리(10,6) 칸으로 들어갑니다. 손님은 먹지 않으므로 꼬리가 비켜 줘 무사합니다.
        SnakeMatch moving = started(
            List.of(p(10, 7), p(10, 8), p(10, 9)),
            Direction.UP,
            List.of(p(12, 6), p(11, 6), p(10, 6)),
            Direction.RIGHT,
            List.of()
        );
        SnakeState passed = step(moving);
        assertFalse(passed.finished());
        assertEquals(p(10, 6), host(passed).body().getFirst());
        assertEquals(List.of(p(13, 6), p(12, 6), p(11, 6)), guest(passed).body());

        // 같은 장면이라도 손님이 이번 틱에 먹이를 먹으면 꼬리가 남으므로 방장이 부딪힙니다.
        SnakeMatch growing = started(
            List.of(p(10, 7), p(10, 8), p(10, 9)),
            Direction.UP,
            List.of(p(12, 6), p(11, 6), p(10, 6)),
            Direction.RIGHT,
            List.of(p(13, 6))
        );
        SnakeState blocked = step(growing);
        assertTrue(blocked.finished());
        assertEquals("guest", blocked.winnerPlayerId());

        // 자기 꼬리를 쫓아 도는 것도 허용됩니다.
        SnakeMatch circle = started(
            List.of(p(5, 5), p(6, 5), p(6, 6), p(5, 6)),
            Direction.LEFT,
            List.of(p(15, 15), p(16, 15), p(17, 15)),
            Direction.UP,
            List.of()
        );
        circle.turn("host", Direction.DOWN);
        SnakeState chasing = step(circle);
        assertFalse(chasing.finished());
        assertEquals(p(5, 6), host(chasing).body().getFirst());
    }

    @Test
    void disconnectFreezesCountdownAndBoardAndDropsQueuedTurns() {
        SnakeMatch game = new SnakeMatch(List.of("host", "guest"), new Random(5));
        game.tick(now, true);
        advance(game, 1000);
        assertTrue(game.tick(now, false));
        SnakeState paused = game.snapshot();
        assertTrue(paused.paused());
        assertEquals(2000, paused.countdownRemainingMillis());
        now = now.plusSeconds(30);
        assertFalse(game.tick(now, false));
        assertEquals(paused, game.snapshot());
        // 복귀하면 멈춘 남은 시간부터 이어가며 끊긴 동안의 시간을 따라잡지 않습니다.
        assertTrue(game.tick(now, true));
        assertEquals(2000, game.snapshot().countdownRemainingMillis());
        advance(game, 2000);
        game.turn("host", Direction.DOWN);
        assertTrue(game.tick(now, false));
        game.tick(now, true);
        SnakeState resumed = step(game);
        // 끊기기 전에 예약한 아래 방향은 버려지고 원래 방향(오른쪽)으로 갑니다.
        assertEquals(Direction.RIGHT, host(resumed).direction());
        assertEquals(p(5, 5), host(resumed).body().getFirst());
    }

    @Test
    void naturalRunIntoWallsIsADrawAndSnapshotIsImmutable() {
        // 아무도 방향을 바꾸지 않으면 두 뱀이 같은 틱에 맞은편 벽에 닿아 무승부입니다.
        SnakeMatch game = new SnakeMatch(List.of("host", "guest"), new Random(11));
        game.tick(now, true);
        advance(game, COUNTDOWN_MILLIS);
        SnakeState view = game.snapshot();
        for (int i = 0; i < 40 && !view.finished(); i++) {
            view = step(game);
        }
        assertTrue(view.finished());
        assertTrue(view.draw());
        assertNull(view.winnerPlayerId());
        assertEquals(p(19, 5), host(view).body().getFirst());
        assertEquals(p(0, 14), guest(view).body().getFirst());
        SnakeState ended = view;
        assertThrows(UnsupportedOperationException.class, () -> ended.snakes().clear());
        assertThrows(UnsupportedOperationException.class, () -> ended.foods().clear());
        assertThrows(UnsupportedOperationException.class, () -> host(ended).body().add(p(0, 0)));
        assertThrows(IllegalArgumentException.class, () ->
            new SnakeMatch(List.of("same", "same"), new Random())
        );
    }
}
