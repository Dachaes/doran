package com.example.backend.game;

import java.time.Instant;

/** 한 판의 공통 수명입니다. 방 인증·잠금·알림은 RoomService가, 규칙과 상태는 각 게임이 맡습니다. */
public interface GameMatch<S> {
    // 경과 시간과 연결 상태를 반영합니다. 시간에 따른 처리가 없는 게임은 기본 구현을 씁니다.
    default boolean tick(Instant now, boolean connected) {
        return false;
    }

    // 규칙에 따라 정상 종료됐거나 기권으로 끝났는지를 반환합니다. 방 만료나 퇴장은 별도의 방 상태입니다.
    boolean finished();

    // 참가자 한 명이 기권해 판을 바로 끝냅니다. 기권하지 않은 상대가 승자입니다.
    // 턴제 판 게임은 돌 색(loserColor)으로, 나머지 게임은 참가자 ID(loserPlayerId)로 기권한 사람을 찾습니다.
    // 진행 중인 판에서만 호출됩니다. 진행 여부와 판 번호 확인은 room/RoomNextGame.forfeit이 먼저 합니다.
    void forfeit(String loserPlayerId, String loserColor);

    // 외부에서 내부 상태를 바꾸지 못하도록 각 구현이 독립된 읽기용 상태를 반환합니다.
    S snapshot();
}
