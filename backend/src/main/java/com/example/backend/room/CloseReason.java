package com.example.backend.room;

// 방이 닫힌(CLOSED) 이유입니다. 응답(RoomView.closeReason)에는 id 문자열로 내보냅니다.
// message는 닫힌 방에 입장·입력을 시도했을 때 ROOM_CLOSED 오류로 보여 주는 안내입니다.
enum CloseReason {
    // 게임 시작 후 참가자 한 명이 나간 경우입니다.
    LEFT("left", "참가자가 나가서 종료된 방입니다."),
    // 대기실에서 방장이 나간 경우입니다.
    HOST_LEFT("host_left", "방장이 나가서 종료된 방입니다."),
    // 연결이 끊긴 참가자가 복귀 기한 안에 돌아오지 않은 경우입니다.
    RECONNECT_TIMEOUT("reconnect_timeout", "재접속 대기 시간이 지나 종료된 방입니다."),
    // 방의 유효 시간(6시간)이 지난 경우입니다. 만료된 방은 닫는 즉시 저장소에서도 지웁니다.
    EXPIRED("expired", "방의 유효 시간이 지났습니다. 새 방을 만들어 주세요.");

    private final String id;
    private final String message;

    CloseReason(String id, String message) {
        this.id = id;
        this.message = message;
    }

    String id() {
        return id;
    }

    String message() {
        return message;
    }
}
