package com.example.backend.pong;

import com.example.backend.room.RoomService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 두더지/벨과 같은 방 서비스 잠금으로 입력과 프레임 계산을 순서대로 처리합니다.
@Component
public class PongTicker {

    private final RoomService rooms;

    public PongTicker(RoomService rooms) {
        this.rooms = rooms;
    }

    @Scheduled(fixedDelay = 20)
    public void tick() {
        rooms.tickPongRooms();
    }
}
