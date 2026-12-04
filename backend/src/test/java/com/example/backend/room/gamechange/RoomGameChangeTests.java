package com.example.backend.room.gamechange;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.room.RoomDtos.*;
import com.example.backend.room.RoomException;
import com.example.backend.room.RoomService;
import com.example.backend.room.RoomTestSupport;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

// 게임 변경(주도권 잡기·취소·확인)과 재대결 거절이 끝난 판의 재대결 흐름과 섞이지 않는지 검증합니다.
// 판은 기권으로 빠르게 끝내고, 연결 여부는 구독 등록/해제로 흉내 냅니다.
class RoomGameChangeTests {

    private final RoomService rooms = new RoomService();
    private final Admission host = rooms.create("host", "othello");
    private final String code = host.room().code();
    private final String gameType = host.room().gameType();
    private Admission guest;
    // 순수 서비스 테스트에서 실제 소켓 대신 연결 수명을 등록합니다. run()을 부르면 연결이 끊깁니다.
    private Runnable hostConnection;

    @BeforeEach
    void startAndFinishFirstGame() {
        guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        hostConnection = rooms.subscribe(code, gameType, host.token(), ignored -> {});
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        rooms.forfeit(code, gameType, guest.token(), new ForfeitRequest(1));
    }

    @Test
    void firstChooserWinsAndBlocksRematchUntilCancelled() {
        RoomView choosing = choose(host, true);
        assertEquals(host.playerId(), choosing.gameChooserPlayerId());
        assertEquals("finished", choosing.status());
        // 같은 사람의 재전송은 버전을 올리지 않습니다.
        assertEquals(choosing.revision(), choose(host, true).revision());
        assertError("GAME_CHANGE_IN_PROGRESS", () -> choose(guest, true));
        assertError("GAME_CHANGE_IN_PROGRESS", () ->
            rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true))
        );
        assertError("GAME_CHANGE_IN_PROGRESS", () ->
            rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true))
        );
        assertError("NOT_GAME_CHOOSER", () -> confirm(guest, "omok"));
        // 고르지 않는 사람의 취소는 아무것도 바꾸지 않습니다.
        assertEquals(choosing.revision(), choose(guest, false).revision());
        RoomView cancelled = choose(host, false);
        assertNull(cancelled.gameChooserPlayerId());
        assertEquals("othello", cancelled.gameType());
        assertEquals(choosing.revision() + 1, cancelled.revision());
        // 취소한 뒤에는 상대가 주도권을 잡을 수 있습니다.
        assertEquals(guest.playerId(), choose(guest, true).gameChooserPlayerId());
    }

    @Test
    void simultaneousChoosingLetsExactlyOnePlayerChoose() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            List<Callable<Boolean>> presses = List.of(
                () -> pressGameChange(barrier, host),
                () -> pressGameChange(barrier, guest)
            );
            long accepted = 0;
            for (var press : executor.invokeAll(presses)) if (press.get()) accepted++;
            assertEquals(1, accepted);
        }
        assertNotNull(rooms.state(code, gameType, host.token()).gameChooserPlayerId());
    }

    @Test
    void pendingRematchBlocksGameChangeAndCanBeDeclined() {
        rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        assertError("REMATCH_PENDING", () -> choose(host, true));
        assertError("REMATCH_PENDING", () -> choose(guest, true));

        RoomView declined = rooms.declineRematch(
            code,
            gameType,
            guest.token(),
            new RematchDeclineRequest(1)
        );
        assertTrue(declined.rematchReadyPlayerIds().isEmpty());
        assertEquals(guest.playerId(), declined.rematchDeclinedPlayerId());
        assertEquals("finished", declined.status());
        // 지울 요청이 없으면 다시 거절해도 바뀌지 않습니다. 자기 요청은 거절로 지워지지 않습니다.
        assertEquals(
            declined.revision(),
            rooms
                .declineRematch(code, gameType, guest.token(), new RematchDeclineRequest(1))
                .revision()
        );
        rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        assertEquals(
            List.of(guest.playerId()),
            rooms
                .declineRematch(code, gameType, guest.token(), new RematchDeclineRequest(1))
                .rematchReadyPlayerIds()
        );
        // 새 요청이 들어오면 지난 거절 안내는 사라집니다.
        assertNull(rooms.state(code, gameType, host.token()).rematchDeclinedPlayerId());
        rooms.declineRematch(code, gameType, host.token(), new RematchDeclineRequest(1));
        assertEquals(
            host.playerId(),
            rooms.state(code, gameType, host.token()).rematchDeclinedPlayerId()
        );
        // 요청이 모두 정리되면 게임 변경을 시작할 수 있고, 거절 안내도 비웁니다.
        RoomView choosing = choose(guest, true);
        assertEquals(guest.playerId(), choosing.gameChooserPlayerId());
        assertNull(choosing.rematchDeclinedPlayerId());
        assertError("INVALID_REMATCH", () ->
            rooms.declineRematch(code, gameType, host.token(), new RematchDeclineRequest(null))
        );
    }

    @Test
    void confirmTurnsTheSameRoomIntoTheNewGamesWaitingRoom() {
        // 재대결로 흑백이 바뀐 뒤 게임을 바꾸면 색이 처음(방장 흑)으로 돌아와야 합니다.
        rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        rooms.forfeit(code, gameType, host.token(), new ForfeitRequest(2));
        assertEquals(
            "white",
            rooms.state(code, gameType, host.token()).players().getFirst().color()
        );

        choose(guest, true);
        assertError("SAME_GAME", () -> confirm(guest, "othello"));
        assertError("INVALID_GAME", () -> confirm(guest, "chess"));
        assertError("INVALID_GAME", () -> confirm(guest, null));
        RoomView changed = confirm(guest, "omok");
        assertEquals(code, changed.code());
        assertEquals("omok", changed.gameType());
        assertEquals("waiting", changed.status());
        assertEquals(3, changed.gameNumber());
        assertNull(changed.othello());
        assertNull(changed.omok());
        assertNull(changed.gameChooserPlayerId());
        assertNull(changed.forfeitPlayerId());
        assertTrue(changed.rematchReadyPlayerIds().isEmpty());
        assertTrue(changed.readyPlayerIds().isEmpty());
        assertEquals(host.playerId(), changed.players().getFirst().playerId());
        assertEquals("black", changed.players().getFirst().color());
        assertEquals("white", changed.players().get(1).color());

        // 같은 코드·토큰으로 새 게임 주소만 통과하고, 지난 게임 화면의 늦은 요청은 거절됩니다.
        assertDoesNotThrow(() -> rooms.state(code, "omok", host.token()));
        assertError("GAME_TYPE_MISMATCH", () -> rooms.state(code, "othello", host.token()));
        assertEquals("omok", rooms.preview(code).gameType());
        // 지난 게임 주소로 보낸 요청은 판 번호를 보기 전에 게임 종류에서 거절됩니다.
        assertError("GAME_TYPE_MISMATCH", () ->
            rooms.rematch(code, gameType, host.token(), new RematchRequest(2, true))
        );
        // 새 게임 주소라도 지난 판 번호로 보낸 요청은 STALE_GAME입니다.
        assertError("STALE_GAME", () ->
            rooms.rematch(code, "omok", host.token(), new RematchRequest(2, true))
        );
        assertError("STALE_GAME", () ->
            rooms.confirmGameChange(
                code,
                "omok",
                guest.token(),
                new GameChangeConfirmRequest(2, "snake")
            )
        );

        // 이후는 첫 판과 같은 흐름입니다. 새 게임 주소로 참가자 준비 → 방장 시작.
        rooms.ready(code, "omok", guest.token(), new ReadyRequest(true));
        RoomView started = rooms.start(code, "omok", host.token());
        assertEquals("playing", started.status());
        assertEquals(3, started.gameNumber());
        assertNotNull(started.omok());
        assertNull(started.othello());
    }

    @Test
    // 게임 종류 확인과 실제 처리가 같은 잠금 안에서 일어나므로, 게임이 바뀐 뒤 처리되는 지난 게임 주소의 요청은
    // 새 게임의 대기실에 적용되지 않습니다. 예전에는 확인과 처리 사이에 게임이 바뀌면 퇴장이 대기실 규칙으로 처리될 수 있었습니다.
    void oldGameAddressCannotActOnTheChangedRoom() {
        choose(guest, true);
        confirm(guest, "omok");

        assertError("GAME_TYPE_MISMATCH", () -> rooms.leave(code, gameType, guest.token()));
        assertError("GAME_TYPE_MISMATCH", () ->
            rooms.ready(code, gameType, guest.token(), new ReadyRequest(true))
        );
        assertError("GAME_TYPE_MISMATCH", () -> rooms.start(code, gameType, host.token()));
        // 거절된 요청은 새 대기실을 바꾸지 않았습니다. 두 사람 모두 남아 있고 아무도 준비하지 않았습니다.
        RoomView waiting = rooms.state(code, "omok", host.token());
        assertEquals("waiting", waiting.status());
        assertEquals(2, waiting.players().size());
        assertTrue(waiting.readyPlayerIds().isEmpty());

        // 새 게임 주소로 보낸 퇴장은 대기실 규칙대로 참가자만 내보냅니다.
        rooms.leave(code, "omok", guest.token());
        assertEquals(1, rooms.state(code, "omok", host.token()).players().size());
    }

    @Test
    void chooserDisconnectReleasesTheChoiceAndKeepsTheResult() {
        choose(host, true);
        hostConnection.run();
        RoomView afterDisconnect = rooms.state(code, gameType, guest.token());
        assertNull(afterDisconnect.gameChooserPlayerId());
        assertEquals("finished", afterDisconnect.status());
        assertEquals("othello", afterDisconnect.gameType());
        assertFalse(
            afterDisconnect
                .presence()
                .stream()
                .filter(player -> player.playerId().equals(host.playerId()))
                .findFirst()
                .orElseThrow()
                .connected()
        );
        // 상대가 돌아올 때까지는 누구도 게임 변경이나 재대결을 시작할 수 없습니다.
        assertError("PLAYER_DISCONNECTED", () -> choose(guest, true));
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        assertEquals(host.playerId(), choose(host, true).gameChooserPlayerId());
    }

    @Test
    void gameChangeOnlyWorksOnTheFinishedCurrentGame() {
        assertError("INVALID_GAME_CHANGE", () ->
            rooms.gameChange(code, gameType, host.token(), new GameChangeRequest(1, null))
        );
        assertError("STALE_GAME", () ->
            rooms.gameChange(code, gameType, host.token(), new GameChangeRequest(2, true))
        );
        assertError("INVALID_SESSION", () ->
            rooms.gameChange(code, gameType, host.playerId(), new GameChangeRequest(1, true))
        );
        rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        assertError("GAME_NOT_FINISHED", () ->
            rooms.gameChange(code, gameType, host.token(), new GameChangeRequest(2, true))
        );
        // 고르는 중에 누가 나가면 방이 닫히고 주도권도 사라집니다.
        rooms.forfeit(code, gameType, host.token(), new ForfeitRequest(2));
        choose(host, true);
        rooms.leave(code, gameType, guest.token());
        RoomView closed = rooms.state(code, gameType, host.token());
        assertEquals("closed", closed.status());
        assertNull(closed.gameChooserPlayerId());
    }

    private boolean pressGameChange(CyclicBarrier barrier, Admission player) throws Exception {
        barrier.await();
        try {
            choose(player, true);
            return true;
        } catch (RoomException exception) {
            assertEquals("GAME_CHANGE_IN_PROGRESS", exception.code());
            return false;
        }
    }

    private RoomView choose(Admission player, boolean choosing) {
        int gameNumber = rooms.state(code, gameType, player.token()).gameNumber();
        return rooms.gameChange(
            code,
            gameType,
            player.token(),
            new GameChangeRequest(gameNumber, choosing)
        );
    }

    // 지금 게임(othello) 주소로 next 게임으로 바꾸기를 확정합니다. 주소의 게임은 바꾸기 전 게임입니다.
    private RoomView confirm(Admission player, String next) {
        return rooms.confirmGameChange(
            code,
            gameType,
            player.token(),
            new GameChangeConfirmRequest(
                rooms.state(code, gameType, player.token()).gameNumber(),
                next
            )
        );
    }

    private void assertError(String code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(RoomException.class, action).code());
    }
}
