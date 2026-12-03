package com.example.backend.game;

import com.example.backend.bell.BellMatch;
import com.example.backend.cakestack.CakeStackMatch;
import com.example.backend.connectfour.ConnectFourMatch;
import com.example.backend.jumptower.JumpTowerMatch;
import com.example.backend.memory.MemoryMatch;
import com.example.backend.mole.MoleMatch;
import com.example.backend.omok.OmokMatch;
import com.example.backend.othello.OthelloMatch;
import com.example.backend.pong.PongMatch;
import com.example.backend.snake.SnakeMatch;
import java.util.List;
import java.util.random.RandomGenerator;

// URL의 게임 이름과 한 판 생성 방법을 한곳에 모읍니다. 선언 순서는 개발 순서입니다.
// 두 번째 값(turnBoard)은 흑·백이 번갈아 두는 판 게임인지입니다. true인 게임은
// 착수 주소(/moves)를 함께 쓰고, 재대결 때 흑백을 바꿔 선공을 교대하며, 판이 TurnBoardMatch를 구현해야 합니다.
public enum GameType {
    OTHELLO("othello", true),
    MOLE("whack-a-mole", false),
    BELL("timing-bell", false),
    PONG("pong", false),
    MEMORY("card-match", false),
    OMOK("omok", true),
    SNAKE("snake", false),
    CONNECT_FOUR("connect-four", true),
    // 캐릭터 하나를 번갈아 조작하지만 판 위에 돌을 두는 게임이 아니므로 착수 주소(/moves)를 쓰지 않습니다.
    JUMP_TOWER("jump-tower", false),
    // 층을 번갈아 떨어뜨려 쌓는 게임입니다. 판 위에 돌을 두지 않으므로 착수 주소(/moves)를 쓰지 않습니다.
    CAKE_STACK("cake-stack", false);

    private final String id;
    private final boolean turnBoard;

    GameType(String id, boolean turnBoard) {
        this.id = id;
        this.turnBoard = turnBoard;
    }

    public String id() {
        return id;
    }

    public boolean turnBoard() {
        return turnBoard;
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

    // 첫 판과 재대결 모두 같은 생성 경로를 거쳐 초기 상태가 달라지지 않게 합니다.
    // previous는 직전 판입니다. 첫 판은 null이며, 카드 짝 맞추기처럼 직전 판의 선공을 이어받는 게임만 사용합니다.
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
            // 재대결은 직전 판의 2P가 먼저 뛰고, 발판 시드를 새로 뽑아 다른 배치로 시작합니다.
            case JUMP_TOWER -> previous instanceof JumpTowerMatch match
                ? match.rematch(random)
                : new JumpTowerMatch(playerIds, random);
            // 재대결은 직전 판의 2P가 먼저 쌓는 새 판입니다. 층의 움직임은 시간으로만 정해 난수를 쓰지 않습니다.
            case CAKE_STACK -> previous instanceof CakeStackMatch match
                ? match.rematch()
                : new CakeStackMatch(playerIds);
        };
    }
}
