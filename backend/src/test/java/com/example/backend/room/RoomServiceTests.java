package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.room.RoomDtos.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

// HTTP 계층 없이 서비스의 방 규칙과 인증을 직접 테스트합니다.
// JUnit의 기본 테스트 인스턴스 생명주기 덕분에 테스트 메서드마다 새 서비스/저장소로 시작합니다.
class RoomServiceTests {

    private final RoomService rooms = new RoomService();

    @Test
    // 방장은 흑, 두 번째 참가자는 백이어야 하며 ID와 비밀 토큰은 참가자마다 달라야 합니다.
    void createAndJoinAssignSeparateIdentitiesAndColors() {
        Admission host = rooms.create(" 민서 ", "othello");
        assertEquals("waiting", host.room().status());
        assertEquals("민서", host.room().players().getFirst().nickname());
        assertEquals("black", host.room().players().getFirst().color());
        assertEquals(1, rooms.preview(host.room().code()).playerCount());
        Admission guest = rooms.join(host.room().code(), host.room().gameType(), "지훈");
        // 두 번째 참가자가 들어와도 준비·시작 전까지는 대기실에 머뭅니다.
        assertEquals("waiting", guest.room().status());
        assertTrue(guest.room().readyPlayerIds().isEmpty());
        assertEquals("white", guest.room().players().get(1).color());
        assertNotEquals(host.playerId(), guest.playerId());
        assertNotEquals(host.token(), guest.token());
        assertNotEquals(host.playerId(), host.token());
        assertEquals(
            2,
            rooms.state(host.room().code(), host.room().gameType(), host.token()).players().size()
        );
    }

    @Test
    // 서버의 입력 검증과 방 안에서만 적용되는 닉네임 중복 정책을 확인합니다.
    void nicknameValidationAndDuplicateChecksAreRoomScoped() {
        for (String nickname : new String[] {
            "",
            " ",
            "a",
            "abcdefghijklmn",
            "two names",
            "<script>",
            "😀😀",
        }) {
            assertEquals(
                "INVALID_NICKNAME",
                assertThrows(RoomException.class, () -> rooms.create(nickname, "othello")).code()
            );
        }
        assertThrows(RoomException.class, () -> rooms.create(null, "othello"));
        Admission host = rooms.create("Player", "othello");
        assertEquals(
            "NICKNAME_TAKEN",
            assertThrows(RoomException.class, () ->
                rooms.join(host.room().code(), host.room().gameType(), "player")
            ).code()
        );
        assertDoesNotThrow(() -> rooms.create("Player", "othello"));
        assertDoesNotThrow(() ->
            rooms.join(host.room().code(), host.room().gameType(), "다른이름")
        );
    }

    @Test
    // 두 스레드에서 동시에 마지막 자리를 요청해 한 사람만 성공하고 총원이 2명인지 검사합니다.
    void simultaneousJoinsNeverAllowMoreThanTwoPlayers() throws Exception {
        Admission host = rooms.create("host", "othello");
        String code = host.room().code();
        String gameType = host.room().gameType();
        try (var executor = Executors.newFixedThreadPool(2)) {
            List<Callable<Boolean>> requests = List.of(
                () -> tryJoin(code, gameType, "guest1"),
                () -> tryJoin(code, gameType, "guest2")
            );
            var results = executor.invokeAll(requests);
            int admitted = 0;
            for (var result : results) if (result.get()) admitted++;
            assertEquals(1, admitted);
        }
        assertEquals(2, rooms.state(code, gameType, host.token()).players().size());
        assertEquals(
            "ROOM_FULL",
            assertThrows(RoomException.class, () -> rooms.join(code, gameType, "third")).code()
        );
    }

    // 병렬 실행 결과를 성공/실패로 바꾸되, 실패 이유가 정원 초과인지도 확인하는 도우미입니다.
    private boolean tryJoin(String code, String gameType, String nickname) {
        try {
            rooms.join(code, gameType, nickname);
            return true;
        } catch (RoomException exception) {
            assertEquals("ROOM_FULL", exception.code());
            return false;
        }
    }

    @Test
    // 누락 토큰, 공개 ID, 다른 방의 정상 토큰 모두 이 방의 권한으로 사용할 수 없어야 합니다.
    void tokensAreRequiredAndAreBoundToTheirRoom() {
        Admission first = rooms.create("first", "othello");
        Admission other = rooms.create("other", "othello");
        for (String token : new String[] { null, "", first.playerId(), other.token() }) {
            assertEquals(
                "INVALID_SESSION",
                assertThrows(RoomException.class, () ->
                    rooms.state(first.room().code(), first.room().gameType(), token)
                ).code()
            );
        }
        assertThrows(RoomException.class, () ->
            rooms.leave(first.room().code(), first.room().gameType(), other.token())
        );
        assertEquals("waiting", rooms.preview(first.room().code()).status());
    }

