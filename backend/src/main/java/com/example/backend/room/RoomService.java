package com.example.backend.room;

import static com.example.backend.room.RoomChecks.error;

import com.example.backend.game.GameType;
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
import com.example.backend.room.RoomDtos.Preview;
import com.example.backend.room.RoomDtos.ReadyRequest;
import com.example.backend.room.RoomDtos.RematchDeclineRequest;
import com.example.backend.room.RoomDtos.RematchRequest;
import com.example.backend.room.RoomDtos.RingRequest;
import com.example.backend.room.RoomDtos.RoomView;
import com.example.backend.room.realtime.RoomUpdates;
import com.example.backend.room.recovery.RecoveryPolicy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 방 기능의 입구입니다. 컨트롤러와 WebSocket 처리기는 이 클래스의 public 메서드만 부릅니다.
 * 이 클래스가 직접 하는 일은 세 가지입니다.
 * 1. 잠금: public 메서드의 synchronized는 이 서비스 객체의 잠금 하나를 공유합니다.
 *    한 요청의 검사와 변경이 끝나기 전에 다른 요청이 끼어들어 정원/차례를 깨뜨리지 못하게 합니다.
 * 2. 방 찾기와 인증: 주소의 방 코드·게임 종류로 방을 찾고, 참가 토큰으로 본인을 확인합니다.
 * 3. 처리 맡기기: 찾은 방과 인증된 참가자를 흐름별 클래스에 넘깁니다.
 *    - RoomRegistry: 방 저장·코드 발급·생성 제한·만료와 정리
 *    - RoomLifecycle: 방 만들기·입장·준비·시작·실시간 연결·퇴장
 *    - RoomNextGame: 기권·재대결·재대결 거절·게임 변경
 *    - RoomGameInputs: 게임별 입력(착수·두더지·벨·패들·방향·카드·점프·층 떨어뜨리기·오목 규칙)
 *    - RoomPublisher: 외부용 응답 만들기와 변경 알림
 * 흐름별 클래스는 스스로 잠그지 않으므로 반드시 이 클래스의 잠금 안에서 불러야 합니다.
 */
@Service
public class RoomService {

    private final RoomRegistry registry;
    private final RoomPublisher publisher;
    private final RoomLifecycle lifecycle;
    private final RoomNextGame nextGame;
    private final RoomGameInputs inputs;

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
    // 흐름별 클래스는 같은 시계·알림 관리자를 나눠 씁니다. Spring 빈이 아니라 이 서비스가 직접 만듭니다.
    RoomService(
        Clock clock,
        RoomUpdates updates,
        RecoveryPolicy recovery,
        RandomGenerator gameRandom
    ) {
        this.publisher = new RoomPublisher(clock, updates);
        this.registry = new RoomRegistry(clock, publisher);
        this.lifecycle = new RoomLifecycle(clock, recovery, gameRandom, registry, publisher);
        this.nextGame = new RoomNextGame(clock, gameRandom, publisher);
        this.inputs = new RoomGameInputs(clock, publisher);
    }

    // 테스트에서 쓰는 생성 경로입니다. 만든 사람의 IP를 모르므로 IP별 제한을 적용하지 않습니다.
    public synchronized Admission create(String nickname, String gameType) {
        return create(nickname, gameType, null);
    }

    // HTTP 요청은 컨트롤러가 찾은 사용자 IP(clientIp)를 함께 넘깁니다.
    public synchronized Admission create(String nickname, String gameType, String clientIp) {
        return lifecycle.create(nickname, gameType, clientIp);
    }

    // 게임 이름이 지원하는 게임인지만 확인합니다. 방을 보지 않으므로 잠금이 필요 없습니다.
    // 컨트롤러가 요청 본문·인증보다 먼저 모르는 게임 이름을 INVALID_GAME으로 거절할 때 씁니다.
    // 방의 게임 종류가 주소와 같은지는 각 메서드가 RoomRegistry의 find/lookup으로 잠금 안에서 확인합니다.
    public static void requireKnownGame(String gameType) {
        RoomChecks.gameTypeOf(gameType);
    }

