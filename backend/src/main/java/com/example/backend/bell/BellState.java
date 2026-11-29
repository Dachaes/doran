package com.example.backend.bell;

import java.time.Instant;
import java.util.List;

// 타이밍 벨 한 판의 공개 상태입니다. 서버 내부의 가변 배열과 컬렉션은 snapshot에서 복사합니다.
public record BellState(
    int targetSeconds,
    Instant startsAt,
    Instant endsAt,
    Instant pausedAt,
    boolean finished,
    String winnerPlayerId,
    List<Result> results
) {
    // 진행 중 기록과 오차는 null로 숨기며, 종료 후에도 미입력자의 기록은 null입니다.
    public record Result(String playerId, boolean rang, Long elapsedMillis, Long errorMillis) {}
}