    @Test
    // 대기 중 착수·상대 차례·잘못된 좌표·중복 버전을 거절하고 정상 수순만 상태를 바꾸는지 봅니다.
    void serverEnforcesWaitingTurnRevisionAndLegalMoves() {
        Admission host = rooms.create("host", "othello");
        String code = host.room().code();
        String gameType = host.room().gameType();
        assertEquals(
            "NOT_PLAYING",
            assertThrows(RoomException.class, () ->
                rooms.move(code, gameType, host.token(), new MoveRequest(2, 3, 0))
            ).code()
        );
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        // 실제 연결이 있어야 게임할 수 있으므로 서비스 테스트에서도 두 구독을 먼저 등록합니다.
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        int revision = rooms.state(code, gameType, host.token()).revision();
        assertEquals(
            "NOT_YOUR_TURN",
            assertThrows(RoomException.class, () ->
                rooms.move(code, gameType, guest.token(), new MoveRequest(2, 3, revision))
            ).code()
        );
        assertEquals(
            "INVALID_MOVE",
            assertThrows(RoomException.class, () ->
                rooms.move(code, gameType, host.token(), new MoveRequest(0, 0, revision))
            ).code()
        );
        assertEquals(
            "INVALID_MOVE",
            assertThrows(RoomException.class, () ->
                rooms.move(code, gameType, host.token(), new MoveRequest(null, 3, revision))
            ).code()
        );
        RoomView moved = rooms.move(code, gameType, host.token(), new MoveRequest(2, 3, revision));
        assertEquals("white", moved.othello().currentTurn());
        assertEquals("black", moved.othello().board()[3][3]);
        assertEquals(revision + 1, moved.revision());
        assertEquals(
            "STALE_ROOM",
            assertThrows(RoomException.class, () ->
                rooms.move(code, gameType, host.token(), new MoveRequest(2, 3, revision))
            ).code()
        );
        RoomView response = rooms.move(
            code,
            gameType,
            guest.token(),
            new MoveRequest(2, 2, moved.revision())
        );
        assertEquals("black", response.othello().currentTurn());
        assertEquals(2, rooms.state(code, gameType, host.token()).othello().moveCount());
    }

    @Test
    // 상대가 끊겼다가 다시 연결되면 접속 표시 때문에 방 버전(revision)은 오르지만 판은 그대로입니다.
    // 이때 그 전에 본 화면에서 보낸 착수는 받아야 합니다(예전에는 STALE_ROOM으로 거절했습니다).
    // 판이 바뀐 뒤 같은 화면에서 보낸 입력과, 서버가 보낸 적 없는 미래 버전은 계속 거절합니다.
    void presenceOnlyUpdatesDoNotMakeMovesStale() {
        Admission host = rooms.create("host", "othello");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        rooms.subscribe(code, gameType, host.token(), ignored -> {});
        Runnable guestSocket = rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        int seen = rooms.state(code, gameType, host.token()).revision();

        guestSocket.run();
        rooms.subscribe(code, gameType, guest.token(), ignored -> {});
        int latest = rooms.state(code, gameType, host.token()).revision();
        assertTrue(latest > seen);

        assertEquals(
            "STALE_ROOM",
            assertThrows(RoomException.class, () ->
                rooms.move(code, gameType, host.token(), new MoveRequest(2, 3, latest + 1))
            ).code()
        );
        RoomView moved = rooms.move(code, gameType, host.token(), new MoveRequest(2, 3, seen));
        assertEquals("white", moved.othello().currentTurn());
        assertEquals(
            "STALE_ROOM",
            assertThrows(RoomException.class, () ->
                rooms.move(code, gameType, guest.token(), new MoveRequest(2, 2, latest))
            ).code()
        );
        rooms.move(code, gameType, guest.token(), new MoveRequest(2, 2, moved.revision()));
        assertEquals(2, rooms.state(code, gameType, host.token()).othello().moveCount());
    }

    @Test
    // 응답으로 받은 배열을 일부러 수정해 서버 내부 배열과 참조가 분리되어 있는지 확인합니다.
    void returningSnapshotsCannotMutateTheServerBoard() {
        Admission host = rooms.create("host", "othello");
        // 판은 시작할 때 만들어지므로 대기실 응답에는 아직 보드가 없습니다.
        assertNull(host.room().othello());
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        guest.room().othello().board()[0][0] = "white";
        assertNull(
            rooms
                .state(host.room().code(), host.room().gameType(), host.token())
                .othello()
                .board()[0][0]
        );
    }

    @Test
    // 게임이 시작된 뒤 퇴장한 방도 기존 참가자는 최종 상태를 읽을 수 있지만 새 입장/게임은 허용하지 않습니다.
    // 대기실에서의 퇴장 규칙은 WaitingRoomLeaveTests에서 따로 검사합니다.
    void leavingClosesBothParticipantsAndInvalidatesTheInvite() {
        Admission host = rooms.create("host", "othello");
        Admission guest = RoomTestSupport.joinAndStart(rooms, host, "guest");
        rooms.leave(host.room().code(), host.room().gameType(), guest.token());
        assertEquals(
            "closed",
            rooms.state(host.room().code(), host.room().gameType(), host.token()).status()
        );
        assertEquals(
            "INVALID_SESSION",
            assertThrows(RoomException.class, () ->
                rooms.state(host.room().code(), host.room().gameType(), "wrong")
            ).code()
        );
        assertEquals(
            "ROOM_CLOSED",
            assertThrows(RoomException.class, () ->
                rooms.join(host.room().code(), host.room().gameType(), "next")
            ).code()
        );
    }

