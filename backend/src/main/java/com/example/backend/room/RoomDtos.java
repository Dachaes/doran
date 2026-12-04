package com.example.backend.room;

import com.example.backend.bell.BellState;
import com.example.backend.connectfour.ConnectFourState;
import com.example.backend.jumpup.JumpUpState;
import com.example.backend.memory.MemoryState;
import com.example.backend.mole.MoleState;
import com.example.backend.omok.OmokState;
import com.example.backend.othello.OthelloState;
import com.example.backend.pong.PongState;
import com.example.backend.room.recovery.RoomPresence.PresenceView;
import com.example.backend.snake.SnakeState;
import com.example.backend.stacktower.StackTowerState;
import java.time.Instant;
import java.util.List;

// DTO는 API로 주고받는 데이터의 모양입니다. record가 생성자와 읽기 메서드 등을 자동으로 만듭니다.
// 관련 DTO를 한곳에 모으며, 이 클래스 자체의 인스턴스는 만들지 않습니다.
public final class RoomDtos {

    private RoomDtos() {}

    // JSON은 필드 이름과 값으로 데이터를 주고받는 형식입니다. 예: {"nickname":"민서"}
    // 방 입장 시 받는 닉네임입니다.
    public record NicknameRequest(String nickname) {}

    // 방 생성 요청입니다. 게임 종류는 주소(/api/games/{gameType}/rooms)로 정합니다.
    // 본문의 gameType은 선택 항목이며, 보냈다면 주소의 게임 종류와 같아야 합니다.
    public record CreateRequest(String nickname, String gameType) {}

    // hole은 0~15번 구멍, moleId는 두더지 번호입니다. 빈 구멍을 눌렀다면 moleId는 null입니다.
    public record HitRequest(Integer hole, Integer moleId, Integer gameNumber) {}

    // 경과 시간은 받지 않습니다. 서버가 요청을 처리한 시각으로 기록합니다.
    public record RingRequest(Integer gameNumber) {}

    // 서버 좌표계의 목표 x만 받습니다. 실제 위치, 속도, 충돌과 점수는 서버가 결정합니다.
    public record PaddleRequest(Double targetX, Integer gameNumber) {}

    // 뱀이 꺾을 방향 이름(UP/DOWN/LEFT/RIGHT)만 받습니다. 위치·충돌·점수는 서버가 결정합니다.
    // 문자열로 받아 잘못된 이름도 서비스가 INVALID_DIRECTION으로 일관되게 거절하게 합니다.
    public record DirectionRequest(String direction, Integer gameNumber) {}

    // Integer는 누락된 필드를 null로 구분할 수 있습니다. int로 받으면 기본값 0과 구분하기 어렵습니다.
    // 커넥트 4는 열(col)만 고르고 놓일 행은 서버가 정하므로 row를 보내지 않아도 되며, 보내도 무시합니다.
    public record MoveRequest(Integer row, Integer col, Integer revision) {}

    // 점프 업의 점프 입력입니다. 방향(LEFT/RIGHT)과 누른 시간(밀리초)만 받습니다.
    // 누른 시간이 음수이거나 최대보다 길면 서버가 0~최대로 보정합니다. 궤적·안착·승패는 서버가 계산합니다.
    // gameNumber와 revision으로 지난 판이나 이미 처리된 화면에서 보낸 중복 입력을 거절합니다.
    public record JumpRequest(
        String direction,
        Double chargeMillis,
        Integer gameNumber,
        Integer revision
    ) {}

    // 스택 타워의 떨어뜨리기 입력입니다. 위치는 받지 않고 서버가 시각으로 계산합니다.
    // gameNumber는 지난 판, dropCount는 화면이 본 떨어뜨린 횟수입니다. 이미 처리된 뒤 늦게 도착한 입력과 중복 입력을 거절합니다.
    // pressedAt은 화면에서 누른 순간의 서버 기준 시각(epoch 밀리초)입니다. 네트워크 지연을 보정하는 데 쓰며,
    // 서버가 허용 범위(StackTowerMatch.MAX_LATENCY_MILLIS) 안으로 맞춥니다. 없으면 요청이 도착한 시각으로 판정합니다.
    public record DropRequest(Integer gameNumber, Integer dropCount, Long pressedAt) {}

    // 카드 위치와 화면에서 본 판/버전만 받습니다. 과일·점수·참가자는 서버가 결정합니다.
    public record CardRequest(Integer index, Integer gameNumber, Integer revision) {}

    // 오목의 쌍삼 허용 여부입니다. 토글이 아닌 원하는 값을 보내므로 같은 요청이 반복돼도 결과가 같습니다.
    // gameNumber로 재대결 직전 화면에서 늦게 도착한 요청이 새 판의 규칙을 바꾸지 못하게 합니다.
    public record OmokOptionsRequest(Boolean allowDoubleThree, Integer gameNumber) {}

