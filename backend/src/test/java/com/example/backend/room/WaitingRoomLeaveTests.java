package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.room.RoomDtos.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

// 게임 시작 전 대기실에서 누가 나가는지에 따라 방이 남거나 닫히는지 검사합니다.
// 복귀 기한을 기다리지 않도록 조작 가능한 시계를 씁니다.
class WaitingRoomLeaveTests {

    private final MutableClock clock = new MutableClock();
    private final RoomService rooms = new RoomService(clock);
    private final Admission host = rooms.create("host", "whack-a-mole");
    private final String code = host.room().code();
    private final String gameType = host.room().gameType();

    private static void assertError(String code, Executable action) {
        assertEquals(code, assertThrows(RoomException.class, action).code());
    }

    @Test
    // 나간 참가자의 연결은 자신이 빠진 마지막 상태까지만 받고, 그 뒤의 방 상태(다음 참가자 정보 등)는 받지 않습니다.
    void guestWhoLeftStopsReceivingRoomUpdates() {
        Admission guest = rooms.join(code, gameType, "guest");
        var guestFrames = new ArrayList<RoomView>();
        rooms.subscribe(code, gameType, guest.token(), guestFrames::add);
        rooms.leave(code, gameType, guest.token());
        RoomView last = guestFrames.getLast();
        assertTrue(
            last
                .players()
                .stream()
                .noneMatch(player -> player.playerId().equals(guest.playerId()))
        );
        int received = guestFrames.size();

        rooms.join(code, gameType, "next");
        assertEquals(received, guestFrames.size());
    }

    @Test
    // 참가자가 나가면 방장은 대기실에 남고, 빈자리로 다른 친구가 들어와 시작할 수 있습니다.
    void guestLeavingKeepsTheHostWaitingAndFreesTheSeat() {
        var frames = new ArrayList<RoomView>();
        rooms.subscribe(code, gameType, host.token(), frames::add);
        Admission guest = rooms.join(code, gameType, "guest");
        Runnable guestSocket = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        rooms.ready(code, gameType, guest.token(), new ReadyRequest(true));

        rooms.leave(code, gameType, guest.token());
        RoomView left = frames.getLast();
        assertEquals("waiting", left.status());
        assertNull(left.closeReason());
        assertEquals(
            List.of(host.playerId()),
            left.players().stream().map(Player::playerId).toList()
        );
        assertEquals(1, left.presence().size());
        assertTrue(left.readyPlayerIds().isEmpty());
        assertEquals(1, rooms.preview(code).playerCount());
        // 나간 사람의 토큰은 더 이상 이 방에서 쓸 수 없습니다.
        assertError("INVALID_SESSION", () -> rooms.state(code, gameType, guest.token()));
        // 나간 사람의 소켓이 늦게 닫혀도 남은 방장의 상태를 바꾸지 않습니다.
        int revision = rooms.state(code, gameType, host.token()).revision();
        guestSocket.run();
        assertEquals(revision, rooms.state(code, gameType, host.token()).revision());

        // 같은 닉네임이어도 새 참가자로 다시 들어와 준비·시작할 수 있습니다.
        Admission next = rooms.join(code, gameType, "guest");
        assertNotEquals(guest.playerId(), next.playerId());
        assertEquals("white", next.room().players().get(1).color());
        rooms.ready(code, gameType, next.token(), new ReadyRequest(true));
        assertEquals("playing", rooms.start(code, gameType, host.token()).status());
    }

    @Test
    // 방장이 나가면 대기실이 닫히고, 남은 참가자는 host_left 사유를 받아 함께 나갈 수 있습니다.
    void hostLeavingClosesTheWaitingRoomForTheGuest() {
        Admission guest = rooms.join(code, gameType, "guest");
        var frames = new ArrayList<RoomView>();
        rooms.subscribe(code, gameType, guest.token(), frames::add);
        rooms.ready(code, gameType, guest.token(), new ReadyRequest(true));

        rooms.leave(code, gameType, host.token());
        RoomView closed = frames.getLast();
        assertEquals("closed", closed.status());
        assertEquals("host_left", closed.closeReason());
        assertTrue(closed.readyPlayerIds().isEmpty());
        // 닫힌 방은 기존 참가자가 상태를 확인할 수 있지만 새 입장·시작은 막습니다.
        assertEquals("closed", rooms.state(code, gameType, guest.token()).status());
        RoomException joinError = assertThrows(RoomException.class, () ->
            rooms.join(code, gameType, "late")
        );
        assertEquals("ROOM_CLOSED", joinError.code());
        assertEquals("방장이 나가서 종료된 방입니다.", joinError.getMessage());
        assertError("ROOM_CLOSED", () -> rooms.start(code, gameType, host.token()));
    }

    @Test
    // 방장 혼자 있는 대기실에서 나가도 같은 사유로 닫힙니다.
    void hostLeavingAnEmptyWaitingRoomClosesIt() {
        rooms.leave(code, gameType, host.token());
        assertEquals("host_left", rooms.state(code, gameType, host.token()).closeReason());
    }

    @Test
    // 대기실에서 참가자가 복귀 기한 안에 돌아오지 않으면 참가자만 내보내고 방장은 계속 기다립니다.
    void guestWhoNeverReturnsIsRemovedButTheHostKeepsWaiting() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        Admission guest = rooms.join(code, gameType, "guest");
        rooms.subscribe(code, gameType, guest.token(), ignored -> {}).run();

        clock.now = clock.now.plusSeconds(119);
        rooms.expireDisconnectedRooms();
        assertEquals(2, rooms.state(code, gameType, host.token()).players().size());

        clock.now = clock.now.plusSeconds(1);
        rooms.expireDisconnectedRooms();
        RoomView waiting = rooms.state(code, gameType, host.token());
        assertEquals("waiting", waiting.status());
        assertEquals(1, waiting.players().size());
        assertError("INVALID_SESSION", () -> rooms.state(code, gameType, guest.token()));
    }

    @Test
    // 대기실에서 방장이 돌아오지 않으면 기존처럼 방을 닫습니다.
    void hostWhoNeverReturnsClosesTheWaitingRoom() {
        rooms.subscribe(code, gameType, host.token(), ignored -> {}).run();
        Admission guest = rooms.join(code, gameType, "guest");
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});

        clock.now = clock.now.plusSeconds(120);
        rooms.expireDisconnectedRooms();
        RoomView closed = rooms.state(code, gameType, guest.token());
        assertEquals("closed", closed.status());
        assertEquals("reconnect_timeout", closed.closeReason());
    }

    @Test
    // 게임이 시작된 뒤에는 참가자가 나가도 기존처럼 방을 닫습니다.
    void leavingAfterTheGameStartedStillClosesTheRoom() {
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        rooms.leave(code, gameType, guest.token());
        RoomView closed = rooms.state(code, gameType, host.token());
        assertEquals("closed", closed.status());
        assertEquals("left", closed.closeReason());
    }

    // 테스트에서만 사용하는 조작 가능한 시계입니다.
    private static final class MutableClock extends Clock {

        Instant now = Instant.parse("2026-12-01T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
