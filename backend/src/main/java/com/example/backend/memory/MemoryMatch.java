package com.example.backend.memory;

import com.example.backend.game.GameMatch;
import com.example.backend.memory.MemoryState.Card;
import com.example.backend.memory.MemoryState.Score;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/** 카드 배치·공개·득점·차례를 관리합니다. 원본 덱은 공개 상태로 반환하지 않습니다. */
public final class MemoryMatch implements GameMatch<MemoryState> {

    private static final List<String> FRUITS = List.of(
        "apple",
        "lemon",
        "grape",
        "strawberry",
        "watermelon",
        "cherry",
        "peach",
        "pineapple"
    );
    // 과일마다 두 장씩 놓으므로 짝은 과일 수, 카드는 그 두 배입니다. 방 서비스도 카드 위치 검사에 씁니다.
    public static final int PAIR_COUNT = FRUITS.size();
    public static final int CARD_COUNT = PAIR_COUNT * 2;

    private final List<String> playerIds;
    private final List<String> deck = new ArrayList<>();
    private final boolean[] matched = new boolean[CARD_COUNT];
    private final String[] revealedByPlayerIds = new String[CARD_COUNT];
    private final int[] scores = new int[2];
    private final int startingPlayer;
    private int currentPlayer;
    private int first = -1;
    private int second = -1;
    private Instant hideAt;
    private Instant pausedAt;
    private int remainingPairs = PAIR_COUNT;
    // 기권으로 끝났을 때 이긴 참가자의 순번(0 또는 1)입니다. 기권이 없으면 -1입니다.
    private int forfeitWinner = -1;

    public MemoryMatch(List<String> playerIds, RandomGenerator random) {
        this(playerIds, random, random.nextInt(2));
    }

    private MemoryMatch(List<String> playerIds, RandomGenerator random, int startingPlayer) {
        this.playerIds = List.copyOf(playerIds);
        this.startingPlayer = startingPlayer;
        currentPlayer = startingPlayer;
        deck.addAll(FRUITS);
        deck.addAll(FRUITS);
        // Fisher–Yates 셔플로 매 판 8쌍을 새로 배치합니다. 난수 생성기는 서버가 제공합니다.
        for (int i = deck.size() - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            String fruit = deck.get(i);
            deck.set(i, deck.get(j));
            deck.set(j, fruit);
        }
    }

    public MemoryMatch rematch(RandomGenerator random) {
        // 마지막으로 카드를 고른 사람이 아니라 직전 판의 후공이 다음 판의 선공입니다.
        return new MemoryMatch(playerIds, random, 1 - startingPlayer);
    }

    // 판 안에서 차례를 확인할 때 쓰는 값입니다. 화면에 보내는 상태(snapshot)는 끝난 판이면 null로 바꿉니다.
    public String currentPlayerId() {
        return playerIds.get(currentPlayer);
    }

    public boolean resolving() {
        return hideAt != null;
    }

    public void select(String playerId, int index, Instant now) {
        if (finished() || pausedAt != null || resolving()) {
            throw new IllegalArgumentException("지금은 카드를 고를 수 없습니다.");
        }
        if (!currentPlayerId().equals(playerId)) {
            throw new IllegalArgumentException("상대방의 차례입니다.");
        }
        if (index < 0 || index >= deck.size() || matched[index] || index == first) {
            throw new IllegalArgumentException("아직 공개되지 않은 카드를 골라 주세요.");
        }
        // 공개 중인 카드와 찾은 짝 모두 누가 뒤집었는지 스냅샷에 남깁니다.
        revealedByPlayerIds[index] = playerId;
        if (first < 0) {
            first = index;
            return;
        }
        second = index;
        if (deck.get(first).equals(deck.get(second))) {
            matched[first] = true;
            matched[second] = true;
            scores[currentPlayer]++;
            remainingPairs--;
            first = second = -1;
        } else {
            // 두 번째 카드도 전체 상태로 전송한 뒤 서버 타이머가 1초 후 두 장을 덮습니다.
            hideAt = now.plusSeconds(1);
        }
    }

    @Override
    public boolean tick(Instant now, boolean connected) {
        if (finished()) return false;
        if (!connected) {
            if (pausedAt == null) pausedAt = now;
            return false;
        }
        if (pausedAt != null) {
            if (hideAt != null) hideAt = hideAt.plus(Duration.between(pausedAt, now));
            pausedAt = null;
        }
        if (hideAt == null || now.isBefore(hideAt)) return false;
        // 틀린 두 장은 다시 뒷면이 되므로 선택자도 함께 지웁니다.
        revealedByPlayerIds[first] = null;
        revealedByPlayerIds[second] = null;
        first = second = -1;
        hideAt = null;
        currentPlayer = 1 - currentPlayer;
        return true;
    }

    // 기권하면 남은 짝과 관계없이 상대가 이깁니다. 찾은 짝과 점수는 그대로 두고,
    // 짝이 맞지 않아 잠시 공개 중이던 카드는 다시 덮어 덱의 과일이 더 드러나지 않게 합니다.
    @Override
    public void forfeit(String loserPlayerId, String loserColor) {
        int loser = playerIds.indexOf(loserPlayerId);
        if (loser < 0) {
            throw new IllegalArgumentException("이 판의 참가자가 아닙니다.");
        }
        if (first >= 0) revealedByPlayerIds[first] = null;
        if (second >= 0) revealedByPlayerIds[second] = null;
        first = second = -1;
        hideAt = null;
        pausedAt = null;
        forfeitWinner = 1 - loser;
    }

    @Override
    public boolean finished() {
        return remainingPairs == 0 || forfeitWinner >= 0;
    }

    @Override
    public MemoryState snapshot() {
        List<Card> cards = new ArrayList<>();
        for (int i = 0; i < deck.size(); i++) {
            // 응답을 만드는 이 지점에서 숨겨 클라이언트나 전송 방식에 관계없이 비노출을 보장합니다.
            String fruit = matched[i] || i == first || i == second ? deck.get(i) : null;
            cards.add(new Card(i, fruit, matched[i], revealedByPlayerIds[i]));
        }
        // 기권으로 끝났으면 점수와 관계없이 기권하지 않은 사람이 승자입니다.
        String winner = null;
        if (forfeitWinner >= 0) {
            winner = playerIds.get(forfeitWinner);
        } else if (finished() && scores[0] != scores[1]) {
            winner = playerIds.get(scores[0] > scores[1] ? 0 : 1);
        }
        return new MemoryState(
            List.copyOf(cards),
            List.of(new Score(playerIds.get(0), scores[0]), new Score(playerIds.get(1), scores[1])),
            playerIds.get(startingPlayer),
            // 점프 업·스택 타워와 같이 끝난 판에는 차례가 없으므로 null을 보냅니다.
            finished() ? null : currentPlayerId(),
            remainingPairs,
            resolving(),
            finished(),
            winner
        );
    }
}