    // 게임 번호로 지난 판에서 늦게 도착한 재대결 요청을 구분합니다. ready=false는 본인의 동의 취소입니다.
    public record RematchRequest(Integer gameNumber, Boolean ready) {}

    // 기권할 판의 번호입니다. 재대결 직전 화면에서 늦게 도착한 기권이 새 판을 끝내지 못하게 합니다.
    // 기권하는 사람은 인증 토큰으로 정하므로 다른 참가자를 대신 기권시킬 수 없습니다.
    public record ForfeitRequest(Integer gameNumber) {}

    // 상대의 재대결 요청을 거절합니다. 거절할 판의 번호만 받고, 누구의 요청을 지울지는 서버가 정합니다.
    public record RematchDeclineRequest(Integer gameNumber) {}

    // 끝난 판에서 다음 게임을 고르는 주도권을 잡거나(choosing=true) 놓습니다(choosing=false).
    // 토글이 아닌 원하는 상태를 보내므로 같은 요청이 반복돼도 결과가 같습니다.
    public record GameChangeRequest(Integer gameNumber, Boolean choosing) {}

    // 고른 게임으로 방을 바꿉니다. gameType은 URL에 쓰는 게임 ID(예: "omok")입니다.
    // 지금 주소의 게임이 아니라 바꿀 게임이므로 주소의 {gameType}과 다른 값이 와야 합니다.
    public record GameChangeConfirmRequest(Integer gameNumber, String gameType) {}

    // 대기실에서 방장이 아닌 참가자의 준비 여부입니다. 토글이 아닌 원하는 값을 보내므로 반복 요청해도 결과가 같습니다.
    public record ReadyRequest(Boolean ready) {}

    // 외부에 보여도 되는 참가자 정보입니다. 인증 토큰은 포함하지 않습니다.
    // color는 흑(선공)/백(후공)입니다. 턴제 판 게임이 아닌 게임에서는 참가 순서만 나타냅니다.
    public record Player(String playerId, String nickname, String color) {}

    // 초대받은 사람에게 공개할 방 정보만 제공합니다.
    public record Preview(
        String code,
        String status,
        String hostNickname,
        int playerCount,
        Instant expiresAt,
        String gameType
    ) {}

    // 참가자 전용 상태 응답입니다. revision으로 새 응답과 오래된 응답을 구분합니다.
    // gameNumber는 재대결 시작 시에만 증가하고 revision은 모든 방 상태 변경 시 증가합니다.
    // presence는 연결/복귀 기한, closeReason은 방 종료 이유, serverTime은 기기 시각 보정용입니다.
    // forfeitPlayerId는 현재 판을 기권으로 끝낸 참가자입니다. 기권 없이 진행·종료된 판이면 null이며 재대결 시 비웁니다.
    // gameChooserPlayerId는 끝난 판에서 다음 게임을 고르는 중인 참가자입니다. 아무도 고르지 않으면 null입니다.
    // rematchDeclinedPlayerId는 현재 판에서 상대의 재대결 요청을 거절한 참가자입니다.
    // 누군가 다시 재대결을 요청하거나 게임 변경을 시작하거나 다음 판이 시작되면 비웁니다.
    // gameType은 게임 변경을 확인하면 바뀔 수 있습니다. 방 코드·참가자·토큰은 그대로 유지됩니다.
    // readyPlayerIds는 대기실에서 "준비"를 누른 참가자입니다. 방장은 포함하지 않으며 게임이 시작되면 비웁니다.
    // players의 첫 번째 참가자가 방장입니다. 서버는 참가 순서를 바꾸지 않습니다.
    // othello·mole 등 게임별 필드에는 이 방 게임의 판 상태만 담기고 나머지는 null입니다.
    // 판은 방장이 시작을 누를 때 만들어지므로 대기실(waiting)에서는 모두 null입니다.
    public record RoomView(
        String code,
        String status,
        List<Player> players,
        OthelloState othello,
        int revision,
        Instant expiresAt,
        int gameNumber,
        List<String> rematchReadyPlayerIds,
        List<String> readyPlayerIds,
        List<PresenceView> presence,
        String closeReason,
        String forfeitPlayerId,
        String gameChooserPlayerId,
        String rematchDeclinedPlayerId,
        Instant serverTime,
        String gameType,
        MoleState mole,
        BellState bell,
        PongState pong,
        MemoryState memory,
        OmokState omok,
        SnakeState snake,
        ConnectFourState connectFour,
        JumpUpState jumpUp,
        StackTowerState stackTower
    ) {}

    // 생성/입장 요청자에게만 반환하는 비밀 토큰 포함 응답입니다.
    public record Admission(RoomView room, String playerId, String token) {}

    // code는 프로그램의 분기용, message는 사용자에게 보여줄 안내용입니다.
    public record ApiError(String code, String message) {}
}