    // 게임별 주소(/api/games/{gameType}/rooms/{code})의 공개 조회입니다. 다른 게임의 방이면 GAME_TYPE_MISMATCH입니다.
    public synchronized Preview preview(String code, String gameType) {
        return RoomPublisher.preview(registry.find(code, gameType));
    }

    // 초대번호만으로 하는 공개 조회입니다(/api/rooms/{code}). 게임 종류를 확인하지 않는 유일한 방 조회입니다.
    public synchronized Preview preview(String code) {
        return RoomPublisher.preview(registry.findAnyGame(code));
    }

    // 두 번째 참가자를 등록합니다. 아직 토큰이 없으므로 인증 없이 닉네임 검사부터 합니다.
    public synchronized Admission join(String code, String gameType, String nickname) {
        return lifecycle.join(code, gameType, nickname);
    }

    public synchronized RoomView ready(
        String code,
        String gameType,
        String token,
        ReadyRequest request
    ) {
        Room room = registry.find(code, gameType);
        return lifecycle.ready(room, authenticate(room, token), request);
    }

    public synchronized RoomView start(String code, String gameType, String token) {
        Room room = registry.find(code, gameType);
        return lifecycle.start(room, authenticate(room, token));
    }

    // 전체 보드는 해당 방의 유효한 참가 토큰을 가진 사람에게만 반환합니다. 닫힌 방의 마지막 화면도 돌려줍니다.
    public synchronized RoomView state(String code, String gameType, String token) {
        Room room = registry.lookup(code, gameType);
        authenticate(room, token);
        return publisher.view(room);
    }

    // 인증 → 구독 등록 → 초기 보드 전달을 같은 잠금 안에서 처리합니다.
    // 별개로 실행하면 최초 조회와 구독 사이에 상대가 둔 수를 놓칠 수 있습니다.
    public synchronized Runnable subscribe(
        String code,
        String gameType,
        String token,
        Consumer<RoomView> listener
    ) {
        Room room = registry.lookup(code, gameType);
        Runnable release = lifecycle.subscribe(room, authenticate(room, token), listener);
        // 해제 함수는 소켓이 닫힐 때 다른 스레드에서 불립니다. 방 상태를 바꾸므로 같은 잠금을 다시 잡고 실행합니다.
        // 람다 안의 this는 이 서비스 객체이므로 synchronized 메서드와 같은 잠금입니다.
        return () -> {
            synchronized (this) {
                release.run();
            }
        };
    }

    public synchronized RoomView move(
        String code,
        String gameType,
        String token,
        MoveRequest request
    ) {
        Room room = registry.find(code, gameType);
        return inputs.move(room, authenticate(room, token), request);
    }

    public synchronized RoomView hit(
        String code,
        String gameType,
        String token,
        HitRequest request
    ) {
        Room room = registry.find(code, gameType);
        return inputs.hit(room, authenticate(room, token), request);
    }

    public synchronized RoomView ring(
        String code,
        String gameType,
        String token,
        RingRequest request
    ) {
        Room room = registry.find(code, gameType);
        return inputs.ring(room, authenticate(room, token), request);
    }

    public synchronized RoomView paddle(
        String code,
        String gameType,
        String token,
        PaddleRequest request
    ) {
        Room room = registry.find(code, gameType);
        return inputs.paddle(room, authenticate(room, token), request);
    }

    // 소켓 입력은 응답이 없습니다. 방이 닫혔거나 토큰이 틀리거나 주소의 게임이 바뀐 경우만 오류로 알리고,
    // 그 밖의 처리할 수 없는 입력은 RoomGameInputs가 조용히 버립니다.
    public synchronized void steerPaddle(
        String code,
        String gameType,
        String token,
        PaddleRequest request
    ) {
        Room room = registry.find(code, gameType);
        inputs.steerPaddle(room, authenticate(room, token), request);
    }

