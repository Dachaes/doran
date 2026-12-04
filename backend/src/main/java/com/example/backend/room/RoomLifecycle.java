package com.example.backend.room;

import static com.example.backend.room.RoomChecks.error;
import static com.example.backend.room.RoomChecks.gameTypeOf;

import com.example.backend.game.GameType;
import com.example.backend.room.RoomDtos.Admission;
import com.example.backend.room.RoomDtos.Player;
import com.example.backend.room.RoomDtos.ReadyRequest;
import com.example.backend.room.RoomDtos.RoomView;
import com.example.backend.room.recovery.RecoveryPolicy;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;
import org.springframework.http.HttpStatus;

/**
 * 방에 들어와서 나갈 때까지의 흐름입니다. 방 만들기·입장·대기실 준비·시작·실시간 연결·퇴장을 처리합니다.
 * 판이 끝난 뒤의 흐름(기권·재대결·게임 변경)은 RoomNextGame, 게임별 입력은 RoomGameInputs가 맡습니다.
 * RoomService가 잠금을 잡고 방을 찾아 인증한 뒤 부릅니다. 아직 토큰이 없는 create·join만 방 찾기부터 직접 합니다.
 */
final class RoomLifecycle {

    // 참가 토큰은 게임 배치용 난수와 별개인 보안 난수로 만듭니다.
    private final SecureRandom random = new SecureRandom();
    private final RandomGenerator gameRandom;
    private final Clock clock;
    private final RecoveryPolicy recovery;
    private final RoomRegistry registry;
    private final RoomPublisher publisher;

    RoomLifecycle(
        Clock clock,
        RecoveryPolicy recovery,
        RandomGenerator gameRandom,
        RoomRegistry registry,
        RoomPublisher publisher
    ) {
        this.clock = clock;
        this.recovery = recovery;
        this.gameRandom = gameRandom;
        this.registry = registry;
        this.publisher = publisher;
    }

    // 게임 종류·닉네임 검증 → 빈 방 만들기(만료 방 정리·생성 제한·코드 발급) → 흑 참가자 등록 순으로 방을 생성합니다.
    Admission create(String nickname, String gameType, String clientIp) {
        // 게임 종류는 주소에서 정해지므로 항상 있어야 합니다. 없거나 모르는 이름이면 INVALID_GAME입니다.
        GameType type = gameTypeOf(gameType);
        String name = validateNickname(nickname);
        Room room = registry.register(type, clientIp);
        Member host = newMember(name, "black");
        room.members.add(host);
        room.presence.admit(host.player().playerId(), clock.instant(), recovery.gracePeriod());
        return new Admission(publisher.view(room), host.player().playerId(), host.token());
    }

    // 두 번째 참가자를 백으로 등록합니다. 정원 검사와 등록이 같은 잠금 안에서 실행됩니다.
    Admission join(String code, String gameType, String nickname) {
        String name = validateNickname(nickname);
        Room room = registry.find(code, gameType);
        if (room.status != RoomStatus.WAITING || room.members.size() >= 2) {
            throw error(HttpStatus.CONFLICT, "ROOM_FULL", "이미 두 사람이 참여한 방입니다.");
        }
        // 같은 방 안에서만 이름 중복을 제한합니다. 참가자 인증에는 이름을 사용하지 않습니다.
        if (
            room.members
                .stream()
                .anyMatch(member -> member.player().nickname().equalsIgnoreCase(name))
        ) {
            throw error(
                HttpStatus.CONFLICT,
                "NICKNAME_TAKEN",
                "이 방에서 사용 중인 닉네임입니다. 다른 이름을 입력해 주세요."
            );
        }
        Member guest = newMember(name, "white");
        room.members.add(guest);
        room.presence.admit(guest.player().playerId(), clock.instant(), recovery.gracePeriod());
        // 두 명이 모여도 바로 시작하지 않고 대기실(waiting)에 머뭅니다.
        // 참가자가 "준비"를 누르고 방장이 "시작"을 눌러야 게임이 만들어집니다(ready → start).
        // revision 증가를 통해 방장 화면도 새 참가자가 들어온 것을 알 수 있습니다.
        RoomView updated = publisher.publishChange(room);
        return new Admission(updated, guest.player().playerId(), guest.token());
    }

