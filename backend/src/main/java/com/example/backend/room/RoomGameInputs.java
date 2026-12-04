package com.example.backend.room;

import static com.example.backend.room.RoomChecks.error;
import static com.example.backend.room.RoomChecks.requireConnected;
import static com.example.backend.room.RoomChecks.requireCurrentGame;
import static com.example.backend.room.RoomChecks.requirePlaying;

import com.example.backend.bell.BellMatch;
import com.example.backend.game.GameType;
import com.example.backend.game.TurnBoardMatch;
import com.example.backend.jumpup.JumpDirection;
import com.example.backend.jumpup.JumpUpMatch;
import com.example.backend.memory.MemoryMatch;
import com.example.backend.mole.MoleMatch;
import com.example.backend.omok.OmokMatch;
import com.example.backend.pong.PongMatch;
import com.example.backend.room.RoomDtos.CardRequest;
import com.example.backend.room.RoomDtos.DirectionRequest;
import com.example.backend.room.RoomDtos.DropRequest;
import com.example.backend.room.RoomDtos.HitRequest;
import com.example.backend.room.RoomDtos.JumpRequest;
import com.example.backend.room.RoomDtos.MoveRequest;
import com.example.backend.room.RoomDtos.OmokOptionsRequest;
import com.example.backend.room.RoomDtos.PaddleRequest;
import com.example.backend.room.RoomDtos.RingRequest;
import com.example.backend.room.RoomDtos.RoomView;
import com.example.backend.snake.Direction;
import com.example.backend.snake.SnakeMatch;
import com.example.backend.stacktower.StackTowerMatch;
import java.time.Clock;
import java.time.Instant;
import org.springframework.http.HttpStatus;

/**
 * 진행 중인 판에 들어오는 게임별 입력을 처리합니다. 모든 입력은 거의 같은 순서로 검사합니다.
 * (RoomService) 방 찾기·인증 → 게임 종류 → 입력 형식 → 판 번호·진행 상태·연결(requireLiveGame)
 * → 게임별 규칙(방 버전·차례 등) → 판에 반영 → 바뀐 상태 알림.
 * 실제 규칙 계산은 각 게임의 Match 객체가 하고, 이 클래스는 입력 계약 검사와 방 상태 반영만 합니다.
 * RoomService가 잠금을 잡고 방을 찾아 인증한 뒤 부릅니다.
 */
final class RoomGameInputs {

    private final Clock clock;
    private final RoomPublisher publisher;

    RoomGameInputs(Clock clock, RoomPublisher publisher) {
        this.clock = clock;
        this.publisher = publisher;
    }

