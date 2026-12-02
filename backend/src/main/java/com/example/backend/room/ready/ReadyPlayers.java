package com.example.backend.room.ready;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 대기실에서 "준비"를 누른 참가자만 관리합니다. 방장은 준비 대신 "시작"을 누르므로 이 목록에 들어가지 않습니다.
 * 인증·방 상태 검사와 동시 요청 잠금은 RoomService가 담당합니다.
 */
public final class ReadyPlayers {

    // 닉네임이 같아도 참가자를 구분할 수 있도록 playerId를 저장합니다. 입력 순서를 유지해 응답이 흔들리지 않게 합니다.
    private final Set<String> readyPlayerIds = new LinkedHashSet<>();

    // 토글이 아닌 원하는 상태를 받습니다. 같은 요청이 다시 와도 준비 상태가 반대로 바뀌지 않습니다.
    // 실제로 바뀌었을 때만 true를 돌려줘 호출자가 불필요한 알림을 보내지 않게 합니다.
    public boolean setReady(String playerId, boolean ready) {
        return ready ? readyPlayerIds.add(playerId) : readyPlayerIds.remove(playerId);
    }

    // 방장을 뺀 나머지 참가자가 모두 준비했는지 확인합니다. 방장 혼자인 방은 준비할 사람이 없으므로 false입니다.
    public boolean everyoneReady(List<String> guestPlayerIds) {
        return !guestPlayerIds.isEmpty() && readyPlayerIds.containsAll(guestPlayerIds);
    }

    // 수정할 수 없는 복사본만 노출해 응답을 통해 내부 목록을 바꾸지 못하게 합니다.
    public List<String> snapshot() {
        return List.copyOf(readyPlayerIds);
    }

    // 게임 시작 또는 방 종료 시 대기실의 준비 상태가 남지 않도록 비웁니다.
    public void clear() {
        readyPlayerIds.clear();
    }
}
