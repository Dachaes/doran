package com.example.backend.room;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.jumpup.JumpUpInputs;
import com.example.backend.jumpup.JumpUpInputs.Goal;
import com.example.backend.jumpup.JumpUpInputs.Input;
import com.example.backend.jumpup.JumpUpState;
import com.example.backend.room.RoomDtos.*;
import com.example.backend.room.realtime.RoomUpdates;
import com.example.backend.room.recovery.RecoveryPolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

// 점프 업 방의 점프 입력·차례·검증·재대결 흐름을 서비스 단위로 검사합니다. 물리 규칙은 jumpup 패키지 테스트가 맡습니다.
class JumpUpRoomTests {

    private final MutableClock clock = new MutableClock();
    // 발판 배치를 재현할 수 있도록 게임 난수의 시드를 고정합니다.
    private final RoomService rooms = new RoomService(
        clock,
        new RoomUpdates(),
        RecoveryPolicy.DEFAULT,
        new SplittableRandom(20261203)
    );
    private final Admission host = rooms.create("host", "jump-up");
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

    private String tokenOf(String playerId) {
        return playerId.equals(host.playerId()) ? host.token() : guest.token();
    }

    // 현재 차례인 참가자가 원하는 결과가 나오는 입력으로 뜁니다. 직전 점프 재생이 끝난 뒤로 시계를 옮깁니다.
    private RoomView jump(Goal goal) {
        clock.now = clock.now.plusSeconds(10);
        RoomView room = state();
        JumpUpState game = room.jumpUp();
        Input input = JumpUpInputs.find(game, goal);
        assertNotNull(input, goal + " 입력이 있어야 합니다.");
        return rooms.jump(
            code,
            gameType,
            tokenOf(game.currentPlayerId()),
            new JumpRequest(
                input.direction().name(),
                input.chargeMillis(),
                room.gameNumber(),
                room.revision()
            )
        );
    }

    private JumpRequest request(String direction, Double charge) {
        RoomView room = state();
        return new JumpRequest(direction, charge, room.gameNumber(), room.revision());
    }

    private String errorCode(Runnable action) {
        return assertThrows(RoomException.class, action::run).code();
    }

    @Test
    // 시작하면 점프 업 상태만 생기고, 방장이 1P로 먼저 뜁니다.
    void startingCreatesOnlyJumpUpStateWithHostFirst() {
        assertNull(host.room().jumpUp());
        RoomView started = guest.room();
        assertEquals("playing", started.status());
        assertEquals("jump-up", started.gameType());
        assertNotNull(started.jumpUp());
        assertNull(started.othello());
        assertNull(started.connectFour());
        assertEquals(host.playerId(), started.jumpUp().currentPlayerId());
        assertEquals(host.playerId(), started.jumpUp().climbers().getFirst().playerId());
        assertEquals(0, started.jumpUp().height());
    }

    @Test
    // 자기 차례가 아닌 사람의 점프는 거절되고 방 상태(버전·점프 횟수)가 그대로입니다.
    void jumpsFromThePlayerWhoseTurnItIsNotAreIgnored() {
        connect();
        RoomView before = state();
        assertEquals(
            "NOT_YOUR_TURN",
            errorCode(() -> rooms.jump(code, gameType, guest.token(), request("LEFT", 300.0)))
        );
        RoomView after = state();
        assertEquals(before.revision(), after.revision());
        assertEquals(0, after.jumpUp().jumpCount());
        assertEquals(before.jumpUp(), after.jumpUp());
    }

    @Test
    // 형식·판 번호·버전·연결·게임 종류를 확인합니다. 비정상 누른 시간은 거절하지 않고 보정합니다.
    void jumpRequestsAreValidatedAndChargeIsClamped() {
        Runnable disconnect = connect();
        int revision = state().revision();
        for (JumpRequest invalid : new JumpRequest[] {
            null,
            new JumpRequest(null, 100.0, 1, revision),
            new JumpRequest("UP", 100.0, 1, revision),
            new JumpRequest("left", 100.0, 1, revision),
            new JumpRequest("LEFT", null, 1, revision),
            new JumpRequest("LEFT", Double.NaN, 1, revision),
            new JumpRequest("LEFT", 100.0, null, revision),
            new JumpRequest("LEFT", 100.0, 0, revision),
            new JumpRequest("LEFT", 100.0, 1, null),
            new JumpRequest("LEFT", 100.0, 1, -1),
        }) {
            assertEquals(
                "INVALID_JUMP",
                errorCode(() -> rooms.jump(code, gameType, host.token(), invalid))
            );
        }
        assertEquals(
            "STALE_GAME",
            errorCode(() ->
                rooms.jump(code, gameType, host.token(), new JumpRequest("LEFT", 0.0, 2, revision))
            )
        );
        // 판이 시작되기 전(대기실)의 버전과 서버가 보낸 적 없는 미래 버전은 오래된 입력입니다.
        int beforeStart = guest.room().revision() - 1;
        assertEquals(
            "STALE_ROOM",
            errorCode(() ->
                rooms.jump(
                    code,
                    gameType,
                    host.token(),
                    new JumpRequest("LEFT", 0.0, 1, beforeStart)
                )
            )
        );
        assertEquals(
            "STALE_ROOM",
            errorCode(() ->
                rooms.jump(
                    code,
                    gameType,
                    host.token(),
                    new JumpRequest("LEFT", 0.0, 1, revision + 1)
                )
            )
        );
        assertEquals(
            "INVALID_SESSION",
            errorCode(() -> rooms.jump(code, gameType, "nope", request("LEFT", 0.0)))
        );
        assertEquals(revision, state().revision());

        // 음수 시간은 최소 점프로 보정해 처리합니다.
        RoomView clamped = rooms.jump(code, gameType, host.token(), request("LEFT", -500.0));
        assertEquals(0, clamped.jumpUp().lastJump().chargeMillis());
        assertEquals(1, clamped.jumpUp().jumpCount());
        assertEquals(clamped.revision(), frames.getLast().revision());

        // 상대 연결이 끊기면 내 차례여도 뛸 수 없습니다.
        clock.now = clock.now.plusSeconds(10);
        disconnect.run();
        String current = state().jumpUp().currentPlayerId();
        if (current != null) {
            assertEquals(
                "PLAYER_DISCONNECTED",
                errorCode(() -> rooms.jump(code, gameType, tokenOf(current), request("RIGHT", 0.0)))
            );
        }
    }

