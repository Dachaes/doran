package com.example.backend.room.ready;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * "준비"나 "동의"를 누른 참가자 목록입니다. 한 방에서 두 가지 용도로 씁니다.
 * - 대기실 준비: 방장을 뺀 참가자가 "준비"를 누릅니다. 방장은 준비 대신 "시작"을 누릅니다.
 * - 재대결 동의: 끝난 판에서 두 참가자가 모두 동의하면 다음 판을 시작합니다.
 * 인증과 동시 요청 잠금은 RoomService가, 방 상태 검사는 RoomLifecycle(준비)·RoomNextGame(재대결)이 담당합니다.
 */
public final class ReadyPlayers {

    // 닉네임이 같거나 돌 색상이 바뀌어도 참가자를 구분할 수 있도록 playerId를 저장합니다.
    // 입력 순서를 유지해 응답의 목록 순서가 흔들리지 않게 합니다.
    private final Set<String> readyPlayerIds = new LinkedHashSet<>();

    // 토글이 아닌 원하는 상태를 받습니다. 같은 요청이 다시 와도 상태가 반대로 바뀌지 않습니다.
    // 실제로 바뀌었을 때만 true를 돌려줘 호출자가 불필요한 알림을 보내지 않게 합니다.
    public boolean setReady(String playerId, boolean ready) {
        return ready ? readyPlayerIds.add(playerId) : readyPlayerIds.remove(playerId);
    }

    // 주어진 참가자가 모두 준비했는지 확인합니다. 확인할 사람이 없으면(빈 목록) false입니다.
    // 예: 방장 혼자인 대기실은 준비할 참가자가 없으므로 시작할 수 없습니다.
    public boolean everyoneReady(List<String> playerIds) {
        return !playerIds.isEmpty() && readyPlayerIds.containsAll(playerIds);
    }

    // 수정할 수 없는 복사본만 노출해 응답을 통해 내부 목록을 바꾸지 못하게 합니다.
    public List<String> snapshot() {
        return List.copyOf(readyPlayerIds);
    }

    // 게임 시작·다음 판 시작·방 종료 시 이전 상태가 남지 않도록 비웁니다.
    public void clear() {
        readyPlayerIds.clear();
    }
}
