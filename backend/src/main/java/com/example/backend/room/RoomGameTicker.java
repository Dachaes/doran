package com.example.backend.room;

import com.example.backend.game.GameType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 스케줄링은 방 계층이 담당해 각 게임의 규칙 모델이 Spring이나 RoomService에 의존하지 않게 합니다.
@Component
public class RoomGameTicker {

    private final RoomService rooms;

    public RoomGameTicker(RoomService rooms) {
        this.rooms = rooms;
    }

    // 두더지 등장, 종 마감, 카드 공개 대기는 80ms 주기로 확인합니다.
    @Scheduled(fixedDelay = 80)
    public void tickTimedGames() {
        rooms.tickRooms(GameType.MOLE);
        rooms.tickRooms(GameType.BELL);
        rooms.tickRooms(GameType.MEMORY);
        // 케이크 쌓기는 판이 시작된 뒤 첫 층의 출발 시각을 정할 때만 상태가 바뀝니다.
        rooms.tickRooms(GameType.CAKE_STACK);
    }

    // 퐁은 부드러운 움직임을 위해 더 짧은 주기로 진행하되 같은 서비스 잠금을 사용합니다.
    @Scheduled(fixedDelay = 20)
    public void tickPong() {
        rooms.tickRooms(GameType.PONG);
    }

    // 뱀은 150ms마다 한 칸 전진합니다. 25ms마다 확인해 전진 간격이 최대 25ms 안에서만 흔들리게 합니다.
    // 상태는 전진·카운트다운 초 변경·일시정지 때만 바뀌므로 확인이 잦아도 방송 횟수는 늘지 않습니다.
    @Scheduled(fixedDelay = 25)
    public void tickSnake() {
        rooms.tickRooms(GameType.SNAKE);
    }
}
