package com.example.backend.room;

import static com.example.backend.room.RoomChecks.error;
import static com.example.backend.room.RoomChecks.gameTypeOf;

import com.example.backend.game.GameType;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * 방 저장소입니다. 방 코드 발급, 정원·IP별 생성 제한, 방 찾기, 유효 시간·보관 기한·복귀 기한에 따른 종료와 삭제를 맡습니다.
 * 현재 저장소는 서버 메모리이므로 서버 재시작 시 사라지며 여러 서버 간 공유되지 않습니다.
 * RoomService의 잠금 안에서만 부릅니다. 그래서 동시 접근용 Map이 아닌 일반 HashMap을 씁니다.
 */
final class RoomRegistry {

    // 초대 코드는 사람이 읽기 쉽게 I/O/0/1을 제외합니다. 비밀 참가 토큰과는 별개입니다.
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final Duration LIFETIME = Duration.ofHours(6);
    // 닫힌 방은 참가자가 새로고침해도 최종 결과를 볼 수 있도록 20분만 보관한 뒤 저장소에서 지웁니다.
    private static final Duration CLOSED_RETENTION = Duration.ofMinutes(20);
    private static final int MAX_ROOMS = 1000;
    // 한 IP가 동시에 열어 둘 수 있는 방의 수입니다. 한 사람이 정원(MAX_ROOMS)을 혼자 채우지 못하게 합니다.
    private static final int MAX_OPEN_ROOMS_PER_IP = 50;
    // 방 코드 → 서버 내부 방 객체.
    private final Map<String, Room> rooms = new HashMap<>();
    // 방 코드는 게임 배치용 난수와 별개인 보안 난수로 만듭니다.
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;
    private final RoomPublisher publisher;

    RoomRegistry(Clock clock, RoomPublisher publisher) {
        this.clock = clock;
        this.publisher = publisher;
    }

    // 만료 방 정리 → IP별 제한 → 정원 확인 → 고유 코드 발급 순으로 빈 방을 만들어 저장합니다.
    // 방장은 호출한 쪽(RoomLifecycle.create)이 같은 잠금 안에서 바로 등록합니다.
    // clientIp는 컨트롤러가 찾은 사용자 IP입니다. 테스트처럼 IP를 모르면 null이고 IP별 제한을 적용하지 않습니다.
    Room register(GameType type, String clientIp) {
        // 생성 시 만료 데이터를 정리하고 최대 개수를 제한해 메모리가 계속 늘지 않도록 합니다.
        sweep();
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
        rooms.put(code, room);
        return room;
    }

    // 게임별 주소로 들어온 요청이 방을 찾는 입구입니다. 조회/복구는 종료된 보드를 허용하지만,
    // 입장·착수·재대결·퇴장은 열린 방에서만 허용합니다.
    // 검사 순서: 게임 이름(INVALID_GAME) → 방 존재·만료 → 게임 종류(GAME_TYPE_MISMATCH) → 닫힌 방(ROOM_CLOSED).
    Room find(String code, String gameType) {
        Room room = lookup(code, gameType);
        requireOpen(room);
        return room;
    }

    // 닫힌 방의 마지막 화면도 돌려주는 조회입니다(state·subscribe). 게임 종류는 find와 같이 확인합니다.
    // RoomService의 잠금 안에서 부르므로, 게임 종류를 확인한 뒤 실제 처리 전에 다른 요청이 게임을 바꿀 수 없습니다.
    // 예: 지난 게임 주소로 보낸 퇴장이 게임 변경 직후 처리되면, 새 게임에 적용되지 않고 GAME_TYPE_MISMATCH로 거절됩니다.
    Room lookup(String code, String gameType) {
        GameType type = gameTypeOf(gameType);
        Room room = lookup(code);
        if (room.gameType != type) {
            throw error(
                HttpStatus.NOT_FOUND,
                "GAME_TYPE_MISMATCH",
                "선택한 게임의 방이 아닙니다. 초대 링크를 확인해 주세요."
            );
        }
        return room;
    }

    // 초대번호만으로 하는 공개 조회(/api/rooms/{code})에서만 씁니다. 아직 어떤 게임인지 모르는 사람이
    // 응답의 gameType으로 게임별 주소를 찾는 용도이므로, 게임 종류를 확인하지 않는 유일한 방 찾기입니다.
    Room findAnyGame(String code) {
        Room room = lookup(code);
        requireOpen(room);
        return room;
    }