    @Test
    // 실제로 6시간을 기다리지 않고 시계를 이동해 유효 시간 경계에서 만료되는지 검사합니다.
    void missingAndExpiredRoomsReturnExplicitErrors() {
        assertEquals(
            "ROOM_NOT_FOUND",
            assertThrows(RoomException.class, () -> rooms.preview("INVALID")).code()
        );
        var clock = new MutableClock();
        RoomService expiring = new RoomService(clock);
        Admission host = expiring.create("host", "othello");
        clock.now = clock.now.plusSeconds(6 * 60 * 60);
        assertEquals(
            "ROOM_EXPIRED",
            assertThrows(RoomException.class, () ->
                expiring.state(host.room().code(), host.room().gameType(), host.token())
            ).code()
        );
    }

    @Test
    // 닫힌 방은 20분 동안 최종 상태를 복구할 수 있고, 그 뒤에는 저장소에서 사라져야 합니다.
    void closedRoomsAreKeptForTwentyMinutesThenRemoved() {
        var clock = new MutableClock();
        RoomService service = new RoomService(clock);
        Admission host = service.create("host", "othello");
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = RoomTestSupport.joinAndStart(service, host, "guest");
        service.leave(code, gameType, guest.token());

        clock.now = clock.now.plusSeconds(20 * 60 - 1);
        service.expireDisconnectedRooms();
        assertEquals("closed", service.state(code, gameType, host.token()).status());

        clock.now = clock.now.plusSeconds(1);
        service.expireDisconnectedRooms();
        assertEquals(
            "ROOM_NOT_FOUND",
            assertThrows(RoomException.class, () ->
                service.state(code, gameType, host.token())
            ).code()
        );
    }

    @Test
    // 정원이 열린 방으로만 차면 거절하지만, 닫힌 방이 있으면 가장 먼저 닫힌 방을 비우고 새 방을 만듭니다.
    void closedRoomsNeverBlockNewRoomsWhenTheLimitIsReached() {
        var clock = new MutableClock();
        RoomService service = new RoomService(clock);
        List<Admission> created = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            created.add(service.create("host", "othello"));
        }
        assertEquals(
            "ROOM_LIMIT",
            assertThrows(RoomException.class, () -> service.create("late", "othello")).code()
        );

        // 첫 방을 먼저 닫고, 1초 뒤 두 번째 방을 닫습니다. 정리 순서는 닫힌 시각 기준입니다.
        Admission first = created.get(0);
        Admission second = created.get(1);
        service.leave(first.room().code(), first.room().gameType(), first.token());
        clock.now = clock.now.plusSeconds(1);
        service.leave(second.room().code(), second.room().gameType(), second.token());

        assertDoesNotThrow(() -> service.create("next", "othello"));
        assertEquals(
            "ROOM_NOT_FOUND",
            assertThrows(RoomException.class, () ->
                service.state(first.room().code(), first.room().gameType(), first.token())
            ).code()
        );
        assertEquals(
            "closed",
            service.state(second.room().code(), second.room().gameType(), second.token()).status()
        );
        // 열린 방은 정원 정리 대상이 아닙니다.
        assertEquals(
            "waiting",
            service
                .state(
                    created.get(2).room().code(),
                    created.get(2).room().gameType(),
                    created.get(2).token()
                )
                .status()
        );
    }

    @Test
    // 한 IP는 열린 방을 50개까지만 만들 수 있고, 다른 IP나 방을 닫은 뒤에는 다시 만들 수 있어야 합니다.
    void oneIpCanKeepAtMostFiftyOpenRooms() {
        String ip = "203.0.113.7";
        List<Admission> created = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            created.add(rooms.create("host", "othello", ip));
        }
        RoomException limited = assertThrows(RoomException.class, () ->
            rooms.create("host", "othello", ip)
        );
        assertEquals("ROOM_CREATE_LIMIT", limited.code());
        assertEquals(429, limited.status().value());

        // 다른 IP와 IP를 모르는 내부 생성은 이 제한을 함께 쓰지 않습니다.
        assertDoesNotThrow(() -> rooms.create("host", "othello", "203.0.113.8"));
        assertDoesNotThrow(() -> rooms.create("host", "othello"));

        // 닫힌 방은 세지 않으므로 한 방을 나가면 한 자리가 생깁니다.
        Admission first = created.getFirst();
        rooms.leave(first.room().code(), first.room().gameType(), first.token());
        assertDoesNotThrow(() -> rooms.create("host", "othello", ip));
        assertThrows(RoomException.class, () -> rooms.create("host", "othello", ip));
    }

    // 테스트에서만 사용하는 조작 가능한 시계입니다. now를 변경하면 서비스가 읽는 현재 시각도 바뀝니다.
    private static class MutableClock extends Clock {

        Instant now = Instant.parse("2026-01-01T00:00:00Z");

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
