package com.example.backend.room;

import com.example.backend.room.RoomDtos.Preview;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

// 초대번호(방 코드)만 아는 사람이 어떤 게임의 방인지 확인하는 공개 조회입니다.
// 홈 화면의 "초대번호로 방 입장"과 게임 종류가 없는 예전 초대 링크(/room/{code})가 사용합니다.
// 응답의 gameType으로 프런트엔드가 게임별 주소(/games/{gameType}/room/{code})로 이동합니다.
// 나머지 방 API는 모두 게임별 주소를 쓰는 RoomController에 있습니다.
@RestController
public class RoomInviteController {

    private final RoomService rooms;

    public RoomInviteController(RoomService rooms) {
        this.rooms = rooms;
    }

    // 게임별 미리보기(GET /api/games/{gameType}/rooms/{code})와 같은 공개 정보만 돌려줍니다. 토큰·판은 없습니다.
    @GetMapping("/api/rooms/{code}")
    public Preview lookup(@PathVariable String code, HttpServletResponse response) {
        // 대기 인원이 계속 바뀌므로 RoomController와 같이 캐시하지 않게 합니다.
        response.setHeader("Cache-Control", "no-store");
        return rooms.preview(code);
    }
}
