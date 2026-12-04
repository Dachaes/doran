package com.example.backend.room.forfeit;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.game.GameType;
import com.example.backend.room.RoomDtos.*;
import com.example.backend.room.RoomException;
import com.example.backend.room.RoomService;
import com.example.backend.room.RoomTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

// 기권은 모든 게임에서 같은 경로(RoomService.forfeit)로 처리합니다.
// 기권한 사람이 지고, 방이 정상 종료와 같은 finished가 되어 재대결로 이어지는지 확인합니다.
class RoomForfeitTests {

    private final RoomService rooms = new RoomService();

    // 모든 게임에서 기권하면 판이 끝나고 상대가 승자가 되며, 두 사람이 동의하면 새 판이 시작됩니다.
    @ParameterizedTest
    @EnumSource(GameType.class)
    void forfeitEndsEveryGameAndLeadsToRematch(GameType type) {
        Admission host = rooms.create("host", type.id());
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        connect(code, host, guest);

        RoomView ended = rooms.forfeit(code, gameType, guest.token(), new ForfeitRequest(1));
        assertEquals("finished", ended.status());
        assertEquals(guest.playerId(), ended.forfeitPlayerId());
        assertGameFinished(ended, host.playerId());
        // 소켓으로 받는 상태도 같은 결과여야 합니다.
        assertEquals(ended.revision(), rooms.state(code, gameType, host.token()).revision());

        // 이미 끝난 판은 다시 기권할 수 없습니다.
        assertError("NOT_PLAYING", () ->
            rooms.forfeit(code, gameType, host.token(), new ForfeitRequest(1))
        );

        // 기존 재대결 흐름을 그대로 씁니다. 새 판에는 기권 기록이 남지 않습니다.
        rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        RoomView next = rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        assertEquals("playing", next.status());
        assertEquals(2, next.gameNumber());
        assertNull(next.forfeitPlayerId());
    }

    @Test
    void forfeitRequiresAuthenticatedPlayerCurrentGameAndPlayingRoom() {
        Admission host = rooms.create("host", "othello");
        String code = host.room().code();
        String gameType = host.room().gameType();
        assertError("INVALID_SESSION", () ->
            rooms.forfeit(code, gameType, host.playerId(), new ForfeitRequest(1))
        );
        for (ForfeitRequest input : new ForfeitRequest[] {
            null,
            new ForfeitRequest(null),
            new ForfeitRequest(0),
        }) {
            assertError("INVALID_FORFEIT", () ->
                rooms.forfeit(code, gameType, host.token(), input)
            );
        }
        // 대기실에서는 기권할 판이 없습니다.
        assertError("NOT_PLAYING", () ->
            rooms.forfeit(code, gameType, host.token(), new ForfeitRequest(1))
        );
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        // 지난 판이나 아직 오지 않은 판 번호로 보낸 기권은 거절합니다.
        assertError("STALE_GAME", () ->
            rooms.forfeit(code, gameType, guest.token(), new ForfeitRequest(2))
        );
        assertEquals("playing", rooms.state(code, gameType, host.token()).status());
    }

    // 기권은 요청한 사람에게만 불리하므로 상대 연결이 끊겨 있어도 받습니다. 착수는 그대로 막힙니다.
    @Test
    void forfeitIsAllowedWhileOpponentIsDisconnected() {
        Admission host = rooms.create("host", "omok");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        RoomView ended = rooms.forfeit(code, gameType, host.token(), new ForfeitRequest(1));
        assertEquals("finished", ended.status());
        assertEquals(host.playerId(), ended.forfeitPlayerId());
        // 방장은 흑이므로 백이 이깁니다. 다섯 돌을 이은 것이 아니므로 승리한 줄은 비어 있습니다.
        assertEquals("white", ended.omok().winner());
        assertTrue(ended.omok().winningLine().isEmpty());
        assertError("NOT_PLAYING", () ->
            rooms.move(code, gameType, guest.token(), new MoveRequest(7, 7, ended.revision()))
        );
    }