    @Test
    // 점프 재생이 끝나기 전에 온 입력은 받지 않고, 끝난 뒤에는 받습니다.
    void jumpsWhileThePreviousJumpIsPlayingAreRejected() {
        connect();
        RoomView hopped = jump(Goal.SAME);
        assertEquals("same", hopped.jumpUp().lastJump().outcome());
        assertEquals(host.playerId(), hopped.jumpUp().currentPlayerId());
        long duration = hopped.jumpUp().lastJump().durationMillis();
        clock.now = clock.now.plusMillis(duration - 1);
        assertEquals(
            "JUMP_IN_PROGRESS",
            errorCode(() -> rooms.jump(code, gameType, host.token(), request("LEFT", 0.0)))
        );
        assertEquals(1, state().jumpUp().jumpCount());
        clock.now = clock.now.plusMillis(1);
        assertEquals(
            2,
            rooms.jump(code, gameType, host.token(), request("LEFT", 0.0)).jumpUp().jumpCount()
        );
    }

    @Test
    // 다음 발판에 안착하면 높이와 차례가 바뀐 상태가 두 사람에게 전달됩니다.
    void landingPassesTheTurnAndBroadcastsTheNewHeight() {
        connect();
        RoomView landed = jump(Goal.NEXT);
        assertEquals("playing", landed.status());
        assertEquals(1, landed.jumpUp().height());
        assertEquals(guest.playerId(), landed.jumpUp().currentPlayerId());
        assertEquals(1, landed.jumpUp().climbers().getFirst().landings());
        assertEquals(landed.revision(), frames.getLast().revision());
        assertEquals(1, frames.getLast().jumpUp().height());
        // 이제 방장의 점프는 차례가 아니어서 거절됩니다.
        clock.now = clock.now.plusSeconds(10);
        assertEquals(
            "NOT_YOUR_TURN",
            errorCode(() -> rooms.jump(code, gameType, host.token(), request("LEFT", 0.0)))
        );
    }

    @Test
    // 떨어지면 방이 끝나고, 재대결하면 직전 판의 2P(손님)가 먼저 뜁니다.
    void fallingFinishesTheRoomAndRematchSwapsTheFirstJumper() {
        connect();
        RoomView fell = jump(Goal.FALL);
        assertEquals("finished", fell.status());
        assertEquals("fall", fell.jumpUp().endReason());
        assertEquals(guest.playerId(), fell.jumpUp().winnerPlayerId());
        assertNull(fell.forfeitPlayerId());
        assertEquals(
            "NOT_PLAYING",
            errorCode(() -> rooms.jump(code, gameType, guest.token(), request("LEFT", 0.0)))
        );

        rooms.rematch(code, gameType, host.token(), new RematchRequest(1, true));
        RoomView next = rooms.rematch(code, gameType, guest.token(), new RematchRequest(1, true));
        assertEquals("playing", next.status());
        assertEquals(2, next.gameNumber());
        assertEquals(guest.playerId(), next.jumpUp().currentPlayerId());
        assertEquals(guest.playerId(), next.jumpUp().climbers().getFirst().playerId());
        assertEquals(0, next.jumpUp().height());
        assertNull(next.jumpUp().lastJump());
    }

    @Test
    // 기권은 자기 차례가 아니어도 할 수 있고, 기권한 사람이 집니다.
    void forfeitWorksOutOfTurn() {
        connect();
        RoomView ended = rooms.forfeit(code, gameType, guest.token(), new ForfeitRequest(1));
        assertEquals("finished", ended.status());
        assertEquals(guest.playerId(), ended.forfeitPlayerId());
        assertEquals("forfeit", ended.jumpUp().endReason());
        assertEquals(host.playerId(), ended.jumpUp().winnerPlayerId());
    }

    @Test
    // 다른 게임의 입력 경로는 점프 업 방에서 쓸 수 없고, 다른 게임 방에서는 점프할 수 없습니다.
    void otherGameInputsAreRejected() {
        connect();
        assertEquals(
            "WRONG_GAME",
            errorCode(() ->
                rooms.move(code, gameType, host.token(), new MoveRequest(0, 0, state().revision()))
            )
        );
        Admission otherHost = rooms.create("other", "connect-four");
        RoomTestSupport.joinAndStart(rooms, otherHost, "guest");
        assertEquals(
            "WRONG_GAME",
            errorCode(() ->
                rooms.jump(
                    otherHost.room().code(),
                    otherHost.room().gameType(),
                    otherHost.token(),
                    new JumpRequest("LEFT", 0.0, 1, 0)
                )
            )
        );
    }

    // 실제로 기다리지 않고 점프 재생 시간과 복귀 기한을 재현합니다.
    private static class MutableClock extends Clock {

        Instant now = Instant.parse("2026-12-03T00:00:00Z");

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