    // 이 방이 아직 저장소에 있는지 확인합니다. 만료·정리로 지워진 방의 늦은 연결 해제를 무시할 때 씁니다.
    boolean holds(Room room) {
        return rooms.get(room.code) == room;
    }

    // 단절은 승패 판정으로 바꾸지 않습니다. 완료된 결과나 진행 중 보드를 보존한 채 방만 닫습니다.
    void close(Room room, CloseReason reason) {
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
        publisher.publishChange(room);
    }

    // 공통 스케줄러(RoomGameTicker)는 게임별 주기만 정합니다. 기한 확인과 변경 알림은 모든 게임에 동일하게 적용합니다.
    // 이 메서드는 20~80ms마다 실행되므로, 전체 방을 따로 한 번 더 훑지 않고
    // 진행할 게임의 방만 같은 반복 안에서 기한을 확인합니다. 다른 게임의 방은 1초마다 도는 RoomRecoveryMonitor가 확인합니다.
    // 진행 전에 확인하는 이유: 유효 시간이 지난 방에서 점수나 게임 종료가 새로 생기면 안 되기 때문입니다.
    void tick(GameType gameType) {
        Instant now = clock.instant();
        var iterator = rooms.values().iterator();
        while (iterator.hasNext()) {
            Room room = iterator.next();
            if (room.gameType != gameType) {
                continue;
            }
            if (checkDeadlines(room, now)) {
                iterator.remove();
            } else if (room.advance(now)) {
                publisher.publishChange(room);
            }
        }
    }

    // 서버가 시간을 결정합니다. 브라우저의 카운트다운은 안내용이며 종료 여부를 결정하지 않습니다.
    // 모든 방의 기한을 확인해 닫거나 지웁니다. RoomRecoveryMonitor가 1초마다, 방 생성이 매번 부릅니다.
    void sweep() {
        var iterator = rooms.values().iterator();
        Instant now = clock.instant();
        while (iterator.hasNext()) {
            if (checkDeadlines(iterator.next(), now)) {
                iterator.remove();
            }
        }
    }

    // 방의 존재와 만료를 확인합니다. find와 달리 이미 닫힌 방도 반환해 마지막 화면을 복구하게 합니다.
    // 게임 종류는 보지 않습니다. 게임별 주소의 요청은 반드시 lookup(code, gameType)·find(code, gameType)를 씁니다.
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
            close(room, CloseReason.EXPIRED);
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

    // 닫힌 방은 입장·착수·재대결·퇴장을 받지 않습니다. 종료 이유별 안내 문구는 CloseReason에 있습니다.
    private static void requireOpen(Room room) {
        if (room.status == RoomStatus.CLOSED) {
            throw error(HttpStatus.GONE, "ROOM_CLOSED", room.closeReason.message());
        }
    }

    // 한 방의 유효 시간·보관 기한·복귀 기한을 확인해 필요하면 닫습니다.
    // 저장소에서 지워야 하면 true를 돌려줍니다. 반복 중인 목록이므로 실제 삭제는 반복자를 가진 호출자가 합니다.
    private boolean checkDeadlines(Room room, Instant now) {
        if (!now.isBefore(room.expiresAt)) {
            close(room, CloseReason.EXPIRED);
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

    // 복귀 기한이 지난 참가자가 있을 때의 처리입니다.
    // 대기실에서는 돌아오지 않은 참가자만 내보내고, 방장이 돌아오지 않은 경우에만 방을 닫습니다.
    // 게임이 시작된 뒤에는 승패 없이 방을 닫습니다.
    private void expireRecovery(Room room, Instant now) {
        if (room.status == RoomStatus.WAITING) {
            List<Member> gone = room.members
                .stream()
                .skip(1)
                .filter(member -> room.presence.expired(member.player().playerId(), now))
                .toList();
            gone.forEach(member -> room.removeGuest(member));
            if (!gone.isEmpty()) {
                publisher.publishChange(room);
                // 복귀 기한이 지났다면 남은 연결은 없지만, 해제되지 않은 구독이 있다면 함께 정리합니다.
                gone.forEach(member -> room.releaseSubscriptions(member.player().playerId()));
            }
            if (!room.presence.recoveryExpired(now)) {
                return;
            }
        }
        close(room, CloseReason.RECONNECT_TIMEOUT);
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
    private static boolean closedRetentionOver(Room room, Instant now) {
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

    // 공유하기 짧은 코드를 만듭니다. 중복 여부는 register에서 별도로 확인합니다.
    private String generateCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}
