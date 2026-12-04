package com.example.backend.room;

import static com.example.backend.room.RoomChecks.error;
import static com.example.backend.room.RoomChecks.gameTypeOf;
import static com.example.backend.room.RoomChecks.requireConnected;
import static com.example.backend.room.RoomChecks.requireCurrentGame;
import static com.example.backend.room.RoomChecks.requirePlaying;

import com.example.backend.game.GameType;
import com.example.backend.room.RoomDtos.ForfeitRequest;
import com.example.backend.room.RoomDtos.GameChangeConfirmRequest;
import com.example.backend.room.RoomDtos.GameChangeRequest;
import com.example.backend.room.RoomDtos.Player;
import com.example.backend.room.RoomDtos.RematchDeclineRequest;
import com.example.backend.room.RoomDtos.RematchRequest;
import com.example.backend.room.RoomDtos.RoomView;
import java.time.Clock;
import java.util.List;
import java.util.function.Function;
import java.util.random.RandomGenerator;
import org.springframework.http.HttpStatus;

/**
 * 판을 끝내고 다음 판·다음 게임으로 넘어가는 흐름입니다. 기권·재대결·재대결 거절·게임 변경을 처리합니다.
 * RoomService가 잠금을 잡고 방을 찾아 인증한 뒤 부릅니다.
 */
final class RoomNextGame {

    private final RandomGenerator gameRandom;
    private final Clock clock;
    private final RoomPublisher publisher;

    RoomNextGame(Clock clock, RandomGenerator gameRandom, RoomPublisher publisher) {
        this.clock = clock;
        this.gameRandom = gameRandom;
        this.publisher = publisher;
    }

