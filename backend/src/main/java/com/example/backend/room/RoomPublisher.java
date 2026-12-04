package com.example.backend.room;

import com.example.backend.bell.BellMatch;
import com.example.backend.connectfour.ConnectFourMatch;
import com.example.backend.jumpup.JumpUpMatch;
import com.example.backend.memory.MemoryMatch;
import com.example.backend.mole.MoleMatch;
import com.example.backend.omok.OmokMatch;
import com.example.backend.othello.OthelloMatch;
import com.example.backend.pong.PongMatch;
import com.example.backend.room.RoomDtos.Preview;
import com.example.backend.room.RoomDtos.RoomView;
import com.example.backend.room.realtime.RoomUpdates;
import com.example.backend.snake.SnakeMatch;
import com.example.backend.stacktower.StackTowerMatch;
import java.time.Clock;
import java.util.function.Consumer;

/**
 * 방의 외부용 응답(RoomView·Preview)을 만들고, 바뀐 방 상태를 구독 중인 기기에 알립니다.
 * 응답에는 참가 토큰을 담지 않고, 게임 상태는 복사본(snapshot)만 담습니다.
 * RoomService의 잠금 안에서만 부릅니다. RoomUpdates는 기기별 전송 대기열에 넣기만 하므로 잠금 안에서 네트워크를 기다리지 않습니다.
 */
final class RoomPublisher {

    private final Clock clock;
    private final RoomUpdates updates;

    RoomPublisher(Clock clock, RoomUpdates updates) {
        this.clock = clock;
        this.updates = updates;
    }

    // 방 코드별로 상태 알림을 받을 함수를 등록하고, 등록을 해제하는 함수를 돌려줍니다.
    Runnable subscribe(String code, Consumer<RoomView> listener) {
        return updates.subscribe(code, listener);
    }

    // 버전 증가와 알림을 묶고 같은 스냅샷을 응답에도 사용합니다.
    // 판·방 상태가 바뀐 변경이므로, 이 버전보다 앞선 화면에서 보낸 입력은 늦은 입력이 됩니다.
    RoomView publishChange(Room room) {
        room.revision++;
        room.gameRevision = room.revision;
        RoomView updated = view(room);
        updates.publish(updated);
        return updated;
    }

    // 바뀐 것이 있을 때만 버전을 올려 알립니다. 바뀐 것이 없으면 버전을 그대로 두고 현재 상태만 돌려줍니다.
    // 예: 같은 준비 상태를 다시 보낸 경우, 퐁 패들 목표만 바꾸고 판은 아직 진행되지 않은 경우
    RoomView publishIfChanged(Room room, boolean changed) {
        return changed ? publishChange(room) : view(room);
    }

    // 접속·끊김을 알립니다. 화면이 접속 표시를 갱신하도록 revision은 올리지만, 판이 그대로라면 gameRevision은 두어
    // 그 사이에 보낸 착수·카드 선택·점프가 STALE_ROOM으로 거절되지 않게 합니다.
    // gameChanged는 같은 순간 판도 바뀌었는지(Room.advance 결과)입니다. 예: 퐁·뱀 대결의 일시정지, 두더지의 카운트다운 시작
    void publishPresence(Room room, boolean gameChanged) {
        if (gameChanged) {
            publishChange(room);
            return;
        }
        room.revision++;
        updates.publish(view(room));
    }

    // 서버 내부 Member의 토큰을 제거하고 보드를 복사해 외부용 응답을 만듭니다.
    // 반환된 배열을 호출자가 수정하더라도 실제 서버 보드가 변하면 안 됩니다.
    // 상태·종료 이유·게임 종류는 enum을 프런트엔드와 약속한 문자열(id)로 바꿔 내보냅니다.
    RoomView view(Room room) {
        // stream().map(...).toList()는 각 Member에서 공개 Player만 꺼내 새 목록으로 만듭니다.
        return new RoomView(
            room.code,
            room.status.id(),
            room.members
                .stream()
                .map(member -> member.player())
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

    // 초대받은 사람은 아직 토큰이 없으므로 방장 이름/정원 등 공개 정보만 제공합니다.
    static Preview preview(Room room) {
        return new Preview(
            room.code,
            room.status.id(),
            room.members.getFirst().player().nickname(),
            room.members.size(),
            room.expiresAt,
            room.gameType.id()
        );
    }
}
