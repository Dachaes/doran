package com.example.backend.game;

import com.example.backend.bell.BellMatch;
import com.example.backend.connectfour.ConnectFourMatch;
import com.example.backend.memory.MemoryMatch;
import com.example.backend.mole.MoleMatch;
import com.example.backend.omok.OmokMatch;
import com.example.backend.othello.OthelloMatch;
import com.example.backend.pong.PongMatch;
import com.example.backend.snake.SnakeMatch;
import java.util.List;
import java.util.random.RandomGenerator;

// URL의 게임 이름과 한 판 생성 방법을 한곳에 모읍니다. 선언 순서는 개발 순서입니다.
public enum GameType {
    OTHELLO("othello"),
    MOLE("whack-a-mole"),
    BELL("timing-bell"),
    PONG("pong"),
    MEMORY("card-match"),
    OMOK("omok"),
    SNAKE("snake"),
    CONNECT_FOUR("connect-four");

    private final String id;

    GameType(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    // 외부 문자열을 내부 종류로 바꿉니다. HTTP 오류로 바꾸는 일은 방 서비스가 담당합니다.
    public static GameType fromId(String id) {
        for (GameType type : values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        throw new IllegalArgumentException("지원하지 않는 게임입니다.");
    }

    // 첫 입장과 재대결 모두 같은 생성 경로를 거쳐 초기 상태가 달라지지 않게 합니다.
    public GameMatch<?> createMatch(List<String> playerIds, RandomGenerator random) {
        return createMatch(playerIds, random, null);
    }

    public GameMatch<?> createMatch(
        List<String> playerIds,
        RandomGenerator random,
        GameMatch<?> previous
    ) {
        return switch (this) {
            case OTHELLO -> new OthelloMatch();
            case MOLE -> new MoleMatch(playerIds, random);
            case BELL -> new BellMatch(playerIds, random);
            case PONG -> new PongMatch(playerIds);
            case MEMORY -> previous instanceof MemoryMatch match
                ? match.rematch(random)
                : new MemoryMatch(playerIds, random);
            // 재대결도 새 판을 만들어 쌍삼 규칙을 기본값(금지)으로 되돌립니다.
            case OMOK -> new OmokMatch();
            // 재대결도 출발 위치·점수를 초기화한 새 판이며 첫 먹이는 다시 무작위로 놓습니다.
            case SNAKE -> new SnakeMatch(playerIds, random);
            // 재대결도 빈 판에서 시작합니다. 선공 교대는 방 서비스가 흑백을 바꿔 처리합니다.
            case CONNECT_FOUR -> new ConnectFourMatch();
        };
    }
}
