package com.example.backend.room;

// 방의 진행 단계입니다. 문자열 대신 enum을 써서 "playng" 같은 오타를 컴파일러가 잡게 합니다.
// 응답(RoomView·Preview)에는 프런트엔드와 약속한 id 문자열로 내보냅니다. 예: PLAYING → "playing"
// 흐름: 대기실(WAITING) → 진행(PLAYING) → 정상 종료(FINISHED) → 재대결 시 다시 PLAYING
// 퇴장·복귀 기한 초과·만료가 생기면 어느 단계에서든 닫힘(CLOSED)으로 바뀝니다.
enum RoomStatus {
    WAITING("waiting"),
    PLAYING("playing"),
    FINISHED("finished"),
    CLOSED("closed");

    private final String id;

    RoomStatus(String id) {
        this.id = id;
    }

    String id() {
        return id;
    }
}