    // 대기실에서 방장이 아닌 참가자가 준비/준비 취소를 합니다.
    // 검사 순서: 인증 → 입력 형식 → 대기실 여부 → 방장 여부 → 상태 변경.
    // 연결 여부는 검사하지 않습니다. 시작 후 게임은 두 사람이 모두 연결될 때까지 시간이 흐르지 않기 때문입니다.
    RoomView ready(Room room, Member member, ReadyRequest request) {
        if (request == null || request.ready() == null) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_READY", "준비 여부가 필요합니다.");
        }
        requireWaiting(room);
        if (room.isHost(member)) {
            throw error(
                HttpStatus.CONFLICT,
                "HOST_CANNOT_READY",
                "방장은 준비 대신 시작을 눌러 주세요."
            );
        }
        // 같은 상태를 반복 요청하면 버전을 올리거나 알림을 중복 전송하지 않습니다.
        return publisher.publishIfChanged(
            room,
            room.ready.setReady(member.player().playerId(), request.ready())
        );
    }

    // 방장이 "시작"을 누르면 게임을 만듭니다. 다른 참가자가 모두 준비해야 합니다.
    // 준비 취소와 시작이 동시에 와도 같은 잠금 안에서 순서대로 처리되므로, 준비하지 않은 상대와 시작하지 않습니다.
    RoomView start(Room room, Member member) {
        requireWaiting(room);
        if (!room.isHost(member)) {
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
        List<String> guestIds = room.playerIds().stream().skip(1).toList();
        if (!room.ready.everyoneReady(guestIds)) {
            throw error(
                HttpStatus.CONFLICT,
                "PLAYERS_NOT_READY",
                "모든 플레이어가 준비 상태여야 합니다."
            );
        }
        // 대기실 준비 상태는 더 이상 쓰지 않으므로 비우고 첫 판을 만듭니다.
        room.ready.clear();
        room.beginMatch(gameRandom, clock.instant());
        return publisher.publishChange(room);
    }

    // 준비·시작은 대기실에서만 할 수 있습니다. 이미 시작했거나 끝난 방이면 늦게 도착한 요청으로 보고 거절합니다.
    private static void requireWaiting(Room room) {
        if (room.status != RoomStatus.WAITING) {
            throw error(HttpStatus.CONFLICT, "NOT_WAITING", "이미 게임이 시작되었습니다.");
        }
    }

    // 구독 등록 → 초기 보드 전달을 처리하고, 연결이 끝날 때 부를 해제 함수를 돌려줍니다.
    // RoomService가 인증과 함께 같은 잠금 안에서 부릅니다. 따로 실행하면 최초 조회와 구독 사이에 상대가 둔 수를 놓칠 수 있습니다.
    // 해제 함수는 소켓이 닫힐 때 다른 스레드에서 불리므로, RoomService가 같은 잠금을 다시 잡도록 감싸서 내보냅니다.
    Runnable subscribe(Room room, Member member, Consumer<RoomView> listener) {
        // 닫힌 방도 기존 참가자는 최종 보드를 복구할 수 있습니다. 새 구독/재대결은 만들지 않습니다.
        if (room.status == RoomStatus.CLOSED) {
            listener.accept(publisher.view(room));
            return () -> {};
        }
        String playerId = member.player().playerId();
        String connectionId = UUID.randomUUID().toString();
        Runnable unsubscribe = publisher.subscribe(room.code, listener);
        // 대기실에서 내보낸 참가자의 연결을 바로 끊을 수 있도록 참가자별로 구독 해제 함수를 기억합니다.
        room.subscriptions.computeIfAbsent(playerId, key -> new ArrayList<>()).add(unsubscribe);
        if (room.presence.connect(playerId, connectionId)) {
            publisher.publishPresence(room, room.advance(clock.instant()));
        } else {
            listener.accept(publisher.view(room));
        }
        return () -> disconnected(room, playerId, connectionId, unsubscribe);
    }

    // 해제 함수는 여러 종료 경로에서 불릴 수 있으므로 실제 마지막 연결이 사라질 때만 알립니다.
    private void disconnected(
        Room room,
        String playerId,
        String connectionId,
        Runnable unsubscribe
    ) {
        unsubscribe.run();
        room.forgetSubscription(playerId, unsubscribe);
        if (!registry.holds(room) || room.status == RoomStatus.CLOSED) {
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
            publisher.publishPresence(room, room.advance(clock.instant()));
        }
    }

    // 명시적 퇴장입니다. 게임 시작 전(대기실)과 후의 처리가 다릅니다.
    // - 대기실에서 참가자가 나가면: 그 사람만 내보내고 방장은 대기실에 남아 다른 친구를 기다립니다.
    // - 대기실에서 방장이 나가면: 방을 닫고(host_left) 남은 참가자에게 알려 함께 나가게 합니다.
    // - 게임이 시작된 뒤에는: 누가 나가든 방을 닫습니다. 최종 보드는 그대로 보존합니다.
    void leave(Room room, Member member) {
        if (room.status == RoomStatus.WAITING) {
            if (room.isHost(member)) {
                registry.close(room, CloseReason.HOST_LEFT);
            } else {
                room.removeGuest(member);
                // 나간 사람도 이 마지막 상태(자신이 빠진 목록)까지는 받아서 화면을 정리합니다.
                // 그 뒤로는 구독을 해제해 다음 참가자의 정보 등 방 상태를 더 받지 못하게 합니다.
                publisher.publishChange(room);
                room.releaseSubscriptions(member.player().playerId());
            }
            return;
        }
        registry.close(room, CloseReason.LEFT);
    }

    // 프런트엔드 검증은 우회할 수 있으므로 서버도 독립적으로 검증합니다.
    // 공백 제거와 NFC 정규화 후 문자·숫자·밑줄·하이픈 2~12자만 허용합니다.
    private static String validateNickname(String value) {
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
    private Member newMember(String nickname, String color) {
        // playerId는 공개 식별자, token은 본인임을 확인하는 비밀 열쇠입니다. 둘의 역할을 섞지 않습니다.
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return new Member(
            new Player(UUID.randomUUID().toString(), nickname, color),
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        );
    }
}
