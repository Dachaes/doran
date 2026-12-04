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

// 오목 방의 착수·쌍삼 옵션·재대결 흐름을 서비스 단위로 검증합니다. 규칙 자체는 OmokRulesTests가 맡습니다.
class OmokRoomTests {

    private final MutableClock clock = new MutableClock();
    private final RoomService rooms = new RoomService(
        clock,
        new RoomUpdates(),
        RecoveryPolicy.DEFAULT
    );
    private final Admission host = rooms.create("host", "omok");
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

    // 현재 흑 참가자의 토큰입니다. 재대결 후에는 흑백이 바뀌므로 매번 상태에서 찾습니다.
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

    private RoomView option(String token, Boolean allow, Integer gameNumber) {
        return rooms.omokOptions(code, gameType, token, new OmokOptionsRequest(allow, gameNumber));
    }

    private RoomView move(String color, int row, int col) {
        return rooms.move(
            code,
            gameType,
            tokenOf(color),
            new MoveRequest(row, col, state().revision())
        );
    }

    private String errorCode(Runnable action) {
        return assertThrows(RoomException.class, action::run).code();
    }

    @Test
    void joiningStartsWithOnlyOmokStateHostBlackAndDoubleThreeForbidden() {
        assertNull(host.room().omok());
        RoomView started = guest.room();
        assertEquals("playing", started.status());
        assertEquals("omok", started.gameType());
        assertNotNull(started.omok());
        assertNull(started.othello());
        assertEquals(15, started.omok().board().length);
        assertEquals("black", started.omok().currentTurn());
        assertFalse(started.omok().allowDoubleThree());
        assertEquals("black", started.players().getFirst().color());
        assertEquals("white", started.players().getLast().color());
    }

    @Test
    void onlyBlackCanChangeTheOptionBeforeTheFirstMoveAndRepeatsDoNotBumpRevision() {
        connect();
        assertEquals("NOT_FIRST_PLAYER", errorCode(() -> option(guest.token(), true, 1)));
        int revision = state().revision();
        RoomView changed = option(host.token(), true, 1);
        assertTrue(changed.omok().allowDoubleThree());
        assertEquals(revision + 1, changed.revision());
        // 상대에게도 같은 값이 실시간으로 전달됩니다.
        assertTrue(frames.getLast().omok().allowDoubleThree());
        int frameCount = frames.size();
        RoomView repeated = option(host.token(), true, 1);
        assertEquals(changed.revision(), repeated.revision());
        assertEquals(frameCount, frames.size());
        assertFalse(option(host.token(), false, 1).omok().allowDoubleThree());

        // 첫 수 이후에는 흑이라도 규칙을 바꿀 수 없고, 마지막 값이 그 판의 규칙으로 확정됩니다.
        option(host.token(), true, 1);
        RoomView first = move("black", 7, 7);
        assertTrue(first.omok().allowDoubleThree());
        assertEquals("GAME_STARTED", errorCode(() -> option(host.token(), false, 1)));
        assertTrue(state().omok().allowDoubleThree());
    }

    @Test
    void optionRequestsValidateInputGameNumberConnectionAndGameType() {
        Runnable disconnect = connect();
        for (var invalid : new Runnable[] {
            () -> rooms.omokOptions(code, gameType, host.token(), null),
            () -> option(host.token(), null, 1),
            () -> option(host.token(), true, null),
            () -> option(host.token(), true, 0),
        }) {
            assertEquals("INVALID_OPTION", errorCode(invalid));
        }
        assertEquals("STALE_GAME", errorCode(() -> option(host.token(), true, 2)));
        assertEquals("INVALID_SESSION", errorCode(() -> option("wrong", true, 1)));
        disconnect.run();
        assertEquals("PLAYER_DISCONNECTED", errorCode(() -> option(host.token(), true, 1)));
        assertFalse(state().omok().allowDoubleThree());

        var othello = rooms.create("other", "othello");
        assertEquals(
            "WRONG_GAME",
            assertThrows(RoomException.class, () ->
                rooms.omokOptions(
                    othello.room().code(),
                    othello.room().gameType(),
                    othello.token(),
                    new OmokOptionsRequest(true, 1)
                )
            ).code()
        );
        // 오목 방에서는 다른 게임의 입력을 받지 않습니다.
        assertEquals(
            "WRONG_GAME",
            errorCode(() ->
                rooms.selectCard(code, gameType, host.token(), new CardRequest(0, 1, 0))
            )
        );
    }

