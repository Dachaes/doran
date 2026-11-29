package com.example.backend.memory;

import java.util.List;

// 공개 상태만 담습니다. 뒷면 카드의 fruitId는 HTTP와 소켓 모두 null입니다.
public record MemoryState(
    List<Card> cards,
    List<Score> scores,
    String startingPlayerId,
    String currentPlayerId,
    int remainingPairs,
    boolean resolving,
    boolean finished,
    String winnerPlayerId
) {
    public record Card(int index, String fruitId, boolean matched, String revealedByPlayerId) {}

    public record Score(String playerId, int score) {}
}
