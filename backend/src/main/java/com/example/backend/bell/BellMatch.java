package com.example.backend.bell;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/** 타이밍 벨 한 판입니다. 목표와 기록, 승패는 서버 시계로만 결정합니다. */
public final class BellMatch {

    private static final int PREVIEW_SECONDS = 2;
    private static final int COUNTDOWN_SECONDS = 3;
    private static final int DEADLINE_EXTRA_SECONDS = 5;

    public record Result(String playerId, boolean rang, Long elapsedMillis, Long errorMillis) {}

    public record View(
        int targetSeconds,
        Instant startsAt,
        Instant endsAt,
        Instant pausedAt,
        boolean finished,
        String winnerPlayerId,
        List<Result> results
    ) {}

    private final int targetSeconds;
    // null은 아직 종을 치지 않은 참가자입니다. 참가 순서대로 결과를 보여줍니다.
    private final Map<String, Long> elapsedByPlayer = new LinkedHashMap<>();
    private Instant startsAt;
    private Instant endsAt;
    private Instant pausedAt;
    private boolean finished;
    private String winnerPlayerId;

    public BellMatch(List<String> playerIds, RandomGenerator random) {
        targetSeconds = random.nextInt(3, 16);
        playerIds.forEach(id -> elapsedByPlayer.put(id, null));
    }

    // 두 기기가 연결되면 목표 안내 2초와 카운트다운 3초를 위한 공통 시작 시각을 정합니다.
    public boolean tick(Instant now, boolean connected) {
        if (finished) {
            return false;
        }
        if (startsAt == null) {
            if (!connected) {
                return false;
            }
            startsAt = now.plusSeconds(PREVIEW_SECONDS + COUNTDOWN_SECONDS);
            endsAt = startsAt.plusSeconds(targetSeconds + DEADLINE_EXTRA_SECONDS);
            return true;
        }
        if (!connected) {
            if (pausedAt != null) {
                return false;
            }
            if (!now.isBefore(endsAt)) {
                finish();
            } else {
                pausedAt = now;
            }
            return true;
        }
        boolean changed = false;
        if (pausedAt != null) {
            // 연결이 끊긴 시간은 기록에 포함하지 않습니다. 이미 확정된 기록도 유지합니다.
            Duration pause = Duration.between(pausedAt, now);
            startsAt = startsAt.plus(pause);
            endsAt = endsAt.plus(pause);
            pausedAt = null;
            changed = true;
        }
        if (!now.isBefore(endsAt)) {
            finish();
            return true;
        }
        return changed;
    }

    public boolean canRing(Instant now) {
        return (
            !finished &&
            startsAt != null &&
            pausedAt == null &&
            !now.isBefore(startsAt) &&
            now.isBefore(endsAt)
        );
    }

    // 첫 입력만 기록합니다. 재전송·더블 클릭·여러 탭의 요청으로 기록을 바꿀 수 없습니다.
    public boolean ring(String playerId, Instant now) {
        if (
            !canRing(now) ||
            !elapsedByPlayer.containsKey(playerId) ||
            elapsedByPlayer.get(playerId) != null
        ) {
            return false;
        }
        elapsedByPlayer.put(playerId, Duration.between(startsAt, now).toMillis());
        if (
            elapsedByPlayer
                .values()
                .stream()
                .allMatch(value -> value != null)
        ) {
            finish();
        }
        return true;
    }

    private void finish() {
        finished = true;
        long bestError = Long.MAX_VALUE;
        // 미입력자는 승리할 수 없고, 최소 오차가 같거나 모두 미입력이면 무승부입니다.
        for (var entry : elapsedByPlayer.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            long error = Math.abs(entry.getValue() - targetSeconds * 1000L);
            if (error < bestError) {
                bestError = error;
                winnerPlayerId = entry.getKey();
            } else if (error == bestError) {
                winnerPlayerId = null;
            }
        }
    }

    public boolean finished() {
        return finished;
    }

    public View snapshot() {
        // 대결 중에는 기록을 숨겨 먼저 누른 사람의 시간이 상대에게 힌트가 되지 않게 합니다.
        List<Result> results = elapsedByPlayer
            .entrySet()
            .stream()
            .map(entry -> {
                Long elapsed = finished ? entry.getValue() : null;
                return new Result(
                    entry.getKey(),
                    entry.getValue() != null,
                    elapsed,
                    elapsed == null ? null : Math.abs(elapsed - targetSeconds * 1000L)
                );
            })
            .toList();
        return new View(
            targetSeconds,
            startsAt,
            endsAt,
            pausedAt,
            finished,
            winnerPlayerId,
            results
        );
    }
}
