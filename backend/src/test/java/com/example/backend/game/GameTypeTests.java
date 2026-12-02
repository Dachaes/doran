package com.example.backend.game;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

// GameType의 표시와 실제 판 구현이 어긋나지 않는지 확인합니다.
class GameTypeTests {

    @Test
    // turnBoard가 true인 게임만 착수 주소(/moves)를 쓰므로 판이 TurnBoardMatch를 구현해야 합니다.
    // 새 턴제 판 게임을 추가하면서 둘 중 하나를 빠뜨리면 이 테스트가 실패합니다.
    void turnBoardGamesCreateTurnBoardMatches() {
        for (GameType type : GameType.values()) {
            GameMatch<?> match = type.createMatch(List.of("one", "two"), new Random(1), null);
            assertEquals(type.turnBoard(), match instanceof TurnBoardMatch<?>, type.id());
        }
    }

    @Test
    // URL의 게임 이름으로 종류를 찾고, 모르는 이름은 거절합니다.
    void idsRoundTripAndUnknownIdsAreRejected() {
        for (GameType type : GameType.values()) {
            assertEquals(type, GameType.fromId(type.id()));
        }
        assertThrows(IllegalArgumentException.class, () -> GameType.fromId("unknown"));
        assertThrows(IllegalArgumentException.class, () -> GameType.fromId(null));
    }
}
