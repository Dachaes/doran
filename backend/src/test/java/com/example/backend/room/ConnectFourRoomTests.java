package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.room.RoomDtos.*;
import com.example.backend.room.realtime.RoomUpdates;
import com.example.backend.room.recovery.RecoveryPolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

// 커넥트 4 방의 착수·차례·재대결 흐름을 서비스 단위로 검증합니다. 규칙 자체는 ConnectFourRulesTests가 맡습니다.
class ConnectFourRoomTests {

    private final MutableClock clock = new MutableClock();
    private final RoomService rooms = new RoomService(
        clock,
        new RoomUpdates(),
        RecoveryPolicy.DEFAULT
    );
    private final Admission host = rooms.create("host", "connect-four");
    private final String code = host.room().code();
    private final String gameType = host.room().gameType();
    private final Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
    private final List<RoomView> frames = new ArrayList<>();

    // 두 참가자를 실시간 연결 상태로 만듭니다. 반환값은 손님 연결을 끊는 함수입니다.
    private Runnable connect() {
        rooms.subscribe(code, gameType, host.token(), frames::add);
        return rooms.subscribe(code, gameType, guest.token(), ignored -> {});
    }

    private RoomView state() {
        return rooms.state(code, gameType, host.token());
    }

    // 해당 색 참가자의 토큰입니다. 재대결 후에는 흑백이 바뀌므로 매번 상태에서 찾습니다.
    private String tokenOf(String color) {
        String playerId = state()
            .players()
            .stream()
            .filter(player -> player.color().equals(color))
            .findFirst()
            .orElseThrow()
            .playerId();
        return playerId.equals(host.playerId()) ? host.token() : guest.token();
    }

    // 커넥트 4는 열만 보냅니다. row는 null이어도 됩니다.
    private RoomView drop(String color, int col) {
        return rooms.move(
            code,
            gameType,
            tokenOf(color),
            new MoveRequest(null, col, state().revision())
        );
    }

    private String errorCode(Runnable action) {
        return assertThrows(RoomException.class, action::run).code();
    }

    @Test
    void startingCreatesOnlyConnectFourStateWithHostAsFirstPlayer() {
        assertNull(host.room().connectFour());
        RoomView started = guest.room();
        assertEquals("playing", started.status());
        assertEquals("connect-four", started.gameType());
        assertNotNull(started.connectFour());
        assertNull(started.othello());
        assertNull(started.omok());
        assertEquals(6, started.connectFour().board().length);
        assertEquals(7, started.connectFour().board()[0].length);
        assertEquals("black", started.connectFour().currentTurn());
        assertEquals("black", started.players().getFirst().color());
        assertEquals("white", started.players().getLast().color());
    }

    @Test
    void dropsLandOnTheBottomAndBothPlayersReceiveTheSameBoard() {
        connect();
        RoomView first = drop("black", 3);
        assertEquals("black", first.connectFour().board()[5][3]);
        assertEquals(5, first.connectFour().lastMove().row());
        assertEquals("white", first.connectFour().currentTurn());
        // 클라이언트가 row를 보내도 서버가 착지 행을 정합니다.
        RoomView second = rooms.move(
            code,
            gameType,
            tokenOf("white"),
            new MoveRequest(0, 3, state().revision())
        );
        assertEquals("white", second.connectFour().board()[4][3]);
        assertNull(second.connectFour().board()[0][3]);
        assertEquals(second.revision(), frames.getLast().revision());
        assertEquals("white", frames.getLast().connectFour().board()[4][3]);
    }