    // 클라이언트가 보낸 완성 보드는 받지 않습니다. 좌표만 받아 서버가 직접 다음 상태를 계산합니다.
    // 턴제 판 게임(오델로·오목·커넥트 4)이 같은 착수 경로를 쓰며, 차례 확인과 규칙 적용은
    // 각 판이 구현한 TurnBoardMatch에 맡깁니다. 그래서 새 턴제 게임을 추가해도 이 메서드는 바뀌지 않습니다.
    // 착수는 판 번호 대신 방 버전(revision)으로 늦은 입력을 가리므로 requireLiveGame을 쓰지 않습니다.
    RoomView move(Room room, Member member, MoveRequest request) {
        if (!room.gameType.turnBoard()) {
            throw error(
                HttpStatus.CONFLICT,
                "WRONG_GAME",
                "오델로·오목·커넥트 4 방에서만 돌을 둘 수 있습니다."
            );
        }
        requirePlaying(room, "두 사람이 입장한 진행 중인 방에서만 돌을 둘 수 있습니다.");
        requireConnected(room);
        // instanceof 패턴은 판의 실제 종류를 확인하고 그 타입의 변수(match)로 꺼내 줍니다.
        // GameType의 turnBoard 표시와 판 구현이 어긋나면 500 오류 대신 WRONG_GAME으로 거절합니다.
        // 두 값이 맞는지는 GameTypeTests가 확인합니다.
        if (!(room.match instanceof TurnBoardMatch<?> match)) {
            throw error(HttpStatus.CONFLICT, "WRONG_GAME", "돌을 둘 수 있는 게임이 아닙니다.");
        }
        // 커넥트 4는 열만 고르면 서버가 놓일 행을 정하므로 row가 없어도 됩니다.
        boolean columnOnly = match.columnOnly();
        if (
            request == null ||
            request.revision() == null ||
            (!columnOnly && request.row() == null) ||
            request.col() == null
        ) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_MOVE",
                "착수 위치와 방 버전이 필요합니다."
            );
        }
        // 화면이 본 뒤로 판이 바뀌었다면(이미 처리된 수 등) 중복/지연 요청으로 보고 거절합니다.
        requireLatestGame(
            room,
            request.revision(),
            "방 상태가 변경되었습니다. 최신 보드에서 다시 두어 주세요."
        );
        requireTurn(member.player().color(), match.currentTurn());
        try {
            // 순수 규칙 엔진이 좌표 유효성과 종료를 계산합니다.
            // 오델로는 뒤집기·패스를, 오목은 다섯 목·장목·쌍삼 금수를,
            // 커넥트 4는 말이 놓일 행·가득 찬 열·네 개 연결을 판정합니다.
            // 열만 고르는 게임은 row를 쓰지 않으므로 보내지 않았으면 0을 넘깁니다.
            match.play(columnOnly && request.row() == null ? 0 : request.row(), request.col());
        } catch (IllegalArgumentException exception) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_MOVE", exception.getMessage());
        }
        // 패스와 종료도 새 보드에 포함되므로 같은 상태 메시지 하나로 두 화면을 동기화합니다.
        return publishTurn(room);
    }

    // 본인 인증 → 입력 검사 → 현재 시각 반영 → 득점 계산 순으로 두더지 입력을 처리합니다.
    // 다른 HTTP 게임 입력과 같이, 처리 시작 시점에 진행 중이 아니면 NOT_PLAYING으로 거절합니다.
    // 처리 중에 30초가 다 되어 끝나는 경우는 오류 없이 종료된 최신 상태를 돌려줍니다.
    RoomView hit(Room room, Member member, HitRequest request) {
        requireGame(room, GameType.MOLE, "두더지 잡기 방이 아닙니다.");
        if (
            request == null ||
            request.hole() == null ||
            request.hole() < 0 ||
            request.hole() >= MoleMatch.HOLE_COUNT ||
            request.gameNumber() == null ||
            (request.moleId() != null && request.moleId() < 1)
        ) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_HIT",
                "구멍 위치와 게임 번호를 확인해 주세요."
            );
        }
        requireLiveGame(
            room,
            request.gameNumber(),
            "진행 중인 두더지 잡기에서만 두더지를 잡을 수 있습니다."
        );
        Instant now = clock.instant();
        boolean changed = room.advance(now);
        if (room.status == RoomStatus.PLAYING) {
            // 앞에서 시간이 갱신됐어도 클릭 처리는 반드시 실행해야 합니다.
            MoleMatch match = (MoleMatch) room.match;
            boolean hitChanged = match.hit(
                member.player().playerId(),
                request.hole(),
                request.moleId(),
                now
            );
            changed = changed || hitChanged;
        }
        // 변경 알림에 사용한 스냅샷을 응답에서도 재사용해 판을 다시 복사하지 않습니다.
        return publisher.publishIfChanged(room, changed);
    }

    // 시간 입력을 신뢰하지 않고 서버의 같은 잠금 안에서 두 사람의 첫 입력을 각각 확정합니다.
    // 두더지 잡기와 같이 처리 시작 시점에 진행 중이 아니면 NOT_PLAYING으로 거절하고,
    // 처리 중에 마감 시각이 지나 끝나는 경우는 오류 없이 종료된 최신 상태를 돌려줍니다.
    RoomView ring(Room room, Member member, RingRequest request) {
        requireGame(room, GameType.BELL, "타이밍 벨 방이 아닙니다.");
        if (request == null || request.gameNumber() == null || request.gameNumber() < 1) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_RING", "게임 번호가 필요합니다.");
        }
        requireLiveGame(
            room,
            request.gameNumber(),
            "진행 중인 타이밍 벨에서만 종을 칠 수 있습니다."
        );
        // 마감 직전에도 기한 검사와 입력 기록에 정확히 같은 시각을 사용합니다.
        Instant now = clock.instant();
        BellMatch match = (BellMatch) room.match;
        boolean changed = room.advance(now);
        if (!match.finished() && !match.canRing(now)) {
            throw error(
                HttpStatus.CONFLICT,
                "BELL_NOT_STARTED",
                "시작! 안내 뒤에 종을 눌러 주세요."
            );
        }
        boolean rang = match.ring(member.player().playerId(), now);
        if (match.finished()) {
            room.status = RoomStatus.FINISHED;
        }
        return publisher.publishIfChanged(room, changed || rang);
    }

    // HTTP 패들 입력입니다. 목표만 바꾸므로 요청을 많이 보내도 물리 시간이 추가로 흐르지 않습니다.
    // 브라우저는 소켓 입력(steerPaddle)을 씁니다. 이 경로는 응답으로 최신 상태와 오류 이유를 바로 받아야 하는
    // 호출(서버·e2e 테스트, 개발 중 직접 호출)을 위해 남겨 둡니다. 잘못된 입력은 오류로 알립니다.
    RoomView paddle(Room room, Member member, PaddleRequest request) {
        requireGame(room, GameType.PONG, "퐁 방에서만 패들을 움직일 수 있습니다.");
        if (!validPaddle(request)) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_PADDLE",
                "패들 위치와 게임 번호를 확인해 주세요."
            );
        }
        // 진행 중(PLAYING)인 방은 항상 판(match)이 만들어져 있습니다.
        requireLiveGame(room, request.gameNumber(), "진행 중인 퐁에서만 움직일 수 있습니다.");
        // 새 목표가 지난 프레임에 소급 적용되지 않도록 먼저 현재 시각까지 진행합니다.
        PongMatch match = (PongMatch) room.match;
        boolean changed = room.advance(clock.instant());
        if (!match.finished()) {
            match.target(member.player().playerId(), request.targetX());
        }
        return publisher.publishIfChanged(room, changed);
    }

    // 소켓 패들 입력입니다. 목표 x만 바꾸고 응답·방송은 하지 않습니다.
    // 실제 이동과 상태 전송은 20ms tick이 맡으므로 입력이 잦아도 방송 횟수는 늘지 않습니다.
    // 처리할 수 없는 입력은 이유와 관계없이 오류 없이 버립니다.
    // - 지난 판, 경기 외 시간, 연결 대기 중에 늦게 도착한 입력: 정상 플레이 중에도 생깁니다.
    // - 형식이 잘못된 입력, 퐁이 아닌 방으로 보낸 패들 입력: 클라이언트 버그지만, 입력 하나 때문에
    //   소켓을 끊으면 화면 전체가 "참여할 수 없어요"로 바뀌므로 버리기만 합니다. 다음 입력이 곧 다시 옵니다.
    // 방이 닫혔거나 토큰이 틀린 경우는 RoomService가 이 메서드를 부르기 전에 오류로 알립니다(복구할 수 없기 때문).
    // 연결한 주소의 게임과 방의 게임이 다르면(그 사이 게임 변경) 역시 RoomService가 GAME_TYPE_MISMATCH로 알립니다.
    // 브라우저는 이 오류를 게임 변경으로 보고 새 게임 주소로 옮깁니다.
    void steerPaddle(Room room, Member member, PaddleRequest request) {
        if (
            room.gameType != GameType.PONG ||
            !validPaddle(request) ||
            request.gameNumber() != room.gameNumber ||
            room.status != RoomStatus.PLAYING ||
            !(room.match instanceof PongMatch match) ||
            match.finished() ||
            !room.presence.allConnected()
        ) {
            return;
        }
        match.target(member.player().playerId(), request.targetX());
    }

    // 두 패들 입력 경로가 같은 형식 기준을 씁니다. 목표 x는 코트 안(0~WIDTH)이어야 합니다.
    private static boolean validPaddle(PaddleRequest request) {
        return (
            request != null &&
            request.targetX() != null &&
            Double.isFinite(request.targetX()) &&
            request.targetX() >= 0 &&
            request.targetX() <= PongMatch.WIDTH &&
            request.gameNumber() != null &&
            request.gameNumber() >= 1
        );
    }

    // HTTP 방향 입력입니다. 방향만 예약하므로 요청을 많이 보내도 뱀이 더 빨리 움직이지 않습니다.
    // 브라우저는 소켓 입력(steerSnake)을 씁니다. 이 경로는 퐁의 HTTP 패들 입력과 같은 이유로 남겨 둡니다.
    // 검사 순서: 인증 → 게임 종류·형식 → 판 번호 → 진행 상태 → 연결 → 현재 시각까지 진행 → 방향 예약.
    RoomView direction(Room room, Member member, DirectionRequest request) {
        requireGame(room, GameType.SNAKE, "뱀 대결 방에서만 방향을 바꿀 수 있습니다.");
        Direction direction = parseDirection(request);
        if (direction == null) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_DIRECTION",
                "방향(UP·DOWN·LEFT·RIGHT)과 게임 번호를 확인해 주세요."
            );
        }
        // 진행 중(PLAYING)인 방은 항상 판(match)이 만들어져 있습니다.
        requireLiveGame(
            room,
            request.gameNumber(),
            "진행 중인 뱀 대결에서만 방향을 바꿀 수 있습니다."
        );
        // 새 방향이 이미 지난 전진에 소급 적용되지 않도록 먼저 현재 시각까지 진행합니다.
        SnakeMatch match = (SnakeMatch) room.match;
        boolean changed = room.advance(clock.instant());
        if (!match.finished()) {
            match.turn(member.player().playerId(), direction);
        }
        return publisher.publishIfChanged(room, changed);
    }

    // 소켓 방향 입력입니다. 방향만 예약하고 응답·방송은 하지 않습니다. 실제 전진과 상태 전송은 tick이 맡습니다.
    // 처리할 수 없는 입력(늦은 입력, 잘못된 형식, 뱀이 아닌 방)은 퐁의 steerPaddle과 같은 이유로 오류 없이 버립니다.
    void steerSnake(Room room, Member member, DirectionRequest request) {
        Direction direction = parseDirection(request);
        if (
            room.gameType != GameType.SNAKE ||
            direction == null ||
            request.gameNumber() != room.gameNumber ||
            room.status != RoomStatus.PLAYING ||
            !(room.match instanceof SnakeMatch match) ||
            match.finished() ||
            !room.presence.allConnected()
        ) {
            return;
        }
        match.turn(member.player().playerId(), direction);
    }

    // 두 방향 입력 경로가 같은 형식 기준을 씁니다. 형식이 맞으면 방향 값을, 틀리면 null을 돌려줍니다.
    private static Direction parseDirection(DirectionRequest request) {
        if (
            request == null ||
            request.direction() == null ||
            request.gameNumber() == null ||
            request.gameNumber() < 1
        ) {
            return null;
        }
        try {
            // valueOf는 대소문자까지 정확히 같은 이름만 받습니다. 예: "UP"은 허용, "up"·"NORTH"는 거절.
            return Direction.valueOf(request.direction());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    // 인증·판 번호·버전을 먼저 확인해 중복 클릭이나 지연 요청이 다음 선택으로 처리되지 않게 합니다.
    RoomView selectCard(Room room, Member member, CardRequest request) {
        requireGame(room, GameType.MEMORY, "카드 짝 맞추기 방이 아닙니다.");
        if (
            request == null ||
            request.index() == null ||
            request.index() < 0 ||
            request.index() >= MemoryMatch.CARD_COUNT ||
            request.gameNumber() == null ||
            request.gameNumber() < 1 ||
            request.revision() == null ||
            request.revision() < 0
        ) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_CARD",
                "카드 위치와 게임 번호, 방 버전을 확인해 주세요."
            );
        }
        requireLiveGame(
            room,
            request.gameNumber(),
            "진행 중인 게임에서만 카드를 고를 수 있습니다."
        );
        Instant now = clock.instant();
        // 공개 대기 시간이 지나 카드가 다시 뒤집혔다면 먼저 알립니다. 그 뒤 방 버전을 비교합니다.
        if (room.advance(now)) {
            publisher.publishChange(room);
        }
        requireLatestGame(
            room,
            request.revision(),
            "방 상태가 변경되었습니다. 최신 카드에서 다시 골라 주세요."
        );
        MemoryMatch match = (MemoryMatch) room.match;
        requireTurn(member.player().playerId(), match.currentPlayerId());
        if (match.resolving()) {
            throw error(
                HttpStatus.CONFLICT,
                "CARDS_REVEALED",
                "두 카드가 다시 뒤집힐 때까지 기다려 주세요."
            );
        }
        try {
            match.select(member.player().playerId(), request.index(), now);
        } catch (IllegalArgumentException exception) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_CARD", exception.getMessage());
        }
        return publishTurn(room);
    }

    // 점프 업의 점프 입력입니다. 방향과 누른 시간만 받고 궤적·벽 반사·안착·가시·추락은 서버가 계산합니다.
    // 검사 순서: 인증 → 게임 종류 → 입력 형식 → 판 번호 → 진행 상태 → 연결 → 방 버전 → 차례 → 점프 재생 중 여부.
    // 누른 시간이 음수이거나 최대 차지 시간보다 길면 오류 대신 0~최대로 보정합니다(JumpUpPhysics.clampCharge).
    RoomView jump(Room room, Member member, JumpRequest request) {
        requireGame(room, GameType.JUMP_UP, "점프 업 방에서만 점프할 수 있습니다.");
        JumpDirection direction = parseJumpDirection(request);
        if (
            direction == null ||
            request.chargeMillis() == null ||
            request.chargeMillis().isNaN() ||
            request.gameNumber() == null ||
            request.gameNumber() < 1 ||
            request.revision() == null ||
            request.revision() < 0
        ) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_JUMP",
                "점프 방향(LEFT·RIGHT), 누른 시간, 게임 번호, 방 버전을 확인해 주세요."
            );
        }
        requireLiveGame(room, request.gameNumber(), "진행 중인 점프 업에서만 점프할 수 있습니다.");
        // 같은 화면에서 두 번 보낸 입력이나 이미 처리된 뒤 늦게 도착한 입력을 거절합니다.
        requireLatestGame(
            room,
            request.revision(),
            "방 상태가 변경되었습니다. 최신 화면에서 다시 뛰어 주세요."
        );
        JumpUpMatch match = (JumpUpMatch) room.match;
        requireTurn(member.player().playerId(), match.currentPlayerId());
        Instant now = clock.instant();
        // 직전 점프를 화면에서 재생하는 동안 들어온 입력은 받지 않습니다.
        if (match.jumping(now)) {
            throw error(
                HttpStatus.CONFLICT,
                "JUMP_IN_PROGRESS",
                "점프가 끝난 뒤 다시 뛰어 주세요."
            );
        }
        match.jump(member.player().playerId(), direction, request.chargeMillis(), now);
        return publishTurn(room);
    }

    // 점프 방향 이름을 값으로 바꿉니다. 형식이 틀리면 null입니다. 예: "LEFT"는 허용, "left"·"UP"은 거절.
    private static JumpDirection parseJumpDirection(JumpRequest request) {
        if (request == null || request.direction() == null) {
            return null;
        }
        try {
            return JumpDirection.valueOf(request.direction());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    // 스택 타워의 떨어뜨리기 입력입니다. 위치는 받지 않고, 화면에서 누른 시각(허용 범위 안으로 보정)으로 움직이는 층의 위치를 계산합니다.
    // 검사 순서: 인증 → 게임 종류 → 입력 형식 → 판 번호 → 진행 상태 → 연결 → 본 횟수 → 차례 → 층이 움직이는 중인지.
    // 방 버전(revision) 대신 떨어뜨린 횟수로 오래된 입력을 가립니다. 연결 상태 변경처럼 판과 무관한 갱신 때문에 입력이 거절되면 안 되기 때문입니다.
    RoomView drop(Room room, Member member, DropRequest request) {
        requireGame(room, GameType.STACK_TOWER, "스택 타워 방에서만 층을 떨어뜨릴 수 있습니다.");
        if (
            request == null ||
            request.gameNumber() == null ||
            request.gameNumber() < 1 ||
            request.dropCount() == null ||
            request.dropCount() < 0 ||
            (request.pressedAt() != null && request.pressedAt() < 0)
        ) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_DROP",
                "게임 번호와 떨어뜨린 횟수, 누른 시각을 확인해 주세요."
            );
        }
        requireLiveGame(
            room,
            request.gameNumber(),
            "진행 중인 스택 타워에서만 층을 떨어뜨릴 수 있습니다."
        );
        StackTowerMatch match = (StackTowerMatch) room.match;
        // 이미 처리된 뒤 늦게 도착한 입력이나 같은 화면에서 두 번 보낸 입력을 거절합니다.
        if (request.dropCount() != match.dropCount()) {
            throw error(
                HttpStatus.CONFLICT,
                "STALE_ROOM",
                "방 상태가 변경되었습니다. 최신 화면에서 다시 눌러 주세요."
            );
        }
        requireTurn(member.player().playerId(), match.currentPlayerId());
        Instant now = clock.instant();
        // 층이 아직 움직이기 전(시작 대기·직전 장면 재생 중)에는 받지 않습니다.
        if (!match.ready(now)) {
            throw error(
                HttpStatus.CONFLICT,
                "BLOCK_NOT_MOVING",
                "층이 움직이기 시작한 뒤에 눌러 주세요."
            );
        }
        // 누른 시각이 없으면 도착 시각으로 판정합니다. 있으면 StackTowerMatch가 허용 범위 안으로 맞춥니다.
        Instant pressedAt =
            request.pressedAt() == null ? now : Instant.ofEpochMilli(request.pressedAt());
        match.drop(member.player().playerId(), now, pressedAt);
        return publishTurn(room);
    }

    // 오목의 쌍삼 허용 여부는 그 판의 흑(선공)이 첫 수를 두기 전에만 정할 수 있습니다.
    // 검사 순서: 인증 → 게임 종류 → 입력 형식 → 판 번호 → 진행 상태 → 연결 → 흑 여부 → 첫 수 전.
    RoomView omokOptions(Room room, Member member, OmokOptionsRequest request) {
        requireGame(room, GameType.OMOK, "오목 방이 아닙니다.");
        if (
            request == null ||
            request.allowDoubleThree() == null ||
            request.gameNumber() == null ||
            request.gameNumber() < 1
        ) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_OPTION",
                "쌍삼 허용 여부와 게임 번호가 필요합니다."
            );
        }
        requireLiveGame(
            room,
            request.gameNumber(),
            "진행 중인 오목에서만 규칙을 정할 수 있습니다."
        );
        if (!"black".equals(member.player().color())) {
            throw error(
                HttpStatus.CONFLICT,
                "NOT_FIRST_PLAYER",
                "흑(선공)만 쌍삼 규칙을 정할 수 있어요."
            );
        }
        OmokMatch match = (OmokMatch) room.match;
        if (match.started()) {
            throw error(
                HttpStatus.CONFLICT,
                "GAME_STARTED",
                "첫 수를 둔 뒤에는 규칙을 바꿀 수 없어요."
            );
        }
        // 같은 값을 다시 보내면 버전을 올리거나 상대에게 중복 알림을 보내지 않습니다.
        return publisher.publishIfChanged(
            room,
            match.setAllowDoubleThree(request.allowDoubleThree())
        );
    }

    // 게임 종류가 맞는지 확인합니다. 예: 두더지 방에 종 입력을 보낸 경우 WRONG_GAME으로 거절합니다.
    private static void requireGame(Room room, GameType gameType, String message) {
        if (room.gameType != gameType) {
            throw error(HttpStatus.CONFLICT, "WRONG_GAME", message);
        }
    }

    // 판 번호를 함께 보내는 게임 입력이 공통으로 거치는 검사입니다.
    // 순서: 판 번호(STALE_GAME) → 진행 상태(NOT_PLAYING) → 두 사람 연결(PLAYER_DISCONNECTED).
    // 예: 재대결 직전 화면의 입력은 STALE_GAME, 끝난 판의 입력은 NOT_PLAYING, 상대가 끊긴 동안의 입력은 PLAYER_DISCONNECTED입니다.
    private static void requireLiveGame(Room room, int gameNumber, String notPlayingMessage) {
        requireCurrentGame(room, gameNumber);
        requirePlaying(room, notPlayingMessage);
        requireConnected(room);
    }

    // 화면이 본 방 버전(revision) 뒤로 판 내용이 바뀌었으면 늦은 입력으로 보고 거절합니다.
    // - 같은 화면에서 두 번 보낸 입력: 첫 입력이 판을 바꿔 gameRevision이 올라갔으므로 두 번째는 거절됩니다.
    // - 상대가 재접속하는 동안 보낸 입력: revision만 올랐고 판은 그대로이므로 받습니다.
    // - 서버가 아직 보내지 않은 미래 버전: 잘못된 요청이므로 거절합니다.
    private static void requireLatestGame(Room room, int revision, String message) {
        if (revision < room.gameRevision || revision > room.revision) {
            throw error(HttpStatus.CONFLICT, "STALE_ROOM", message);
        }
    }

    // 차례가 있는 게임에서 자기 차례가 아닌 사람의 입력은 판을 바꾸지 않고 거절합니다.
    // 턴제 판 게임은 돌 색으로, 카드·점프 업·스택 타워는 참가자 ID로 차례를 비교합니다.
    private static void requireTurn(String mine, String current) {
        if (!mine.equals(current)) {
            throw error(HttpStatus.CONFLICT, "NOT_YOUR_TURN", "상대방의 차례입니다.");
        }
    }

    // 차례가 있는 게임에서 입력을 판에 반영한 뒤 부릅니다.
    // 게임이 끝났다면 방도 finished로 바꾸고, 성공한 변경에 대해서만 버전을 올려 알립니다.
    private RoomView publishTurn(Room room) {
        room.status = room.match.finished() ? RoomStatus.FINISHED : RoomStatus.PLAYING;
        return publisher.publishChange(room);
    }
}
