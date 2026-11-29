package com.example.backend.mole;

import java.time.Instant;
import java.util.List;

// 두더지 잡기 한 판의 공개 상태입니다. 서버 내부의 가변 배열과 컬렉션은 snapshot에서 복사합니다.
public record MoleState(
    Instant startsAt,
    Instant endsAt,
    Instant pausedAt,
    boolean finished,
    List<Target> holes,
    List<Score> scores
) {
    // 구멍은 0~15이며 claimedBy가 null이면 아직 잡히지 않은 두더지입니다.
    public record Target(
        int id,
        int hole,
        Instant appearedAt,
        Instant expiresAt,
        String claimedBy,
        int points
    ) {}

    // 성공·실패 횟수와 현재·최고 콤보를 점수와 함께 보관합니다.
    public record Score(
        String playerId,
        int score,
        int hits,
        int misses,
        int combo,
        int bestCombo
    ) {}
}