    @Test
    void movesCheckTurnRevisionInputConnectionAndFullColumns() {
        Runnable disconnect = connect();
        assertEquals(
            "NOT_YOUR_TURN",
            errorCode(() ->
                rooms.move(
                    code,
                    gameType,
                    guest.token(),
                    new MoveRequest(null, 0, state().revision())
                )
            )
        );
        // 판이 시작되기 전(대기실)의 버전과 서버가 보낸 적 없는 미래 버전은 오래된 입력입니다.
        // 연결로만 오른 버전은 판이 그대로이므로 받습니다(RoomServiceTests.presenceOnlyUpdatesDoNotMakeMovesStale).
        assertEquals(
            "STALE_ROOM",
            errorCode(() ->
                rooms.move(
                    code,
                    gameType,
                    host.token(),
                    new MoveRequest(null, 0, guest.room().revision() - 1)
                )
            )
        );
        assertEquals(
            "STALE_ROOM",
            errorCode(() ->
                rooms.move(
                    code,
                    gameType,
                    host.token(),
                    new MoveRequest(null, 0, state().revision() + 1)
                )
            )
        );
        for (var invalid : new Runnable[] {
            () -> rooms.move(code, gameType, host.token(), null),
            () ->
                rooms.move(
                    code,
                    gameType,
                    host.token(),
                    new MoveRequest(null, null, state().revision())
                ),
            () -> rooms.move(code, gameType, host.token(), new MoveRequest(null, 0, null)),
            () ->
                rooms.move(
                    code,
                    gameType,
                    host.token(),
                    new MoveRequest(null, 7, state().revision())
                ),
        }) {
            assertEquals("INVALID_MOVE", errorCode(invalid));
        }

        // 0열을 여섯 칸 모두 채웁니다. 흑백이 번갈아 쌓이므로 세로 네 개가 되지 않습니다.
        for (int i = 0; i < 3; i++) {
            drop("black", 0);
            drop("white", 0);
        }
        RoomView before = state();
        var exception = assertThrows(RoomException.class, () -> drop("black", 0));
        assertEquals("INVALID_MOVE", exception.code());
        assertEquals("가득 찬 열에는 둘 수 없어요.", exception.getMessage());
        assertEquals(before.revision(), state().revision());

        // 상대 연결이 끊기면 내 차례여도 둘 수 없습니다.
        disconnect.run();
        assertEquals("PLAYER_DISCONNECTED", errorCode(() -> drop("black", 1)));
        assertNull(state().connectFour().board()[5][1]);
        assertEquals(6, state().connectFour().moveCount());
    }

    @Test
    void otherGameInputsAreRejectedInAConnectFourRoom() {
        connect();
        assertEquals(
            "WRONG_GAME",
            errorCode(() ->
                rooms.selectCard(code, gameType, host.token(), new CardRequest(0, 1, 0))
            )
        );
        assertEquals(
            "WRONG_GAME",
            errorCode(() ->
                rooms.omokOptions(code, gameType, host.token(), new OmokOptionsRequest(true, 1))
            )
        );
    }

    @Test
    void fourInARowFinishesTheGameAndRematchSwapsColors() {
        connect();
        // 흑은 맨 아래 0~2열, 백은 그 위에 쌓아 흑이 3열에서 가로 네 개를 완성합니다.
        for (int col = 0; col < 3; col++) {
            drop("black", col);
            drop("white", col);
        }
        RoomView finished = drop("black", 3);
        assertEquals("finished", finished.status());
        assertEquals("black", finished.connectFour().winner());
        assertNull(finished.connectFour().currentTurn());
        assertEquals(4, finished.connectFour().winningLine().size());
        assertEquals(
            "NOT_PLAYING",
            errorCode(() ->
                rooms.move(
                    code,
                    gameType,
                    guest.token(),
                    new MoveRequest(null, 4, finished.revision())
                )
            )
        );

        rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        RoomView next = rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        assertEquals("playing", next.status());
        assertEquals(2, next.gameNumber());
        assertEquals(0, next.connectFour().moveCount());
        assertEquals("black", next.connectFour().currentTurn());
        assertNull(next.connectFour().board()[5][0]);
        // 방장(첫 판 선공)은 백이 되고, 손님이 새 판의 선공입니다.
        String hostColor = next
            .players()
            .stream()
            .filter(player -> player.playerId().equals(host.playerId()))
            .findFirst()
            .orElseThrow()
            .color();
        assertEquals("white", hostColor);
        assertEquals(
            "NOT_YOUR_TURN",
            errorCode(() ->
                rooms.move(
                    code,
                    gameType,
                    host.token(),
                    new MoveRequest(null, 0, state().revision())
                )
            )
        );
        assertEquals("black", drop("black", 0).connectFour().board()[5][0]);
    }

    // 실제로 기다리지 않고 연결 복귀와 만료의 경계 시각을 재현합니다.
    private static class MutableClock extends Clock {

        Instant now = Instant.parse("2026-12-02T00:00:00Z");

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId zone) {
            return this;
        }

        public Instant instant() {
            return now;
        }
    }
}