    @Test
    void movesCheckTurnRevisionAndForbiddenDoubleThree() {
        connect();
        assertEquals(
            "NOT_YOUR_TURN",
            errorCode(() ->
                rooms.move(code, gameType, guest.token(), new MoveRequest(7, 7, state().revision()))
            )
        );
        // 판이 시작되기 전(대기실)의 버전과 서버가 보낸 적 없는 미래 버전은 오래된 입력입니다.
        assertEquals(
            "STALE_ROOM",
            errorCode(() ->
                rooms.move(
                    code,
                    gameType,
                    host.token(),
                    new MoveRequest(7, 7, guest.room().revision() - 1)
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
                    new MoveRequest(7, 7, state().revision() + 1)
                )
            )
        );
        // 흑: (7,5) (7,6) (5,7) (6,7)을 만든 뒤 (7,7)은 쌍삼입니다. 백은 멀리 둡니다.
        move("black", 7, 5);
        move("white", 0, 0);
        move("black", 7, 6);
        move("white", 0, 2);
        move("black", 5, 7);
        move("white", 0, 4);
        move("black", 6, 7);
        move("white", 0, 6);
        RoomView before = state();
        var exception = assertThrows(RoomException.class, () -> move("black", 7, 7));
        assertEquals("INVALID_MOVE", exception.code());
        assertEquals("쌍삼 자리에는 둘 수 없어요.", exception.getMessage());
        assertEquals(before.revision(), state().revision());
        assertNull(state().omok().board()[7][7]);
        assertEquals("INVALID_MOVE", errorCode(() -> move("black", 0, 0)));
    }

    @Test
    void fiveFinishesTheGameAndRematchSwapsColorsAndResetsTheOption() {
        connect();
        option(host.token(), true, 1);
        for (int col = 0; col < 4; col++) {
            move("black", 7, col);
            move("white", 8, col);
        }
        RoomView finished = move("black", 7, 4);
        assertEquals("finished", finished.status());
        assertEquals("black", finished.omok().winner());
        assertEquals(5, finished.omok().winningLine().size());
        assertEquals(
            "NOT_PLAYING",
            errorCode(() ->
                rooms.move(
                    code,
                    gameType,
                    guest.token(),
                    new MoveRequest(9, 9, finished.revision())
                )
            )
        );

        rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        RoomView next = rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        assertEquals("playing", next.status());
        assertEquals(2, next.gameNumber());
        assertFalse(next.omok().allowDoubleThree());
        assertEquals(0, next.omok().moveCount());
        assertEquals("black", next.omok().currentTurn());
        // 방장(첫 판 흑)은 백이 되고, 새 흑인 손님이 규칙을 다시 고릅니다.
        String hostColor = next
            .players()
            .stream()
            .filter(player -> player.playerId().equals(host.playerId()))
            .findFirst()
            .orElseThrow()
            .color();
        assertEquals("white", hostColor);
        assertEquals("STALE_GAME", errorCode(() -> option(guest.token(), true, 1)));
        assertEquals("NOT_FIRST_PLAYER", errorCode(() -> option(host.token(), true, 2)));
        assertTrue(option(guest.token(), true, 2).omok().allowDoubleThree());
        assertEquals(
            "NOT_YOUR_TURN",
            errorCode(() ->
                rooms.move(code, gameType, host.token(), new MoveRequest(7, 7, state().revision()))
            )
        );
    }

    // 실제로 기다리지 않고 연결 복귀와 만료의 경계 시각을 재현합니다.
    private static class MutableClock extends Clock {

        Instant now = Instant.parse("2026-12-01T00:00:00Z");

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
