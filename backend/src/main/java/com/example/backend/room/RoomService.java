package com.example.backend.room;

import com.example.backend.bell.BellMatch;
import com.example.backend.connectfour.ConnectFourMatch;
import com.example.backend.game.GameMatch;
import com.example.backend.game.GameType;
import com.example.backend.game.TurnBoardMatch;
import com.example.backend.jumpup.JumpDirection;
import com.example.backend.jumpup.JumpUpMatch;
import com.example.backend.memory.MemoryMatch;
import com.example.backend.mole.MoleMatch;
import com.example.backend.omok.OmokMatch;
import com.example.backend.othello.OthelloMatch;
import com.example.backend.pong.PongMatch;
import com.example.backend.room.RoomDtos.Admission;
import com.example.backend.room.RoomDtos.CardRequest;
import com.example.backend.room.RoomDtos.DirectionRequest;
import com.example.backend.room.RoomDtos.DropRequest;
import com.example.backend.room.RoomDtos.ForfeitRequest;
import com.example.backend.room.RoomDtos.GameChangeConfirmRequest;
import com.example.backend.room.RoomDtos.GameChangeRequest;
import com.example.backend.room.RoomDtos.HitRequest;
import com.example.backend.room.RoomDtos.JumpRequest;
import com.example.backend.room.RoomDtos.MoveRequest;
import com.example.backend.room.RoomDtos.OmokOptionsRequest;
import com.example.backend.room.RoomDtos.PaddleRequest;
import com.example.backend.room.RoomDtos.Player;
import com.example.backend.room.RoomDtos.Preview;
import com.example.backend.room.RoomDtos.ReadyRequest;
import com.example.backend.room.RoomDtos.RematchDeclineRequest;
import com.example.backend.room.RoomDtos.RematchRequest;
import com.example.backend.room.RoomDtos.RingRequest;
import com.example.backend.room.RoomDtos.RoomView;
import com.example.backend.room.ready.ReadyPlayers;
import com.example.backend.room.realtime.RoomUpdates;
import com.example.backend.room.recovery.RecoveryPolicy;
import com.example.backend.room.recovery.RoomPresence;
import com.example.backend.snake.Direction;
import com.example.backend.snake.SnakeMatch;
import com.example.backend.stacktower.StackTowerMatch;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 방 생성부터 퇴장까지의 업무 규칙을 담당합니다. 컨트롤러는 HTTP를, 이 서비스는 방 상태를 관리합니다.
 * 현재 저장소는 서버 메모리이므로 서버 재시작 시 사라지며 여러 서버 간 공유되지 않습니다.
 * public 메서드의 synchronized는 이 서비스 객체의 잠금을 공유합니다.
 * 한 요청의 검사와 변경이 끝나기 전에 다른 요청이 끼어들어 정원/차례를 깨뜨리지 못하게 합니다.
 */
@Service
public class RoomService {

    // 초대 코드는 사람이 읽기 쉽게 I/O/0/1을 제외합니다. 비밀 참가 토큰과는 별개입니다.
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final Duration LIFETIME = Duration.ofHours(6);
    // 닫힌 방은 참가자가 새로고침해도 최종 결과를 볼 수 있도록 20분만 보관한 뒤 저장소에서 지웁니다.
    private static final Duration CLOSED_RETENTION = Duration.ofMinutes(20);
    private static final int MAX_ROOMS = 1000;
    // 한 IP가 동시에 열어 둘 수 있는 방의 수입니다. 한 사람이 정원(MAX_ROOMS)을 혼자 채우지 못하게 합니다.
    private static final int MAX_OPEN_ROOMS_PER_IP = 50;
    // 방 코드 → 서버 내부 방 객체. 접근은 아래의 동기화된 메서드를 통해서만 합니다.
    private final Map<String, Room> rooms = new HashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final RandomGenerator gameRandom;
    private final Clock clock;
    private final RoomUpdates updates;
    private final RecoveryPolicy recovery;

    // 테스트에서 바로 만들어 쓰는 기본 생성자입니다. 운영(Spring)은 아래 @Autowired 생성자를 씁니다.
    // 다른 패키지의 테스트(room.forfeit, room.rematch 등)도 쓰므로 public으로 둡니다.
    public RoomService() {
        this(Clock.systemUTC(), new RoomUpdates(), RecoveryPolicy.DEFAULT);
    }

    RoomService(Clock clock) {
        this(clock, new RoomUpdates(), RecoveryPolicy.DEFAULT);
    }

    // Spring은 @Autowired 생성자로 같은 알림 관리자와 복구 정책을 전달해 줍니다.
    @Autowired
    public RoomService(RoomUpdates updates, RecoveryPolicy recovery) {
        this(Clock.systemUTC(), updates, recovery);
    }

    RoomService(Clock clock, RoomUpdates updates, RecoveryPolicy recovery) {
        this(clock, updates, recovery, new SecureRandom());
    }

    // 규칙 테스트는 배치를 재현할 수 있습니다. 방 코드와 인증 토큰은 항상 별도의 보안 난수를 씁니다.
    RoomService(
        Clock clock,
        RoomUpdates updates,
        RecoveryPolicy recovery,
        RandomGenerator gameRandom
    ) {
        this.clock = clock;
        this.updates = updates;
        this.recovery = recovery;
        this.gameRandom = gameRandom;
    }

    // 테스트에서 쓰는 생성 경로입니다. 만든 사람의 IP를 모르므로 IP별 제한을 적용하지 않습니다.
    public synchronized Admission create(String nickname, String gameType) {
        return create(nickname, gameType, null);
    }

    // 게임 종류·닉네임 검증 → 만료 방 정리 → 고유 코드 발급 → 흑 참가자 등록 순으로 방을 생성합니다.
    // HTTP 요청은 컨트롤러가 찾은 사용자 IP(clientIp)를 함께 넘깁니다.
    public synchronized Admission create(String nickname, String gameType, String clientIp) {
        // 게임 종류는 주소에서 정해지므로 항상 있어야 합니다. 없거나 모르는 이름이면 INVALID_GAME입니다.
        GameType type = gameTypeOf(gameType);
        String name = validateNickname(nickname);
        // 생성 시 만료 데이터를 정리하고 최대 개수를 제한해 메모리가 계속 늘지 않도록 합니다.
        expireDisconnectedRooms();
        // 한 IP가 열린 방을 너무 많이 잡아 두면 다른 사람이 방을 만들 수 없게 됩니다.
        // 닫힌 방은 세지 않으므로, 나가거나 복귀 기한이 지나 방이 닫히면 다시 만들 수 있습니다.
        if (clientIp != null && openRoomsCreatedBy(clientIp) >= MAX_OPEN_ROOMS_PER_IP) {
            throw error(
                HttpStatus.TOO_MANY_REQUESTS,
                "ROOM_CREATE_LIMIT",
                "이 네트워크에서 만든 방이 너무 많습니다. 사용하지 않는 방을 나간 뒤 다시 시도해 주세요."
            );
        }
        // 정원이 찼더라도 결과 보관용으로 남은 닫힌 방이 있으면 그 자리를 비워 새 방을 받습니다.
        // 진행 중이거나 대기 중인 방만으로 가득 찬 경우에만 거절합니다.
        if (rooms.size() >= MAX_ROOMS && !evictOldestClosedRoom()) {
            throw error(
                HttpStatus.SERVICE_UNAVAILABLE,
                "ROOM_LIMIT",
                "현재 방이 많습니다. 잠시 후 다시 시도해 주세요."
            );
        }
        String code;
        // 난수라도 중복 가능성이 있으므로 실제 저장소에서 사용 중인지 확인합니다.
        do {
            code = generateCode();
        } while (rooms.containsKey(code));
        Room room = new Room(code, clock.instant().plus(LIFETIME), type);
        room.creatorIp = clientIp;
        Member host = member(name, "black");
        room.members.add(host);
        room.presence.admit(host.player.playerId(), clock.instant(), recovery.gracePeriod());
        rooms.put(code, room);
        return new Admission(view(room), host.player.playerId(), host.token);
    }

