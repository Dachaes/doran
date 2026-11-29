package com.example.backend.game;

import java.time.Instant;

/** 한 판의 공통 수명입니다. 방 인증·잠금·알림은 RoomService가, 규칙과 상태는 각 게임이 맡습니다. */
public interface GameMatch<S> {
    // 실시간 게임은 경과 시간과 연결 상태를 반영합니다. 턴제 게임은 입력이 있을 때만 바뀝니다.
    default boolean tick(Instant now, boolean connected) {
        return false;
    }

    // 규칙에 따라 정상 종료됐는지를 반환합니다. 방 만료나 퇴장은 별도의 방 상태입니다.
    boolean finished();

    // 외부에서 내부 상태를 바꾸지 못하도록 각 구현이 독립된 읽기용 상태를 반환합니다.
    S snapshot();
}
