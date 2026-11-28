package com.example.backend.bell;

import com.example.backend.room.RoomService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 아무도 종을 누르지 않아도 서버가 마감 시각에 결과를 확정합니다.
@Component
public class BellTicker {

    private final RoomService rooms;

    public BellTicker(RoomService rooms) {
        this.rooms = rooms;
    }

    @Scheduled(fixedDelay = 80)
    public void tick() {
        rooms.tickBellRooms();
    }
}
