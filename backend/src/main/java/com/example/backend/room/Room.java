package com.example.backend.room;

import com.example.backend.game.GameMatch;
import com.example.backend.game.GameType;
import com.example.backend.room.ready.ReadyPlayers;
import com.example.backend.room.recovery.RoomPresence;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * 서버 메모리에 보관하는 방 하나의 상태입니다. 공개 응답 모델인 RoomView와 역할을 분리합니다.
 * 같은 패키지의 방 처리 클래스(RoomRegistry·RoomLifecycle·RoomNextGame·RoomGameInputs)만 수정합니다.
 * 이 클래스들은 모두 RoomService의 잠금 안에서 불리므로, 이 클래스는 따로 잠그지 않습니다.
 */
final class Room {

    final String code;
    final Instant expiresAt;
    // 끝난 판에서 게임 변경을 확인하면 바뀝니다. 방 코드는 그대로이므로 저장소의 키는 바뀌지 않습니다.
    // 게임별 주소 검사(RoomRegistry의 find·lookup)와 게임별 틱(RoomRegistry.tick)은 매번 이 값을 읽으므로 바뀐 게임을 바로 따릅니다.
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

    // 모든 게임은 대기실에서 방장이 "시작"을 누를 때(beginMatch) 판을 만듭니다.
    // 그래서 대기실(waiting) 상태의 응답에는 어떤 게임의 판도 담기지 않습니다.
    Room(String code, Instant expiresAt, GameType gameType) {
        this.code = code;
        this.expiresAt = expiresAt;
        this.gameType = gameType;
    }

    // 방을 만든 사람은 항상 members의 첫 번째입니다. 재대결로 돌 색이 바뀌어도 순서는 그대로입니다.
    boolean isHost(Member member) {
        return members.getFirst() == member;
    }

    // 두 사람 방에서 요청한 사람의 상대를 찾습니다. 상대가 없으면 null입니다.
    Member opponentOf(Member member) {
        return members
            .stream()
            .filter(other -> other != member)
            .findFirst()
            .orElse(null);
    }

    // 참가 순서대로 참가자 ID를 돌려줍니다.
    List<String> playerIds() {
        return members
            .stream()
            .map(member -> member.player().playerId())
            .toList();
    }

    // 첫 판(RoomLifecycle.start)과 재대결(RoomNextGame)이 같은 순서로 판을 시작합니다.
    // 판을 만든 뒤 바로 현재 시각까지 진행해 두 경우 모두 첫 응답에 시작 시각(카운트다운 등)이 담기게 하고,
    // 그 순간 연결이 끊긴 사람이 있으면 새 판을 처음부터 멈춰 둡니다.
    void beginMatch(RandomGenerator gameRandom, Instant now) {
        status = RoomStatus.PLAYING;
        // 참가 순서를 유지해 퐁의 첫 서브와 각 게임의 결과 표시 순서가 같게 합니다.
        match = gameType.createMatch(playerIds(), gameRandom, match);
        advance(now);
    }

    // 모든 게임의 연결·시간·종료 처리를 같은 경로로 진행합니다. 카드의 공개 대기도 서버가 처리합니다.
    // 판 내용이 바뀌었으면 true입니다. 판이 끝났으면 방도 finished로 바꿉니다.
    boolean advance(Instant now) {
        if (match == null || status != RoomStatus.PLAYING) {
            return false;
        }
        boolean changed = match.tick(now, presence.allConnected());
        if (match.finished()) {
            status = RoomStatus.FINISHED;
        }
        return changed;
    }

    // 대기실에서 참가자 한 명을 내보냅니다. 토큰도 함께 사라지므로 그 사람은 이 방에 다시 요청할 수 없습니다.
    // 자리가 비므로 초대 링크로 다른 사람이 다시 들어올 수 있습니다.
    void removeGuest(Member guest) {
        String playerId = guest.player().playerId();
        members.remove(guest);
        presence.remove(playerId);
        ready.setReady(playerId, false);
    }

    // 연결이 정상적으로 끝난 구독은 기억할 필요가 없으므로 목록에서 지웁니다.
    void forgetSubscription(String playerId, Runnable unsubscribe) {
        List<Runnable> owned = subscriptions.get(playerId);
        if (owned != null) {
            owned.remove(unsubscribe);
            if (owned.isEmpty()) {
                subscriptions.remove(playerId);
            }
        }
    }

    // 방에서 나간 참가자의 실시간 구독을 모두 해제합니다. 이후의 방 상태는 그 사람에게 전송되지 않습니다.
    // 연결 자체(소켓)는 다음 ping에서 인증 오류로 닫힙니다. 브라우저는 그 전에 받은 마지막 상태에서
    // 자신이 빠진 것을 보고 스스로 연결을 끝냅니다.
    void releaseSubscriptions(String playerId) {
        List<Runnable> owned = subscriptions.remove(playerId);
        if (owned != null) {
            owned.forEach(unsubscribe -> unsubscribe.run());
        }
    }
}