    // 진행 중인 판을 기권합니다. 기권한 사람이 지고 상대가 이기며, 정상 종료와 같이 방이 finished로 바뀌므로
    // 결과 화면과 재대결(rematch) 흐름을 그대로 이어서 씁니다.
    // 검사 순서: 인증 → 입력 형식 → 판 번호 → 현재 시각까지 진행 → 진행 상태 → 기권 처리.
    // 연결 여부는 검사하지 않습니다. 기권은 요청한 사람에게만 불리하므로 상대가 끊겨 있어도 받아 줍니다.
    RoomView forfeit(Room room, Member member, ForfeitRequest request) {
        if (request == null || request.gameNumber() == null || request.gameNumber() < 1) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_FORFEIT", "게임 번호가 필요합니다.");
        }
        requireCurrentGame(room, request.gameNumber());
        // 시간이 흐르는 게임은 요청 직전에 이미 끝났을 수 있습니다. 먼저 현재 시각까지 진행해
        // 정상 종료된 판을 기권 결과로 덮어쓰지 않게 합니다.
        if (room.advance(clock.instant())) {
            publisher.publishChange(room);
        }
        requirePlaying(room, "진행 중인 게임에서만 기권할 수 있습니다.");
        room.match.forfeit(member.player().playerId(), member.player().color());
        room.forfeitPlayerId = member.player().playerId();
        room.status = RoomStatus.FINISHED;
        return publisher.publishChange(room);
    }

    // 두 기기가 같은 게임 번호로 동시에 동의해도 잠금 안에서 순서대로 반영되므로 한 번만 시작합니다.
    // revision을 입력으로 받으면 첫 동의가 버전을 올려 두 번째 정상 동의까지 거절되므로 gameNumber를 씁니다.
    RoomView rematch(Room room, Member member, RematchRequest request) {
        if (
            request == null ||
            request.gameNumber() == null ||
            request.ready() == null ||
            request.gameNumber() < 1
        ) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_REMATCH",
                "게임 번호와 재대결 동의 여부가 필요합니다."
            );
        }
        if (request.gameNumber() != room.gameNumber) {
            throw error(
                HttpStatus.CONFLICT,
                "STALE_GAME",
                "이미 다음 게임으로 바뀌었습니다. 현재 화면을 확인해 주세요."
            );
        }
        if (room.status != RoomStatus.FINISHED) {
            throw error(
                HttpStatus.CONFLICT,
                "GAME_NOT_FINISHED",
                "게임이 끝난 뒤 재대결을 요청할 수 있습니다."
            );
        }
        if (request.ready()) {
            requireConnected(room);
            // 누군가 다음 게임을 고르는 동안에는 재대결을 요청할 수 없습니다.
            requireNoGameChooser(room);
        }
        // 같은 상태를 반복 요청하면 버전을 올리거나 알림을 중복 전송하지 않습니다.
        if (!room.rematch.setReady(member.player().playerId(), request.ready())) {
            return publisher.view(room);
        }
        // 새 재대결 요청이 들어오면 지난 거절 안내는 더 이상 보여 주지 않습니다.
        if (request.ready()) {
            room.rematchDeclinedPlayerId = null;
        }
        List<String> playerIds = room.playerIds();
        // 두 참가자가 모두 있어야 하고, 두 사람 모두 동의했을 때만 다음 판을 시작합니다.
        if (playerIds.size() == 2 && room.rematch.everyoneReady(playerIds)) {
            startNextGame(room);
        }
        return publisher.publishChange(room);
    }

    // 상대의 재대결 요청을 거절합니다. 상대의 동의만 지우고 두 사람은 결과 화면에 그대로 남습니다.
    // 검사 순서: 인증 → 입력 형식 → 끝난 현재 판인지 → 상대의 요청이 있는지.
    // 상대의 요청이 이미 없다면(취소했거나 이미 거절함) 아무것도 바꾸지 않고 현재 상태를 돌려줍니다.
    RoomView declineRematch(Room room, Member member, RematchDeclineRequest request) {
        if (request == null || request.gameNumber() == null || request.gameNumber() < 1) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_REMATCH", "게임 번호가 필요합니다.");
        }
        requireFinishedGame(room, request.gameNumber(), "게임이 끝난 뒤 거절할 수 있습니다.");
        Member opponent = room.opponentOf(member);
        if (opponent == null || !room.rematch.setReady(opponent.player().playerId(), false)) {
            return publisher.view(room);
        }
        room.rematchDeclinedPlayerId = member.player().playerId();
        return publisher.publishChange(room);
    }

    // 끝난 판에서 다음 게임을 고르는 주도권을 잡거나 놓습니다. 먼저 처리된 한 사람만 고를 수 있습니다.
    // 검사 순서: 인증 → 입력 형식 → 끝난 현재 판인지 → (잡을 때) 연결 → 재대결 요청 없음 → 다른 사람이 고르는 중이 아님.
    // 두 사람이 동시에 눌러도 잠금 안에서 순서대로 처리되므로 늦은 쪽은 GAME_CHANGE_IN_PROGRESS를 받습니다.
    RoomView gameChange(Room room, Member member, GameChangeRequest request) {
        if (
            request == null ||
            request.gameNumber() == null ||
            request.choosing() == null ||
            request.gameNumber() < 1
        ) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_GAME_CHANGE",
                "게임 번호와 게임 변경 여부가 필요합니다."
            );
        }
        requireFinishedGame(room, request.gameNumber(), "게임이 끝난 뒤 게임을 바꿀 수 있습니다.");
        String playerId = member.player().playerId();
        if (!request.choosing()) {
            // 본인이 고르던 중일 때만 취소합니다. 이미 놓았거나 상대가 고르는 중이면 아무것도 바꾸지 않습니다.
            if (!playerId.equals(room.gameChooserPlayerId)) {
                return publisher.view(room);
            }
            room.gameChooserPlayerId = null;
            return publisher.publishChange(room);
        }
        // 같은 사람이 다시 보내면(새로고침 후 재전송 등) 이미 고르는 중이므로 그대로 둡니다.
        if (playerId.equals(room.gameChooserPlayerId)) {
            return publisher.view(room);
        }
        requireConnected(room);
        requireNoGameChooser(room);
        // 재대결 요청이 남아 있으면 먼저 취소하거나 수락·거절해야 합니다. 두 흐름이 섞이지 않게 합니다.
        if (!room.rematch.snapshot().isEmpty()) {
            throw error(
                HttpStatus.CONFLICT,
                "REMATCH_PENDING",
                "재대결 요청을 먼저 취소하거나 수락·거절해 주세요."
            );
        }
        room.gameChooserPlayerId = playerId;
        room.rematchDeclinedPlayerId = null;
        return publisher.publishChange(room);
    }

    // 고르던 사람이 확인을 누르면 같은 방(같은 코드·참가자·토큰)을 새 게임의 대기실로 바꿉니다.
    // 검사 순서: 인증 → 입력 형식 → 끝난 현재 판인지 → 고르는 사람인지 → 게임 종류 → 연결.
    RoomView confirmGameChange(Room room, Member member, GameChangeConfirmRequest request) {
        if (request == null || request.gameNumber() == null || request.gameNumber() < 1) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_GAME_CHANGE",
                "게임 번호와 바꿀 게임이 필요합니다."
            );
        }
        requireFinishedGame(room, request.gameNumber(), "게임이 끝난 뒤 게임을 바꿀 수 있습니다.");
        if (!member.player().playerId().equals(room.gameChooserPlayerId)) {
            throw error(
                HttpStatus.CONFLICT,
                "NOT_GAME_CHOOSER",
                "게임 변경을 먼저 누른 사람만 게임을 고를 수 있어요."
            );
        }
        GameType next = gameTypeOf(request.gameType());
        if (next == room.gameType) {
            throw error(HttpStatus.CONFLICT, "SAME_GAME", "지금과 다른 게임을 골라 주세요.");
        }
        requireConnected(room);
        changeGame(room, next);
        return publisher.publishChange(room);
    }

    // 방을 새 게임의 대기실로 되돌립니다. 이후 흐름은 첫 판과 같습니다(참가자 준비 → 방장 시작).
    // - gameNumber를 올려 지난 게임 화면에서 늦게 도착한 입력·재대결 요청을 STALE_GAME으로 거절합니다.
    // - 돌 색은 방장 흑, 참가자 백으로 되돌립니다. 지난 게임의 재대결로 바뀐 선공이 새 게임에 이어지지 않게 합니다.
    // - 방장은 그대로 첫 번째 참가자입니다. 게임을 고른 사람이 참가자여도 시작은 방장이 누릅니다.
    private static void changeGame(Room room, GameType next) {
        room.gameType = next;
        room.status = RoomStatus.WAITING;
        room.match = null;
        room.gameNumber++;
        room.rematch.clear();
        room.ready.clear();
        room.forfeitPlayerId = null;
        room.gameChooserPlayerId = null;
        room.rematchDeclinedPlayerId = null;
        // 새 게임은 방을 처음 만들었을 때처럼 방장이 흑입니다.
        // 방장은 목록을 바꾸기 전에 먼저 찾아 둡니다. 바꾸는 도중에 목록을 다시 읽지 않기 위해서입니다.
        Member host = room.members.getFirst();
        recolorMembers(room, member -> member == host ? "black" : "white");
    }

    // 참가 ID·닉네임·토큰은 유지하고 돌 색상과 게임 상태만 초기화합니다.
    // 방 전체 revision은 초기화하지 않아 이전 판의 지연 응답이 새 보드를 덮어쓰지 못하게 합니다.
    // 턴제 판 게임(오델로·오목·커넥트 4)은 흑이 선공이므로 흑백을 바꿔 선공을 교대합니다.
    private void startNextGame(Room room) {
        if (room.gameType.turnBoard()) {
            recolorMembers(room, member ->
                "black".equals(member.player().color()) ? "white" : "black"
            );
        }
        // 지난 판의 기권·거절 기록은 새 판에 이어지지 않습니다.
        room.forfeitPlayerId = null;
        room.rematchDeclinedPlayerId = null;
        room.beginMatch(gameRandom, clock.instant());
        room.gameNumber++;
        room.rematch.clear();
    }

    // 참가 ID·닉네임·토큰은 그대로 두고 돌 색만 바꿉니다.
    // Member와 Player는 값을 바꿀 수 없는 객체이므로 같은 자리에 새 객체를 넣습니다.
    private static void recolorMembers(Room room, Function<Member, String> colorOf) {
        room.members.replaceAll(member -> {
            Player player = member.player();
            return new Member(
                new Player(player.playerId(), player.nickname(), colorOf.apply(member)),
                member.token()
            );
        });
    }

    // 재대결 거절·게임 변경은 화면이 본 판이 지금 판이고, 그 판이 끝났을 때만 받습니다.
    private static void requireFinishedGame(Room room, int gameNumber, String message) {
        requireCurrentGame(room, gameNumber);
        if (room.status != RoomStatus.FINISHED) {
            throw error(HttpStatus.CONFLICT, "GAME_NOT_FINISHED", message);
        }
    }

    // 누군가 다음 게임을 고르는 중이면 재대결 요청과 다른 사람의 게임 변경을 막습니다.
    private static void requireNoGameChooser(Room room) {
        if (room.gameChooserPlayerId != null) {
            throw error(
                HttpStatus.CONFLICT,
                "GAME_CHANGE_IN_PROGRESS",
                "상대가 다음 게임을 고르는 중이에요."
            );
        }
    }
}
