package com.example.backend.pong;

import static com.example.backend.pong.PongMatch.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class PongMatchTests {

    private final PongMatch game = new PongMatch(List.of("host", "guest"));
    private Instant now = Instant.parse("2026-11-28T00:00:00Z");

    private PongState step() {
        now = now.plusMillis(10);
        game.tick(now, true);
        return game.snapshot();
    }

    private PongState until(Predicate<PongState> condition) {
        for (int i = 0; i < 30000; i++) {
            PongState view = step();
            if (condition.test(view)) return view;
        }
        fail("지정한 경기 상태에 도달하지 못했습니다.");
        return null;
    }

    @Test
    void waitsForBothConnectionsThenHostServesFromMovingPaddle() {
        game.tick(now, false);
        now = now.plusSeconds(10);
        game.tick(now, false);
        assertTrue(game.snapshot().paused());
        assertEquals(1200, game.snapshot().serveRemainingMillis());
        game.tick(now, true);
        game.target("host", 600);
        PongState ready = step();
        assertEquals("host", ready.servingPlayerId());
        assertEquals(ready.paddles().getFirst().x(), ready.ball().x());
        assertEquals(INITIAL_SPEED, ready.speed());
        PongState served = until(view -> view.serveRemainingMillis() == 0);
        PongState moving = step();
        assertTrue(moving.ball().y() < served.ball().y());
        assertEquals(600, moving.ball().x(), 1e-6);
    }

    @Test
    void targetsCannotTeleportPaddlesOrIncreaseTheirSpeedWithRepeatedRequests() {
        game.tick(now, true);
        for (int i = 0; i < 1000; i++) {
            game.target("host", WIDTH);
            game.tick(now, true);
        }
        assertEquals(WIDTH / 2, game.snapshot().paddles().getFirst().x());
        assertEquals(WIDTH / 2 + PADDLE_SPEED * 0.01, step().paddles().getFirst().x(), 1e-6);
        PongState edge = until(view -> view.paddles().getFirst().x() == WIDTH - PADDLE_WIDTH / 2);
        assertEquals(WIDTH / 2, edge.paddles().getLast().x());
        game.target("host", -100);
        assertEquals(
            PADDLE_WIDTH / 2,
            until(view -> view.paddles().getFirst().x() == PADDLE_WIDTH / 2)
                .paddles()
                .getFirst()
                .x()
        );
        assertThrows(IllegalArgumentException.class, () -> game.target("guest", Double.NaN));
    }

    @Test
    void centeredRallyAcceleratesExactlyTwoPercentPerHitAndCapsWithoutTunnelling() {
        game.tick(now, true);
        double previousSpeed = INITIAL_SPEED;
        int hits = 0;
        for (int i = 0; i < 22000; i++) {
            PongState view = step();
            if (view.speed() != previousSpeed) {
                assertEquals(Math.min(MAX_SPEED, previousSpeed * 1.02), view.speed(), 1e-8);
                previousSpeed = view.speed();
                hits++;
            }
            assertEquals(WIDTH / 2, view.ball().x(), 1e-6);
            assertTrue(view.ball().y() >= PADDLE_INSET + PADDLE_HEIGHT / 2 + BALL_RADIUS - 1e-6);
            assertTrue(
                view.ball().y() <= HEIGHT - PADDLE_INSET - PADDLE_HEIGHT / 2 - BALL_RADIUS + 1e-6
            );
        }
        assertTrue(hits > 40);
        assertEquals(MAX_SPEED, previousSpeed);
        assertTrue(
            game
                .snapshot()
                .paddles()
                .stream()
                .allMatch(paddle -> paddle.score() == 0)
        );
    }

    @Test
    void offCenterHitChangesAngleAndWallBounceKeepsTheSameSpeed() {
        game.tick(now, true);
        game.target("guest", WIDTH / 2 - 60);
        PongState bounced = until(view -> view.speed() > INITIAL_SPEED);
        PongState next = step();
        assertTrue(next.ball().x() > bounced.ball().x());
        assertTrue(next.ball().y() > bounced.ball().y());
        assertEquals(
            1,
            (next.ball().x() - bounced.ball().x()) / (next.ball().y() - bounced.ball().y()),
            1e-6
        );
        PongState previous = next;
        boolean wall = false;
        for (int i = 0; i < 300; i++) {
            next = step();
            assertEquals(INITIAL_SPEED * 1.02, next.speed(), 1e-8);
            assertTrue(next.ball().x() <= WIDTH - BALL_RADIUS + 1e-6);
            if (next.ball().x() < previous.ball().x()) {
                wall = true;
                break;
            }
            previous = next;
        }
        assertTrue(wall);
    }

    @Test
    void leftEdgeHitReflectsLeftAndScorerGetsNextServeAtInitialSpeed() {
        game.tick(now, true);
        game.target("guest", WIDTH / 2 + 80);
        PongState bounced = until(view -> view.speed() > INITIAL_SPEED);
        assertTrue(step().ball().x() < bounced.ball().x());
        // 공과 먼 쪽으로 아래 패들을 보내 실제 실점과 다음 서브를 검증합니다.
        PongState scored = game.snapshot();
        for (int i = 0; i < 1000 && scored.paddles().getLast().score() == 0; i++) {
            game.target("host", scored.ball().x() < WIDTH / 2 ? WIDTH : 0);
            scored = step();
        }
        assertEquals(1, scored.paddles().getLast().score());
        assertEquals("guest", scored.servingPlayerId());
        assertEquals(INITIAL_SPEED, scored.speed());
        assertTrue(scored.serveRemainingMillis() > 0);
        assertEquals(scored.paddles().getLast().x(), scored.ball().x());
        PongState served = until(view -> view.serveRemainingMillis() == 0);
        assertTrue(step().ball().y() > served.ball().y());
    }

    @Test
    void disconnectFreezesBallPaddlesAndServeAndLongTickDoesNotFastForward() {
        game.tick(now, true);
        game.target("host", WIDTH);
        step();
        game.tick(now, false);
        PongState paused = game.snapshot();
        now = now.plusSeconds(30);
        game.tick(now, false);
        assertEquals(paused, game.snapshot());
        game.tick(now, true);
        assertEquals(paused.ball(), game.snapshot().ball());
        assertEquals(paused.serveRemainingMillis(), game.snapshot().serveRemainingMillis());
        step();
        assertEquals(paused.paddles(), game.snapshot().paddles());
        until(view -> view.serveRemainingMillis() == 0);
        PongState before = game.snapshot();
        now = now.plusSeconds(20);
        game.tick(now, true);
        assertTrue(
            Math.abs(before.ball().y() - game.snapshot().ball().y()) <= INITIAL_SPEED * 0.1 + 1e-6
        );
        PongState after = game.snapshot();
        game.tick(now.minusSeconds(5), true);
        assertEquals(after, game.snapshot());
    }

    @Test
    void sevenPointsFinishExactlyOnceAndSnapshotIsImmutable() {
        game.tick(now, true);
        game.target("guest", 0);
        PongState ended = until(PongState::finished);
        assertEquals("host", ended.winnerPlayerId());
        assertEquals(WINNING_SCORE, ended.paddles().getFirst().score());
        assertEquals(0, ended.paddles().getLast().score());
        assertEquals(ended, step());
        assertThrows(UnsupportedOperationException.class, () -> ended.paddles().clear());
    }
}