    // 기권 뒤 방이 닫혀도 마지막 결과 화면에서 기권 여부를 볼 수 있도록 기록을 남깁니다.
    @Test
    void closedRoomKeepsForfeitResult() {
        Admission host = rooms.create("host", "connect-four");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        rooms.forfeit(code, gameType, guest.token(), new ForfeitRequest(1));
        rooms.leave(code, gameType, host.token());
        RoomView closed = rooms.state(code, gameType, guest.token());
        assertEquals("closed", closed.status());
        assertEquals(guest.playerId(), closed.forfeitPlayerId());
        assertEquals("black", closed.connectFour().winner());
    }

    // 시간·연결을 쓰는 게임이 실제로 시작되도록 두 사람의 연결을 등록합니다.
    private void connect(String code, Admission host, Admission guest) {
        rooms.subscribe(code, host.room().gameType(), host.token(), ignored -> {});
        rooms.subscribe(code, host.room().gameType(), guest.token(), ignored -> {});
    }

    // 게임별 상태 필드에서 종료와 승자를 확인합니다. 방장(winnerId)은 첫 판에서 흑입니다.
    private static void assertGameFinished(RoomView view, String winnerId) {
        switch (GameType.fromId(view.gameType())) {
            case OTHELLO -> {
                // 오델로는 오목·커넥트 4처럼 돌 색으로 승자를 나타냅니다. 첫 판의 방장은 흑입니다.
                assertEquals("finished", view.othello().status());
                assertEquals("black", view.othello().winner());
                assertNull(view.othello().currentTurn());
                assertNull(view.othello().passedPlayer());
            }
            case MOLE -> {
                assertTrue(view.mole().finished());
                assertEquals(winnerId, view.mole().winnerPlayerId());
                assertNull(view.mole().pausedAt());
                assertTrue(
                    view
                        .mole()
                        .holes()
                        .stream()
                        .allMatch(hole -> hole == null)
                );
            }
            case BELL -> {
                assertTrue(view.bell().finished());
                assertEquals(winnerId, view.bell().winnerPlayerId());
            }
            case PONG -> {
                assertTrue(view.pong().finished());
                assertEquals(winnerId, view.pong().winnerPlayerId());
            }
            case MEMORY -> {
                assertTrue(view.memory().finished());
                assertFalse(view.memory().resolving());
                assertEquals(winnerId, view.memory().winnerPlayerId());
                // 기권으로 끝나도 짝을 찾지 못한 카드의 과일은 공개하지 않습니다.
                assertTrue(
                    view
                        .memory()
                        .cards()
                        .stream()
                        .allMatch(card -> card.matched() || card.fruitId() == null)
                );
            }
            case OMOK -> {
                assertEquals("finished", view.omok().status());
                assertEquals("black", view.omok().winner());
                assertTrue(view.omok().winningLine().isEmpty());
            }
            case SNAKE -> {
                assertTrue(view.snake().finished());
                assertFalse(view.snake().draw());
                assertEquals(winnerId, view.snake().winnerPlayerId());
                // 기권한 사람의 뱀만 쓰러진 것으로 표시합니다.
                assertTrue(
                    view
                        .snake()
                        .snakes()
                        .stream()
                        .allMatch(snake -> snake.alive() == snake.playerId().equals(winnerId))
                );
            }
            case CONNECT_FOUR -> {
                assertEquals("finished", view.connectFour().status());
                assertNull(view.connectFour().currentTurn());
                assertEquals("black", view.connectFour().winner());
                assertTrue(view.connectFour().winningLine().isEmpty());
            }
            case JUMP_UP -> {
                assertTrue(view.jumpUp().finished());
                assertEquals("forfeit", view.jumpUp().endReason());
                assertEquals(winnerId, view.jumpUp().winnerPlayerId());
                assertNull(view.jumpUp().currentPlayerId());
            }
            case STACK_TOWER -> {
                assertTrue(view.stackTower().finished());
                assertEquals("forfeit", view.stackTower().endReason());
                assertEquals(winnerId, view.stackTower().winnerPlayerId());
                assertNull(view.stackTower().currentPlayerId());
                assertNull(view.stackTower().moving());
            }
            // 새 게임을 추가하면 이 테스트에 기권 결과 확인도 함께 추가해야 합니다.
            default -> fail("기권 결과를 확인하지 않은 게임입니다: " + view.gameType());
        }
    }

    private void assertError(String code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(RoomException.class, action).code());
    }
}
