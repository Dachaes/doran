package com.example.backend.room;

import com.example.backend.room.RoomDtos.Admission;
import com.example.backend.room.RoomDtos.ReadyRequest;
import com.example.backend.room.RoomDtos.RoomView;

/**
 * 여러 테스트가 공유하는 방 준비 도우미입니다.
 * 두 번째 참가자가 입장해도 대기실에 머무르므로, 게임 규칙을 검사하는 테스트는
 * 입장 → 참가자 준비 → 방장 시작 순서를 거쳐 첫 판을 만듭니다.
 */
public final class RoomTestSupport {

    private RoomTestSupport() {}

    // 반환하는 Admission의 room은 시작 직후 상태입니다. 입장 시점의 대기실 상태가 아닙니다.
    public static Admission joinAndStart(RoomService rooms, Admission host, String nickname) {
        String code = host.room().code();
        String gameType = host.room().gameType();
        Admission guest = rooms.join(code, gameType, nickname);
        rooms.ready(code, gameType, guest.token(), new ReadyRequest(true));
        RoomView started = rooms.start(code, gameType, host.token());
        return new Admission(started, guest.playerId(), guest.token());
    }
}
