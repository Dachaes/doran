package com.example.backend.room;

import com.example.backend.game.GameType;
import org.springframework.http.HttpStatus;

/**
 * 여러 방 처리 클래스가 같은 오류 코드로 거절하도록 모아 둔 공통 검사입니다.
 * 상태를 바꾸지 않고 검사만 하므로 모두 static입니다. 한 클래스에서만 쓰는 검사는 그 클래스 안에 둡니다.
 * 검사에 실패하면 RoomException을 던지고, HTTP 응답으로 바꾸는 일은 RoomErrorHandler가 합니다.
 */
final class RoomChecks {

    private RoomChecks() {}

    // 예외 생성 형식을 통일합니다.
    static RoomException error(HttpStatus status, String code, String message) {
        return new RoomException(status, code, message);
    }

    // URL·요청의 게임 이름을 GameType으로 바꿉니다. 지원 게임 목록은 GameType 한곳에서 관리해
    // 방 생성과 조회의 검사 기준이 달라지지 않게 합니다. 모르는 이름은 400 오류로 알립니다.
    static GameType gameTypeOf(String gameType) {
        try {
            return GameType.fromId(gameType);
        } catch (IllegalArgumentException exception) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_GAME", "지원하지 않는 게임입니다.");
        }
    }

    // 화면이 본 판 번호가 현재 판과 같은지 확인합니다. 재대결 직전 화면에서 늦게 도착한 입력을 거절합니다.
    static void requireCurrentGame(Room room, int gameNumber) {
        if (gameNumber != room.gameNumber) {
            throw error(HttpStatus.CONFLICT, "STALE_GAME", "이미 다음 게임으로 바뀌었습니다.");
        }
    }

    // 진행 중인 판에서만 입력을 받습니다. 안내 문구는 게임마다 다르게 넘깁니다.
    static void requirePlaying(Room room, String message) {
        if (room.status != RoomStatus.PLAYING) {
            throw error(HttpStatus.CONFLICT, "NOT_PLAYING", message);
        }
    }

    // 연결이 끊긴 상대가 불리해지지 않도록 두 참가자 모두 연결된 경우에만 입력을 허용합니다.
    static void requireConnected(Room room) {
        if (!room.presence.allConnected()) {
            throw error(
                HttpStatus.CONFLICT,
                "PLAYER_DISCONNECTED",
                "참가자가 다시 연결될 때까지 게임을 잠시 멈췄어요."
            );
        }
    }
}