    public synchronized RoomView direction(
        String code,
        String gameType,
        String token,
        DirectionRequest request
    ) {
        Room room = registry.find(code, gameType);
        return inputs.direction(room, authenticate(room, token), request);
    }

    // steerPaddle과 같은 방식의 뱀 대결 소켓 입력입니다.
    public synchronized void steerSnake(
        String code,
        String gameType,
        String token,
        DirectionRequest request
    ) {
        Room room = registry.find(code, gameType);
        inputs.steerSnake(room, authenticate(room, token), request);
    }

    public synchronized RoomView selectCard(
        String code,
        String gameType,
        String token,
        CardRequest request
    ) {
        Room room = registry.find(code, gameType);
        return inputs.selectCard(room, authenticate(room, token), request);
    }

    public synchronized RoomView jump(
        String code,
        String gameType,
        String token,
        JumpRequest request
    ) {
        Room room = registry.find(code, gameType);
        return inputs.jump(room, authenticate(room, token), request);
    }

    public synchronized RoomView drop(
        String code,
        String gameType,
        String token,
        DropRequest request
    ) {
        Room room = registry.find(code, gameType);
        return inputs.drop(room, authenticate(room, token), request);
    }

    public synchronized RoomView omokOptions(
        String code,
        String gameType,
        String token,
        OmokOptionsRequest request
    ) {
        Room room = registry.find(code, gameType);
        return inputs.omokOptions(room, authenticate(room, token), request);
    }

    public synchronized RoomView forfeit(
        String code,
        String gameType,
        String token,
        ForfeitRequest request
    ) {
        Room room = registry.find(code, gameType);
        return nextGame.forfeit(room, authenticate(room, token), request);
    }

    public synchronized RoomView rematch(
        String code,
        String gameType,
        String token,
        RematchRequest request
    ) {
        Room room = registry.find(code, gameType);
        return nextGame.rematch(room, authenticate(room, token), request);
    }

    public synchronized RoomView declineRematch(
        String code,
        String gameType,
        String token,
        RematchDeclineRequest request
    ) {
        Room room = registry.find(code, gameType);
        return nextGame.declineRematch(room, authenticate(room, token), request);
    }

    public synchronized RoomView gameChange(
        String code,
        String gameType,
        String token,
        GameChangeRequest request
    ) {
        Room room = registry.find(code, gameType);
        return nextGame.gameChange(room, authenticate(room, token), request);
    }

    public synchronized RoomView confirmGameChange(
        String code,
        String gameType,
        String token,
        GameChangeConfirmRequest request
    ) {
        Room room = registry.find(code, gameType);
        return nextGame.confirmGameChange(room, authenticate(room, token), request);
    }

    public synchronized void leave(String code, String gameType, String token) {
        Room room = registry.find(code, gameType);
        lifecycle.leave(room, authenticate(room, token));
    }

    // RoomGameTicker가 게임별 주기(20~80ms)로 부릅니다. 해당 게임 방의 기한 확인과 진행을 함께 합니다.
    public synchronized void tickRooms(GameType gameType) {
        registry.tick(gameType);
    }

    // RoomRecoveryMonitor가 1초마다 부릅니다. 모든 방의 유효 시간·보관 기한·복귀 기한을 확인합니다.
    public synchronized void expireDisconnectedRooms() {
        registry.sweep();
    }

    // 방 코드나 playerId만 아는 것으로는 참가 권한이 생기지 않습니다. 해당 방의 토큰을 확인합니다.
    private static Member authenticate(Room room, String token) {
        if (token != null && token.length() <= 128) {
            for (Member member : room.members) {
                // 비밀값을 비교하므로 앞부분 불일치 시 바로 끝나는 문자열 비교 대신 바이트 비교를 사용합니다.
                if (
                    MessageDigest.isEqual(
                        member.token().getBytes(StandardCharsets.UTF_8),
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
}