    // 게임별 주소로 다른 게임의 방에 접근하지 못하게 합니다. 방 생성 전에는 종류만 검사합니다.
    public synchronized void requireGameType(String code, String gameType) {
        GameType type = gameTypeOf(gameType);
        if (code != null && lookup(code).gameType != type) {
            throw error(
                HttpStatus.NOT_FOUND,
                "GAME_TYPE_MISMATCH",
                "선택한 게임의 방이 아닙니다. 초대 링크를 확인해 주세요."
            );
        }
    }

    // URL·요청의 게임 이름을 GameType으로 바꿉니다. 지원 게임 목록은 GameType 한곳에서 관리해
    // 방 생성과 조회의 검사 기준이 달라지지 않게 합니다. 모르는 이름은 400 오류로 알립니다.
    private static GameType gameTypeOf(String gameType) {
        try {
            return GameType.fromId(gameType);
        } catch (IllegalArgumentException exception) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_GAME", "지원하지 않는 게임입니다.");
        }
    }

    // 초대받은 사람은 아직 토큰이 없으므로 방장 이름/정원 등 공개 정보만 제공합니다.
    public synchronized Preview preview(String code) {
        Room room = find(code);
        return new Preview(
            room.code,
            room.status.id(),
            room.members.getFirst().player.nickname(),
            room.members.size(),
            room.expiresAt,
            room.gameType.id()
        );
    }

    // 두 번째 참가자를 백으로 등록합니다. 정원 검사와 등록이 같은 잠금 안에서 실행됩니다.
    public synchronized Admission join(String code, String nickname) {
        String name = validateNickname(nickname);
        Room room = find(code);
        if (room.status != RoomStatus.WAITING || room.members.size() >= 2) {
            throw error(HttpStatus.CONFLICT, "ROOM_FULL", "이미 두 사람이 참여한 방입니다.");
        }
        // 같은 방 안에서만 이름 중복을 제한합니다. 참가자 인증에는 이름을 사용하지 않습니다.
        if (
            room.members
                .stream()
                .anyMatch(member -> member.player.nickname().equalsIgnoreCase(name))
        ) {
            throw error(
                HttpStatus.CONFLICT,
                "NICKNAME_TAKEN",
                "이 방에서 사용 중인 닉네임입니다. 다른 이름을 입력해 주세요."
            );
        }
        Member guest = member(name, "white");
        room.members.add(guest);
        room.presence.admit(guest.player.playerId(), clock.instant(), recovery.gracePeriod());
        // 두 명이 모여도 바로 시작하지 않고 대기실(waiting)에 머뭅니다.
        // 참가자가 "준비"를 누르고 방장이 "시작"을 눌러야 게임이 만들어집니다(ready → start).
        // revision 증가를 통해 방장 화면도 새 참가자가 들어온 것을 알 수 있습니다.
        RoomView updated = publishChange(room);
        return new Admission(updated, guest.player.playerId(), guest.token);
    }

    // 대기실에서 방장이 아닌 참가자가 준비/준비 취소를 합니다.
    // 검사 순서: 인증 → 입력 형식 → 대기실 여부 → 방장 여부 → 상태 변경.
    // 연결 여부는 검사하지 않습니다. 시작 후 게임은 두 사람이 모두 연결될 때까지 시간이 흐르지 않기 때문입니다.
    public synchronized RoomView ready(String code, String token, ReadyRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
        if (request == null || request.ready() == null) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_READY", "준비 여부가 필요합니다.");
        }
        requireWaiting(room);
        if (isHost(room, member)) {
            throw error(
                HttpStatus.CONFLICT,
                "HOST_CANNOT_READY",
                "방장은 준비 대신 시작을 눌러 주세요."
            );
        }
        // 같은 상태를 반복 요청하면 버전을 올리거나 알림을 중복 전송하지 않습니다.
        if (!room.ready.setReady(member.player.playerId(), request.ready())) {
            return view(room);
        }
        return publishChange(room);
    }

    // 방장이 "시작"을 누르면 게임을 만듭니다. 다른 참가자가 모두 준비해야 합니다.
    // 준비 취소와 시작이 동시에 와도 같은 잠금 안에서 순서대로 처리되므로, 준비하지 않은 상대와 시작하지 않습니다.
    public synchronized RoomView start(String code, String token) {
        Room room = find(code);
        Member member = authenticate(room, token);
        requireWaiting(room);
        if (!isHost(room, member)) {
            throw error(HttpStatus.FORBIDDEN, "NOT_HOST", "방장만 게임을 시작할 수 있어요.");
        }
        if (room.members.size() < 2) {
            throw error(
                HttpStatus.CONFLICT,
                "NOT_ENOUGH_PLAYERS",
                "친구가 입장한 뒤 시작할 수 있어요."
            );
        }
        // 방장(첫 번째 참가자)을 뺀 나머지만 준비 대상입니다.
        List<String> guestIds = room.members
            .stream()
            .skip(1)
            .map(value -> value.player.playerId())
            .toList();
        if (!room.ready.everyoneReady(guestIds)) {
            throw error(
                HttpStatus.CONFLICT,
                "PLAYERS_NOT_READY",
                "모든 플레이어가 준비 상태여야 합니다."
            );
        }
        // 대기실 준비 상태는 더 이상 쓰지 않으므로 비우고 첫 판을 만듭니다.
        room.ready.clear();
        beginMatch(room);
        return publishChange(room);
    }

    // 준비·시작은 대기실에서만 할 수 있습니다. 이미 시작했거나 끝난 방이면 늦게 도착한 요청으로 보고 거절합니다.
    private void requireWaiting(Room room) {
        if (room.status != RoomStatus.WAITING) {
            throw error(HttpStatus.CONFLICT, "NOT_WAITING", "이미 게임이 시작되었습니다.");
        }
    }

    // 아래 세 검사는 게임 입력 메서드들이 같은 오류 코드로 거절하도록 모아 둔 것입니다.
    // 게임 종류가 맞는지 확인합니다. 예: 두더지 방에 종 입력을 보낸 경우 WRONG_GAME으로 거절합니다.
    private static void requireGame(Room room, GameType gameType, String message) {
        if (room.gameType != gameType) {
            throw error(HttpStatus.CONFLICT, "WRONG_GAME", message);
        }
    }

    // 화면이 본 판 번호가 현재 판과 같은지 확인합니다. 재대결 직전 화면에서 늦게 도착한 입력을 거절합니다.
    private static void requireCurrentGame(Room room, int gameNumber) {
        if (gameNumber != room.gameNumber) {
            throw error(HttpStatus.CONFLICT, "STALE_GAME", "이미 다음 게임으로 바뀌었습니다.");
        }
    }

    // 진행 중인 판에서만 입력을 받습니다. 안내 문구는 게임마다 다르게 넘깁니다.
    private static void requirePlaying(Room room, String message) {
        if (room.status != RoomStatus.PLAYING) {
            throw error(HttpStatus.CONFLICT, "NOT_PLAYING", message);
        }
    }

    // 방을 만든 사람은 항상 members의 첫 번째입니다. 재대결로 돌 색이 바뀌어도 순서는 그대로입니다.
    private static boolean isHost(Room room, Member member) {
        return room.members.getFirst() == member;
    }

    // 전체 보드는 해당 방의 유효한 참가 토큰을 가진 사람에게만 반환합니다.
    public synchronized RoomView state(String code, String token) {
        Room room = lookup(code);
        authenticate(room, token);
        return view(room);
    }

    // 인증 → 구독 등록 → 초기 보드 전달을 같은 잠금 안에서 처리합니다.
    // 별개로 실행하면 최초 조회와 구독 사이에 상대가 둔 수를 놓칠 수 있습니다.
    public synchronized Runnable subscribe(String code, String token, Consumer<RoomView> listener) {
        Room room = lookup(code);
        Member member = authenticate(room, token);
        // 닫힌 방도 기존 참가자는 최종 보드를 복구할 수 있습니다. 새 구독/재대결은 만들지 않습니다.
        if (room.status == RoomStatus.CLOSED) {
            listener.accept(view(room));
            return () -> {};
        }
        String playerId = member.player.playerId();
        String connectionId = UUID.randomUUID().toString();
        Runnable unsubscribe = updates.subscribe(code, listener);
        // 대기실에서 내보낸 참가자의 연결을 바로 끊을 수 있도록 참가자별로 구독 해제 함수를 기억합니다.
        room.subscriptions.computeIfAbsent(playerId, key -> new ArrayList<>()).add(unsubscribe);
        if (room.presence.connect(playerId, connectionId)) {
            publishPresence(room, advanceGame(room, clock.instant()));
        } else {
            listener.accept(view(room));
        }
        return () -> disconnected(room, playerId, connectionId, unsubscribe);
    }

    // 해제 함수는 여러 종료 경로에서 불릴 수 있으므로 실제 마지막 연결이 사라질 때만 알립니다.
    private synchronized void disconnected(
        Room room,
        String playerId,
        String connectionId,
        Runnable unsubscribe
    ) {
        unsubscribe.run();
        forgetSubscription(room, playerId, unsubscribe);
        if (rooms.get(room.code) != room || room.status == RoomStatus.CLOSED) {
            return;
        }
        if (
            room.presence.disconnect(
                playerId,
                connectionId,
                clock.instant(),
                recovery.gracePeriod()
            )
        ) {
            // 게임을 고르던 사람의 연결이 끊기면 주도권을 놓습니다. 두 사람은 결과 화면에 그대로 머물고,
            // 남은 사람은 기존처럼 "상대가 다시 연결되면…" 안내를 봅니다. 돌아온 뒤 다시 게임 변경을 누를 수 있습니다.
            if (playerId.equals(room.gameChooserPlayerId)) {
                room.gameChooserPlayerId = null;
            }
            publishPresence(room, advanceGame(room, clock.instant()));
        }
    }

    // 연결이 정상적으로 끝난 구독은 기억할 필요가 없으므로 목록에서 지웁니다.
    private static void forgetSubscription(Room room, String playerId, Runnable unsubscribe) {
        List<Runnable> owned = room.subscriptions.get(playerId);
        if (owned != null) {
            owned.remove(unsubscribe);
            if (owned.isEmpty()) {
                room.subscriptions.remove(playerId);
            }
        }
    }

    // 방에서 나간 참가자의 실시간 구독을 모두 해제합니다. 이후의 방 상태는 그 사람에게 전송되지 않습니다.
    // 연결 자체(소켓)는 다음 ping에서 인증 오류로 닫힙니다. 브라우저는 그 전에 받은 마지막 상태에서
    // 자신이 빠진 것을 보고 스스로 연결을 끝냅니다.
    private static void releaseSubscriptions(Room room, String playerId) {
        List<Runnable> owned = room.subscriptions.remove(playerId);
        if (owned != null) {
            owned.forEach(Runnable::run);
        }
    }

    // 클라이언트가 보낸 완성 보드는 받지 않습니다. 좌표만 받아 서버가 직접 다음 상태를 계산합니다.
    // 턴제 판 게임(오델로·오목·커넥트 4)이 같은 착수 경로를 쓰며, 차례 확인과 규칙 적용은
    // 각 판이 구현한 TurnBoardMatch에 맡깁니다. 그래서 새 턴제 게임을 추가해도 이 메서드는 바뀌지 않습니다.
    public synchronized RoomView move(String code, String token, MoveRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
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
        if (!member.player.color().equals(match.currentTurn())) {
            throw error(HttpStatus.CONFLICT, "NOT_YOUR_TURN", "상대방의 차례입니다.");
        }
        try {
            // 순수 규칙 엔진이 좌표 유효성과 종료를 계산합니다.
            // 오델로는 뒤집기·패스를, 오목은 다섯 목·장목·쌍삼 금수를,
            // 커넥트 4는 말이 놓일 행·가득 찬 열·네 개 연결을 판정합니다.
            // 열만 고르는 게임은 row를 쓰지 않으므로 보내지 않았으면 0을 넘깁니다.
            match.play(columnOnly && request.row() == null ? 0 : request.row(), request.col());
        } catch (IllegalArgumentException exception) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_MOVE", exception.getMessage());
        }
        // 게임이 끝났다면 방도 finished로 바꾸고 성공한 변경에 대해서만 버전을 증가시킵니다.
        room.status = room.match.finished() ? RoomStatus.FINISHED : RoomStatus.PLAYING;
        // 패스와 종료도 새 보드에 포함되므로 같은 상태 메시지 하나로 두 화면을 동기화합니다.
        return publishChange(room);
    }

    // 본인 인증 → 입력 검사 → 현재 시각 반영 → 득점 계산 순으로 두더지 입력을 처리합니다.
    // 다른 HTTP 게임 입력과 같이, 처리 시작 시점에 진행 중이 아니면 NOT_PLAYING으로 거절합니다.
    // 처리 중에 30초가 다 되어 끝나는 경우는 오류 없이 종료된 최신 상태를 돌려줍니다.
    public synchronized RoomView hit(String code, String token, HitRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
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
        requireCurrentGame(room, request.gameNumber());
        requirePlaying(room, "진행 중인 두더지 잡기에서만 두더지를 잡을 수 있습니다.");
        requireConnected(room);
        Instant now = clock.instant();
        boolean changed = advanceGame(room, now);
        if (room.status == RoomStatus.PLAYING) {
            // 앞에서 시간이 갱신됐어도 클릭 처리는 반드시 실행해야 합니다.
            MoleMatch match = (MoleMatch) room.match;
            boolean hitChanged = match.hit(
                member.player.playerId(),
                request.hole(),
                request.moleId(),
                now
            );
            changed = changed || hitChanged;
        }
        if (changed) {
            // 변경 알림에 사용한 스냅샷을 응답에서도 재사용해 판을 다시 복사하지 않습니다.
            return publishChange(room);
        }
        return view(room);
    }

    // 시간 입력을 신뢰하지 않고 서버의 같은 잠금 안에서 두 사람의 첫 입력을 각각 확정합니다.
    // 두더지 잡기와 같이 처리 시작 시점에 진행 중이 아니면 NOT_PLAYING으로 거절하고,
    // 처리 중에 마감 시각이 지나 끝나는 경우는 오류 없이 종료된 최신 상태를 돌려줍니다.
    public synchronized RoomView ring(String code, String token, RingRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
        requireGame(room, GameType.BELL, "타이밍 벨 방이 아닙니다.");
        if (request == null || request.gameNumber() == null || request.gameNumber() < 1) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_RING", "게임 번호가 필요합니다.");
        }
        requireCurrentGame(room, request.gameNumber());
        requirePlaying(room, "진행 중인 타이밍 벨에서만 종을 칠 수 있습니다.");
        requireConnected(room);
        // 마감 직전에도 기한 검사와 입력 기록에 정확히 같은 시각을 사용합니다.
        Instant now = clock.instant();
        BellMatch match = (BellMatch) room.match;
        boolean changed = advanceGame(room, now);
        if (!match.finished() && !match.canRing(now)) {
            throw error(
                HttpStatus.CONFLICT,
                "BELL_NOT_STARTED",
                "시작! 안내 뒤에 종을 눌러 주세요."
            );
        }
        boolean rang = match.ring(member.player.playerId(), now);
        if (match.finished()) {
            room.status = RoomStatus.FINISHED;
        }
        if (changed || rang) {
            return publishChange(room);
        }
        return view(room);
    }

    // HTTP 패들 입력입니다. 목표만 바꾸므로 요청을 많이 보내도 물리 시간이 추가로 흐르지 않습니다.
    // 브라우저는 소켓 입력(steerPaddle)을 씁니다. 이 경로는 응답으로 최신 상태와 오류 이유를 바로 받아야 하는
    // 호출(서버·e2e 테스트, 개발 중 직접 호출)을 위해 남겨 둡니다. 잘못된 입력은 오류로 알립니다.
    public synchronized RoomView paddle(String code, String token, PaddleRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
        requireGame(room, GameType.PONG, "퐁 방에서만 패들을 움직일 수 있습니다.");
        if (!validPaddle(request)) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_PADDLE",
                "패들 위치와 게임 번호를 확인해 주세요."
            );
        }
        requireCurrentGame(room, request.gameNumber());
        // 진행 중(PLAYING)인 방은 항상 판(match)이 만들어져 있습니다.
        requirePlaying(room, "진행 중인 퐁에서만 움직일 수 있습니다.");
        requireConnected(room);
        // 새 목표가 지난 프레임에 소급 적용되지 않도록 먼저 현재 시각까지 진행합니다.
        PongMatch match = (PongMatch) room.match;
        boolean changed = advanceGame(room, clock.instant());
        if (!match.finished()) {
            match.target(member.player.playerId(), request.targetX());
        }
        if (changed) {
            return publishChange(room);
        }
        return view(room);
    }

    // 소켓 패들 입력입니다. 목표 x만 바꾸고 응답·방송은 하지 않습니다.
    // 실제 이동과 상태 전송은 20ms tick이 맡으므로 입력이 잦아도 방송 횟수는 늘지 않습니다.
    // 처리할 수 없는 입력은 이유와 관계없이 오류 없이 버립니다.
    // - 지난 판, 경기 외 시간, 연결 대기 중에 늦게 도착한 입력: 정상 플레이 중에도 생깁니다.
    // - 형식이 잘못된 입력, 다른 게임 방으로 보낸 입력: 클라이언트 버그지만, 입력 하나 때문에
    //   소켓을 끊으면 화면 전체가 "참여할 수 없어요"로 바뀌므로 버리기만 합니다. 다음 입력이 곧 다시 옵니다.
    // 방이 닫혔거나 토큰이 틀린 경우(find·authenticate의 오류)는 복구할 수 없으므로 그대로 오류로 알립니다.
    public synchronized void steerPaddle(String code, String token, PaddleRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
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
        match.target(member.player.playerId(), request.targetX());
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
    public synchronized RoomView direction(String code, String token, DirectionRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
        requireGame(room, GameType.SNAKE, "뱀 대결 방에서만 방향을 바꿀 수 있습니다.");
        Direction direction = parseDirection(request);
        if (direction == null) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_DIRECTION",
                "방향(UP·DOWN·LEFT·RIGHT)과 게임 번호를 확인해 주세요."
            );
        }
        requireCurrentGame(room, request.gameNumber());
        // 진행 중(PLAYING)인 방은 항상 판(match)이 만들어져 있습니다.
        requirePlaying(room, "진행 중인 뱀 대결에서만 방향을 바꿀 수 있습니다.");
        requireConnected(room);
        // 새 방향이 이미 지난 전진에 소급 적용되지 않도록 먼저 현재 시각까지 진행합니다.
        SnakeMatch match = (SnakeMatch) room.match;
        boolean changed = advanceGame(room, clock.instant());
        if (!match.finished()) {
            match.turn(member.player.playerId(), direction);
        }
        if (changed) {
            return publishChange(room);
        }
        return view(room);
    }

    // 소켓 방향 입력입니다. 방향만 예약하고 응답·방송은 하지 않습니다. 실제 전진과 상태 전송은 tick이 맡습니다.
    // 처리할 수 없는 입력(늦은 입력, 잘못된 형식, 다른 게임 방)은 퐁의 steerPaddle과 같은 이유로 오류 없이 버립니다.
    public synchronized void steerSnake(String code, String token, DirectionRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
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
        match.turn(member.player.playerId(), direction);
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
    public synchronized RoomView selectCard(String code, String token, CardRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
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
        requireCurrentGame(room, request.gameNumber());
        requirePlaying(room, "진행 중인 게임에서만 카드를 고를 수 있습니다.");
        requireConnected(room);
        Instant now = clock.instant();
        if (advanceGame(room, now)) publishChange(room);
        requireLatestGame(
            room,
            request.revision(),
            "방 상태가 변경되었습니다. 최신 카드에서 다시 골라 주세요."
        );
        MemoryMatch match = (MemoryMatch) room.match;
        if (!member.player.playerId().equals(match.currentPlayerId())) {
            throw error(HttpStatus.CONFLICT, "NOT_YOUR_TURN", "상대방의 차례입니다.");
        }
        if (match.resolving()) {
            throw error(
                HttpStatus.CONFLICT,
                "CARDS_REVEALED",
                "두 카드가 다시 뒤집힐 때까지 기다려 주세요."
            );
        }
        try {
            match.select(member.player.playerId(), request.index(), now);
        } catch (IllegalArgumentException exception) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_CARD", exception.getMessage());
        }
        room.status = match.finished() ? RoomStatus.FINISHED : RoomStatus.PLAYING;
        return publishChange(room);
    }

    // 점프 업의 점프 입력입니다. 방향과 누른 시간만 받고 궤적·벽 반사·안착·가시·추락은 서버가 계산합니다.
    // 검사 순서: 인증 → 게임 종류 → 입력 형식 → 판 번호 → 진행 상태 → 연결 → 방 버전 → 차례 → 점프 재생 중 여부.
    // 누른 시간이 음수이거나 최대 차지 시간보다 길면 오류 대신 0~최대로 보정합니다(JumpUpPhysics.clampCharge).
    public synchronized RoomView jump(String code, String token, JumpRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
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
        requireCurrentGame(room, request.gameNumber());
        requirePlaying(room, "진행 중인 점프 업에서만 점프할 수 있습니다.");
        requireConnected(room);
        // 같은 화면에서 두 번 보낸 입력이나 이미 처리된 뒤 늦게 도착한 입력을 거절합니다.
        requireLatestGame(
            room,
            request.revision(),
            "방 상태가 변경되었습니다. 최신 화면에서 다시 뛰어 주세요."
        );
        JumpUpMatch match = (JumpUpMatch) room.match;
        // 자기 차례가 아닌 사람의 입력은 판을 바꾸지 않고 거절합니다.
        if (!member.player.playerId().equals(match.currentPlayerId())) {
            throw error(HttpStatus.CONFLICT, "NOT_YOUR_TURN", "상대방의 차례입니다.");
        }
        Instant now = clock.instant();
        // 직전 점프를 화면에서 재생하는 동안 들어온 입력은 받지 않습니다.
        if (match.jumping(now)) {
            throw error(
                HttpStatus.CONFLICT,
                "JUMP_IN_PROGRESS",
                "점프가 끝난 뒤 다시 뛰어 주세요."
            );
        }
        match.jump(member.player.playerId(), direction, request.chargeMillis(), now);
        room.status = match.finished() ? RoomStatus.FINISHED : RoomStatus.PLAYING;
        return publishChange(room);
    }

    // 스택 타워의 떨어뜨리기 입력입니다. 위치는 받지 않고, 화면에서 누른 시각(허용 범위 안으로 보정)으로 움직이는 층의 위치를 계산합니다.
    // 검사 순서: 인증 → 게임 종류 → 입력 형식 → 판 번호 → 진행 상태 → 연결 → 본 횟수 → 차례 → 층이 움직이는 중인지.
    // 방 버전(revision) 대신 떨어뜨린 횟수로 오래된 입력을 가립니다. 연결 상태 변경처럼 판과 무관한 갱신 때문에 입력이 거절되면 안 되기 때문입니다.
    public synchronized RoomView drop(String code, String token, DropRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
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
        requireCurrentGame(room, request.gameNumber());
        requirePlaying(room, "진행 중인 스택 타워에서만 층을 떨어뜨릴 수 있습니다.");
        requireConnected(room);
        StackTowerMatch match = (StackTowerMatch) room.match;
        // 이미 처리된 뒤 늦게 도착한 입력이나 같은 화면에서 두 번 보낸 입력을 거절합니다.
        if (request.dropCount() != match.dropCount()) {
            throw error(
                HttpStatus.CONFLICT,
                "STALE_ROOM",
                "방 상태가 변경되었습니다. 최신 화면에서 다시 눌러 주세요."
            );
        }
        // 자기 차례가 아닌 사람의 입력은 판을 바꾸지 않고 거절합니다.
        if (!member.player.playerId().equals(match.currentPlayerId())) {
            throw error(HttpStatus.CONFLICT, "NOT_YOUR_TURN", "상대방의 차례입니다.");
        }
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
        match.drop(member.player.playerId(), now, pressedAt);
        room.status = match.finished() ? RoomStatus.FINISHED : RoomStatus.PLAYING;
        return publishChange(room);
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

    // 오목의 쌍삼 허용 여부는 그 판의 흑(선공)이 첫 수를 두기 전에만 정할 수 있습니다.
    // 검사 순서: 인증 → 게임 종류 → 입력 형식 → 판 번호 → 진행 상태 → 연결 → 흑 여부 → 첫 수 전.
    public synchronized RoomView omokOptions(
        String code,
        String token,
        OmokOptionsRequest request
    ) {
        Room room = find(code);
        Member member = authenticate(room, token);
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
        requireCurrentGame(room, request.gameNumber());
        requirePlaying(room, "진행 중인 오목에서만 규칙을 정할 수 있습니다.");
        requireConnected(room);
        if (!"black".equals(member.player.color())) {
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
        if (!match.setAllowDoubleThree(request.allowDoubleThree())) {
            return view(room);
        }
        return publishChange(room);
    }

    // 진행 중인 판을 기권합니다. 기권한 사람이 지고 상대가 이기며, 정상 종료와 같이 방이 finished로 바뀌므로
    // 결과 화면과 재대결(rematch) 흐름을 그대로 이어서 씁니다.
    // 검사 순서: 인증 → 입력 형식 → 판 번호 → 현재 시각까지 진행 → 진행 상태 → 기권 처리.
    // 연결 여부는 검사하지 않습니다. 기권은 요청한 사람에게만 불리하므로 상대가 끊겨 있어도 받아 줍니다.
    public synchronized RoomView forfeit(String code, String token, ForfeitRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
        if (request == null || request.gameNumber() == null || request.gameNumber() < 1) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_FORFEIT", "게임 번호가 필요합니다.");
        }
        requireCurrentGame(room, request.gameNumber());
        // 시간이 흐르는 게임은 요청 직전에 이미 끝났을 수 있습니다. 먼저 현재 시각까지 진행해
        // 정상 종료된 판을 기권 결과로 덮어쓰지 않게 합니다.
        if (advanceGame(room, clock.instant())) {
            publishChange(room);
        }
        requirePlaying(room, "진행 중인 게임에서만 기권할 수 있습니다.");
        room.match.forfeit(member.player.playerId(), member.player.color());
        room.forfeitPlayerId = member.player.playerId();
        room.status = RoomStatus.FINISHED;
        return publishChange(room);
    }

    // 두 기기가 같은 게임 번호로 동시에 동의해도 잠금 안에서 순서대로 반영되므로 한 번만 시작합니다.
    // revision을 입력으로 받으면 첫 동의가 버전을 올려 두 번째 정상 동의까지 거절되므로 gameNumber를 씁니다.
    public synchronized RoomView rematch(String code, String token, RematchRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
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
        if (!room.rematch.setReady(member.player.playerId(), request.ready())) {
            return view(room);
        }
        // 새 재대결 요청이 들어오면 지난 거절 안내는 더 이상 보여 주지 않습니다.
        if (request.ready()) {
            room.rematchDeclinedPlayerId = null;
        }
        List<String> playerIds = room.members
            .stream()
            .map(value -> value.player.playerId())
            .toList();
        // 두 참가자가 모두 있어야 하고, 두 사람 모두 동의했을 때만 다음 판을 시작합니다.
        if (playerIds.size() == 2 && room.rematch.everyoneReady(playerIds)) {
            startNextGame(room);
        }
        return publishChange(room);
    }

    // 상대의 재대결 요청을 거절합니다. 상대의 동의만 지우고 두 사람은 결과 화면에 그대로 남습니다.
    // 검사 순서: 인증 → 입력 형식 → 끝난 현재 판인지 → 상대의 요청이 있는지.
    // 상대의 요청이 이미 없다면(취소했거나 이미 거절함) 아무것도 바꾸지 않고 현재 상태를 돌려줍니다.
    public synchronized RoomView declineRematch(
        String code,
        String token,
        RematchDeclineRequest request
    ) {
        Room room = find(code);
        Member member = authenticate(room, token);
        if (request == null || request.gameNumber() == null || request.gameNumber() < 1) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_REMATCH", "게임 번호가 필요합니다.");
        }
        requireFinishedGame(room, request.gameNumber(), "게임이 끝난 뒤 거절할 수 있습니다.");
        Member opponent = opponentOf(room, member);
        if (opponent == null || !room.rematch.setReady(opponent.player.playerId(), false)) {
            return view(room);
        }
        room.rematchDeclinedPlayerId = member.player.playerId();
        return publishChange(room);
    }

    // 끝난 판에서 다음 게임을 고르는 주도권을 잡거나 놓습니다. 먼저 처리된 한 사람만 고를 수 있습니다.
    // 검사 순서: 인증 → 입력 형식 → 끝난 현재 판인지 → (잡을 때) 연결 → 재대결 요청 없음 → 다른 사람이 고르는 중이 아님.
    // 두 사람이 동시에 눌러도 잠금 안에서 순서대로 처리되므로 늦은 쪽은 GAME_CHANGE_IN_PROGRESS를 받습니다.
    public synchronized RoomView gameChange(String code, String token, GameChangeRequest request) {
        Room room = find(code);
        Member member = authenticate(room, token);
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
        String playerId = member.player.playerId();
        if (!request.choosing()) {
            // 본인이 고르던 중일 때만 취소합니다. 이미 놓았거나 상대가 고르는 중이면 아무것도 바꾸지 않습니다.
            if (!playerId.equals(room.gameChooserPlayerId)) {
                return view(room);
            }
            room.gameChooserPlayerId = null;
            return publishChange(room);
        }
        // 같은 사람이 다시 보내면(새로고침 후 재전송 등) 이미 고르는 중이므로 그대로 둡니다.
        if (playerId.equals(room.gameChooserPlayerId)) {
            return view(room);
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
        return publishChange(room);
    }

    // 고르던 사람이 확인을 누르면 같은 방(같은 코드·참가자·토큰)을 새 게임의 대기실로 바꿉니다.
    // 검사 순서: 인증 → 입력 형식 → 끝난 현재 판인지 → 고르는 사람인지 → 게임 종류 → 연결.
    public synchronized RoomView confirmGameChange(
        String code,
        String token,
        GameChangeConfirmRequest request
    ) {
        Room room = find(code);
        Member member = authenticate(room, token);
        if (request == null || request.gameNumber() == null || request.gameNumber() < 1) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_GAME_CHANGE",
                "게임 번호와 바꿀 게임이 필요합니다."
            );
        }
        requireFinishedGame(room, request.gameNumber(), "게임이 끝난 뒤 게임을 바꿀 수 있습니다.");
        if (!member.player.playerId().equals(room.gameChooserPlayerId)) {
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
        return publishChange(room);
    }

    // 방을 새 게임의 대기실로 되돌립니다. 이후 흐름은 첫 판과 같습니다(참가자 준비 → 방장 시작).
    // - gameNumber를 올려 지난 게임 화면에서 늦게 도착한 입력·재대결 요청을 STALE_GAME으로 거절합니다.
    // - 돌 색은 방장 흑, 참가자 백으로 되돌립니다. 지난 게임의 재대결로 바뀐 선공이 새 게임에 이어지지 않게 합니다.
    // - 방장은 그대로 첫 번째 참가자입니다. 게임을 고른 사람이 참가자여도 시작은 방장이 누릅니다.
    private void changeGame(Room room, GameType next) {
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

    // 참가 ID·닉네임·토큰은 그대로 두고 돌 색만 바꿉니다.
    // Member와 Player는 값을 바꿀 수 없는 객체이므로 같은 자리에 새 객체를 넣습니다.
    private static void recolorMembers(Room room, Function<Member, String> colorOf) {
        room.members.replaceAll(member -> {
            Player player = member.player;
            return new Member(
                new Player(player.playerId(), player.nickname(), colorOf.apply(member)),
                member.token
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

    // 두 사람 방에서 요청한 사람의 상대를 찾습니다. 상대가 없으면 null입니다.
    private static Member opponentOf(Room room, Member member) {
        return room.members
            .stream()
            .filter(other -> other != member)
            .findFirst()
            .orElse(null);
    }

    // 참가 ID·닉네임·토큰은 유지하고 돌 색상과 게임 상태만 초기화합니다.
    // 방 전체 revision은 초기화하지 않아 이전 판의 지연 응답이 새 보드를 덮어쓰지 못하게 합니다.
    // 턴제 판 게임(오델로·오목·커넥트 4)은 흑이 선공이므로 흑백을 바꿔 선공을 교대합니다.
    private void startNextGame(Room room) {
        if (room.gameType.turnBoard()) {
            recolorMembers(room, member ->
                "black".equals(member.player.color()) ? "white" : "black"
            );
        }
        // 지난 판의 기권·거절 기록은 새 판에 이어지지 않습니다.
        room.forfeitPlayerId = null;
        room.rematchDeclinedPlayerId = null;
        beginMatch(room);
        room.gameNumber++;
        room.rematch.clear();
    }

    // 첫 판(start)과 재대결(startNextGame)이 같은 순서로 판을 시작합니다.
    // 판을 만든 뒤 바로 현재 시각까지 진행해 두 경우 모두 첫 응답에 시작 시각(카운트다운 등)이 담기게 하고,
    // 그 순간 연결이 끊긴 사람이 있으면 새 판을 처음부터 멈춰 둡니다.
    private void beginMatch(Room room) {
        room.status = RoomStatus.PLAYING;
        initializeMatch(room);
        advanceGame(room, clock.instant());
    }

    // 참가 순서를 유지해 퐁의 첫 서브와 각 게임의 결과 표시 순서가 같게 합니다.
    private void initializeMatch(Room room) {
        List<String> playerIds = room.members
            .stream()
            .map(member -> member.player.playerId())
            .toList();
        room.match = room.gameType.createMatch(playerIds, gameRandom, room.match);
    }

    // 명시적 퇴장입니다. 게임 시작 전(대기실)과 후의 처리가 다릅니다.
    // - 대기실에서 참가자가 나가면: 그 사람만 내보내고 방장은 대기실에 남아 다른 친구를 기다립니다.
    // - 대기실에서 방장이 나가면: 방을 닫고(host_left) 남은 참가자에게 알려 함께 나가게 합니다.
    // - 게임이 시작된 뒤에는: 누가 나가든 방을 닫습니다. 최종 보드는 그대로 보존합니다.
    public synchronized void leave(String code, String token) {
        Room room = find(code);
        Member member = authenticate(room, token);
        if (room.status == RoomStatus.WAITING) {
            if (isHost(room, member)) {
                closeRoom(room, CloseReason.HOST_LEFT);
            } else {
                removeGuest(room, member);
                // 나간 사람도 이 마지막 상태(자신이 빠진 목록)까지는 받아서 화면을 정리합니다.
                // 그 뒤로는 구독을 해제해 다음 참가자의 정보 등 방 상태를 더 받지 못하게 합니다.
                publishChange(room);
                releaseSubscriptions(room, member.player.playerId());
            }
            return;
        }
        closeRoom(room, CloseReason.LEFT);
    }

    // 대기실에서 참가자 한 명을 내보냅니다. 토큰도 함께 사라지므로 그 사람은 이 방에 다시 요청할 수 없습니다.
    // 자리가 비므로 초대 링크로 다른 사람이 다시 들어올 수 있습니다.
    private void removeGuest(Room room, Member guest) {
        String playerId = guest.player.playerId();
        room.members.remove(guest);
        room.presence.remove(playerId);
        room.ready.setReady(playerId, false);
    }

    // 복귀 기한이 지난 참가자가 있을 때의 처리입니다.
    // 대기실에서는 돌아오지 않은 참가자만 내보내고, 방장이 돌아오지 않은 경우에만 방을 닫습니다.
    // 게임이 시작된 뒤에는 승패 없이 방을 닫습니다.
    private void expireRecovery(Room room, Instant now) {
        if (room.status == RoomStatus.WAITING) {
            List<Member> gone = room.members
                .stream()
                .skip(1)
                .filter(member -> room.presence.expired(member.player.playerId(), now))
                .toList();
            gone.forEach(member -> removeGuest(room, member));
            if (!gone.isEmpty()) {
                publishChange(room);
                // 복귀 기한이 지났다면 남은 연결은 없지만, 해제되지 않은 구독이 있다면 함께 정리합니다.
                gone.forEach(member -> releaseSubscriptions(room, member.player.playerId()));
            }
            if (!room.presence.recoveryExpired(now)) {
                return;
            }
        }
        closeRoom(room, CloseReason.RECONNECT_TIMEOUT);
    }

    // 조회/복구는 종료된 보드를 허용하지만, 입장·착수·재대결·퇴장은 열린 방에서만 허용합니다.
    private Room find(String code) {
        Room room = lookup(code);
        if (room.status == RoomStatus.CLOSED) {
            // 종료 이유별 안내 문구는 CloseReason에 함께 정의되어 있습니다.
            throw error(HttpStatus.GONE, "ROOM_CLOSED", room.closeReason.message());
        }
        return room;
    }

    // 방의 존재와 만료를 확인합니다. find와 달리 이미 닫힌 방도 반환해 마지막 화면을 복구하게 합니다.
    private Room lookup(String code) {
        if (code == null || !code.matches("[A-HJ-NP-Z2-9]{6}")) {
            throw error(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND", "올바른 초대 링크가 아닙니다.");
        }
        Room room = rooms.get(code);
        if (room == null) {
            throw error(
                HttpStatus.NOT_FOUND,
                "ROOM_NOT_FOUND",
                "방을 찾을 수 없습니다. 초대 링크를 확인해 주세요."
            );
        }
        if (!clock.instant().isBefore(room.expiresAt)) {
            closeRoom(room, CloseReason.EXPIRED);
            rooms.remove(code);
            throw error(
                HttpStatus.GONE,
                "ROOM_EXPIRED",
                "방의 유효 시간이 지났습니다. 새 방을 만들어 주세요."
            );
        }
        // 스케줄러 실행 사이의 경계에서도 기한이 지난 재접속으로 방이 되살아나지 않게 합니다.
        if (room.status != RoomStatus.CLOSED && room.presence.recoveryExpired(clock.instant())) {
            expireRecovery(room, clock.instant());
        }
        return room;
    }

    // 단절은 승패 판정으로 바꾸지 않습니다. 완료된 결과나 진행 중 보드를 보존한 채 방만 닫습니다.
    private void closeRoom(Room room, CloseReason reason) {
        if (room.status == RoomStatus.CLOSED) {
            return;
        }
        room.status = RoomStatus.CLOSED;
        room.closeReason = reason;
        // 보관 기한(CLOSED_RETENTION)과 정원 초과 시 정리 순서를 이 시각으로 계산합니다.
        room.closedAt = clock.instant();
        room.rematch.clear();
        room.ready.clear();
        // 닫힌 방에서는 게임을 바꿀 수 없으므로 고르던 주도권도 함께 놓습니다.
        room.gameChooserPlayerId = null;
        room.presence.close();
        publishChange(room);
    }

    // 연결이 끊긴 상대가 불리해지지 않도록 두 참가자 모두 연결된 경우에만 입력을 허용합니다.
    private void requireConnected(Room room) {
        if (!room.presence.allConnected()) {
            throw error(
                HttpStatus.CONFLICT,
                "PLAYER_DISCONNECTED",
                "참가자가 다시 연결될 때까지 게임을 잠시 멈췄어요."
            );
        }
    }

    // 모든 게임의 연결·시간·종료 처리를 같은 경로로 진행합니다. 카드의 공개 대기도 서버가 처리합니다.
    private boolean advanceGame(Room room, Instant now) {
        if (room.match == null || room.status != RoomStatus.PLAYING) {
            return false;
        }
        boolean changed = room.match.tick(now, room.presence.allConnected());
        if (room.match.finished()) {
            room.status = RoomStatus.FINISHED;
        }
        return changed;
    }

    // 공통 스케줄러는 게임별 주기만 정합니다. 기한 확인과 변경 알림은 모든 게임에 동일하게 적용합니다.
    // 이 메서드는 20~80ms마다 실행되므로, 전체 방을 따로 한 번 더 훑지 않고
    // 진행할 게임의 방만 같은 반복 안에서 기한을 확인합니다. 다른 게임의 방은 1초마다 도는 RoomRecoveryMonitor가 확인합니다.
    // 진행 전에 확인하는 이유: 유효 시간이 지난 방에서 점수나 게임 종료가 새로 생기면 안 되기 때문입니다.
    public synchronized void tickRooms(GameType gameType) {
        Instant now = clock.instant();
        var iterator = rooms.values().iterator();
        while (iterator.hasNext()) {
            Room room = iterator.next();
            if (room.gameType != gameType) {
                continue;
            }
            if (checkDeadlines(room, now)) {
                iterator.remove();
            } else if (advanceGame(room, now)) {
                publishChange(room);
            }
        }
    }

    // 버전 증가와 알림을 묶고 같은 스냅샷을 응답에도 사용합니다.
    // 판·방 상태가 바뀐 변경이므로, 이 버전보다 앞선 화면에서 보낸 입력은 늦은 입력이 됩니다.
    private RoomView publishChange(Room room) {
        room.revision++;
        room.gameRevision = room.revision;
        RoomView updated = view(room);
        updates.publish(updated);
        return updated;
    }

    // 접속·끊김을 알립니다. 화면이 접속 표시를 갱신하도록 revision은 올리지만, 판이 그대로라면 gameRevision은 두어
    // 그 사이에 보낸 착수·카드 선택·점프가 STALE_ROOM으로 거절되지 않게 합니다.
    // gameChanged는 같은 순간 판도 바뀌었는지(advanceGame 결과)입니다. 예: 퐁·뱀 대결의 일시정지, 두더지의 카운트다운 시작
    private void publishPresence(Room room, boolean gameChanged) {
        if (gameChanged) {
            publishChange(room);
            return;
        }
        room.revision++;
        updates.publish(view(room));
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

    // 서버가 시간을 결정합니다. 브라우저의 카운트다운은 안내용이며 종료 여부를 결정하지 않습니다.
    public synchronized void expireDisconnectedRooms() {
        var iterator = rooms.values().iterator();
        Instant now = clock.instant();
        while (iterator.hasNext()) {
            if (checkDeadlines(iterator.next(), now)) {
                iterator.remove();
            }
        }
    }

    // 한 방의 유효 시간·보관 기한·복귀 기한을 확인해 필요하면 닫습니다.
    // 저장소에서 지워야 하면 true를 돌려줍니다. 반복 중인 목록이므로 실제 삭제는 반복자를 가진 호출자가 합니다.
    private boolean checkDeadlines(Room room, Instant now) {
        if (!now.isBefore(room.expiresAt)) {
            closeRoom(room, CloseReason.EXPIRED);
            return true;
        }
        if (closedRetentionOver(room, now)) {
            // 닫힌 지 20분이 지난 방은 더 보여 줄 결과가 없으므로 알림 없이 저장소에서만 지웁니다.
            return true;
        }
        if (room.status != RoomStatus.CLOSED && room.presence.recoveryExpired(now)) {
            expireRecovery(room, now);
        }
        return false;
    }

    // 이 IP가 만든 방 중 아직 닫히지 않은 방의 수입니다. 방은 최대 1000개라 매번 세어도 부담이 작습니다.
    private long openRoomsCreatedBy(String clientIp) {
        return rooms
            .values()
            .stream()
            .filter(room -> clientIp.equals(room.creatorIp) && room.status != RoomStatus.CLOSED)
            .count();
    }

    // 닫힌 방의 보관 기한이 지났는지 확인합니다. 열린 방은 closedAt이 없으므로 항상 false입니다.
    private boolean closedRetentionOver(Room room, Instant now) {
        return room.closedAt != null && !now.isBefore(room.closedAt.plus(CLOSED_RETENTION));
    }

    // 가장 먼저 닫힌 방 하나를 지우고 true를 돌려줍니다. 닫힌 방이 없으면 아무것도 지우지 않고 false입니다.
    // 진행 중인 방은 절대 지우지 않으므로, 끝난 방이 쌓여도 새 방 생성이 막히지 않습니다.
    private boolean evictOldestClosedRoom() {
        Room oldest = null;
        for (Room room : rooms.values()) {
            if (
                room.closedAt != null && (oldest == null || room.closedAt.isBefore(oldest.closedAt))
            ) {
                oldest = room;
            }
        }
        if (oldest == null) {
            return false;
        }
        rooms.remove(oldest.code);
        return true;
    }

    // 방 코드나 playerId만 아는 것으로는 참가 권한이 생기지 않습니다. 해당 방의 토큰을 확인합니다.
    private Member authenticate(Room room, String token) {
        if (token != null && token.length() <= 128) {
            for (Member member : room.members) {
                // 비밀값을 비교하므로 앞부분 불일치 시 바로 끝나는 문자열 비교 대신 바이트 비교를 사용합니다.
                if (
                    MessageDigest.isEqual(
                        member.token.getBytes(StandardCharsets.UTF_8),
                        token.getBytes(StandardCharsets.UTF_8)
                    )
                ) {
                    return member;
                }
            }
        }
        throw error(
            HttpStatus.UNAUTHORIZED,
            "INVALID_SESSION",
            "참가 정보를 확인할 수 없습니다. 초대 링크로 다시 입장해 주세요."
        );
    }

    // 프런트엔드 검증은 우회할 수 있으므로 서버도 독립적으로 검증합니다.
    // 공백 제거와 NFC 정규화 후 문자·숫자·밑줄·하이픈 2~12자만 허용합니다.
    private String validateNickname(String value) {
        if (value == null) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_NICKNAME", "닉네임을 입력해 주세요.");
        }
        String name = Normalizer.normalize(value.strip(), Normalizer.Form.NFC);
        if (!name.matches("[\\p{L}\\p{N}_-]{2,12}")) {
            throw error(
                HttpStatus.BAD_REQUEST,
                "INVALID_NICKNAME",
                "닉네임은 공백 없이 문자·숫자·_·-로 2~12자 입력해 주세요."
            );
        }
        return name;
    }

    // 공개 식별자는 UUID, 비밀 인증 토큰은 32바이트 보안 난수로 각각 발급합니다.
    // 계정 없이 참가하므로 식별과 인증에는 playerId와 토큰만 사용합니다.
    private Member member(String nickname, String color) {
        // playerId는 공개 식별자, token은 본인임을 확인하는 비밀 열쇠입니다. 둘의 역할을 섞지 않습니다.
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return new Member(
            new Player(UUID.randomUUID().toString(), nickname, color),
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        );
    }

    // 공유하기 짧은 코드를 만듭니다. 중복 여부는 create에서 별도로 확인합니다.
    private String generateCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    // 서버 내부 Member의 토큰을 제거하고 보드를 복사해 외부용 응답을 만듭니다.
    // 반환된 배열을 호출자가 수정하더라도 실제 서버 보드가 변하면 안 됩니다.
    // 상태·종료 이유·게임 종류는 enum을 프런트엔드와 약속한 문자열(id)로 바꿔 내보냅니다.
    private RoomView view(Room room) {
        // stream().map(...).toList()는 각 Member에서 공개 Player만 꺼내 새 목록으로 만듭니다.
        return new RoomView(
            room.code,
            room.status.id(),
            room.members
                .stream()
                .map(member -> member.player)
                .toList(),
            room.match instanceof OthelloMatch match ? match.snapshot() : null,
            room.revision,
            room.expiresAt,
            room.gameNumber,
            room.rematch.snapshot(),
            room.ready.snapshot(),
            room.presence.snapshot(),
            room.closeReason == null ? null : room.closeReason.id(),
            room.forfeitPlayerId,
            room.gameChooserPlayerId,
            room.rematchDeclinedPlayerId,
            clock.instant(),
            room.gameType.id(),
            room.match instanceof MoleMatch match ? match.snapshot() : null,
            room.match instanceof BellMatch match ? match.snapshot() : null,
            room.match instanceof PongMatch match ? match.snapshot() : null,
            room.match instanceof MemoryMatch match ? match.snapshot() : null,
            room.match instanceof OmokMatch match ? match.snapshot() : null,
            room.match instanceof SnakeMatch match ? match.snapshot() : null,
            room.match instanceof ConnectFourMatch match ? match.snapshot() : null,
            room.match instanceof JumpUpMatch match ? match.snapshot() : null,
            room.match instanceof StackTowerMatch match ? match.snapshot() : null
        );
    }

    // 예외 생성 형식을 통일합니다. HTTP 응답으로 변환하는 일은 RoomErrorHandler가 담당합니다.
    private static RoomException error(HttpStatus status, String code, String message) {
        return new RoomException(status, code, message);
    }

    // 인증 토큰을 포함하는 서버 내부 모델입니다. 이 레코드를 그대로 응답으로 보내지 않습니다.
    private record Member(Player player, String token) {}

    // 서비스만 수정하는 저장 객체입니다. 공개 응답 모델인 RoomView와 역할을 분리합니다.
    private static final class Room {

        final String code;
        final Instant expiresAt;
        // 끝난 판에서 게임 변경을 확인하면 바뀝니다. 방 코드는 그대로이므로 저장소의 키(rooms)는 바뀌지 않습니다.
        // 게임별 주소 검사(requireGameType)와 게임별 틱(tickRooms)은 매번 이 값을 읽으므로 바뀐 게임을 바로 따릅니다.
        GameType gameType;
        // 한 방에는 선택한 게임 한 판만 보관합니다. 다른 게임의 상태가 섞일 수 없습니다.
        GameMatch<?> match;
        final List<Member> members = new ArrayList<>();
        RoomStatus status = RoomStatus.WAITING;
        // revision은 방의 변경 횟수, gameNumber는 같은 방에서 진행한 판 번호입니다.
        int revision = 0;
        // 판 내용(보드·카드·차례·진행 상태 등)이 마지막으로 바뀐 때의 revision입니다.
        // 접속 상태만 바뀐 갱신은 revision만 올리고 이 값은 그대로 둡니다. 늦은 입력 판정(requireLatestGame)에 씁니다.
        int gameRevision = 0;
        int gameNumber = 1;
        // 끝난 판에서 재대결에 동의한 참가자입니다.
        final ReadyPlayers rematch = new ReadyPlayers();
        // 첫 판 시작 전 대기실에서 "준비"를 누른 참가자입니다. 재대결 동의(rematch)와는 별개입니다.
        final ReadyPlayers ready = new ReadyPlayers();
        final RoomPresence presence = new RoomPresence();
        CloseReason closeReason;
        // 현재 판을 기권으로 끝낸 참가자의 ID입니다. 기권이 없으면 null이고, 다음 판이 시작되면 비웁니다.
        // 판이 끝난 뒤 방이 닫혀도 지우지 않아 마지막 결과 화면에서 기권 여부를 계속 보여 줍니다.
        String forfeitPlayerId;
        // 끝난 판에서 다음 게임을 고르는 중인 참가자의 ID입니다. 먼저 누른 한 사람만 가질 수 있고,
        // 취소·확인·그 사람의 연결 끊김·방 종료 때 비웁니다. 고르는 동안에는 두 사람 모두 재대결을 요청할 수 없습니다.
        String gameChooserPlayerId;
        // 현재 판에서 상대의 재대결 요청을 거절한 참가자의 ID입니다. 요청했던 사람 화면에 거절 안내를 띄우는 데 씁니다.
        String rematchDeclinedPlayerId;
        // 방이 닫힌 시각입니다. 열린 방은 null이며, 닫힌 방의 보관 기한 계산에 사용합니다.
        Instant closedAt;
        // 방을 만든 사용자의 IP입니다. IP별 생성 제한에만 쓰며 응답(RoomView)에는 담지 않습니다.
        // 서비스 내부·테스트에서 만든 방은 null입니다.
        String creatorIp;
        // 참가자 ID → 그 사람의 실시간 구독 해제 함수들입니다. 한 사람이 여러 탭으로 연결할 수 있어 목록입니다.
        // 대기실에서 내보낸 참가자가 이후의 방 상태를 받지 않도록 releaseSubscriptions가 사용합니다.
        final Map<String, List<Runnable>> subscriptions = new HashMap<>();

        // 모든 게임은 대기실에서 방장이 "시작"을 누를 때(initializeMatch) 판을 만듭니다.
        // 그래서 대기실(waiting) 상태의 응답에는 어떤 게임의 판도 담기지 않습니다.
        Room(String code, Instant expiresAt, GameType gameType) {
            this.code = code;
            this.expiresAt = expiresAt;
            this.gameType = gameType;
        }
    }
}
