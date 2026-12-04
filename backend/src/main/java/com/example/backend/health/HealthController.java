package com.example.backend.health;

import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// 서버가 깨어 있는지 확인하는 가벼운 공개 조회입니다.
// 무료 배포 환경은 오래 쓰지 않으면 서버를 재우므로, 프런트엔드가 홈·게임 로비에 들어올 때
// 이 주소를 먼저 호출해 방 만들기 전에 서버가 미리 깨어나도록 합니다.
// 방 상태나 저장소를 건드리지 않아 언제 호출해도 부담이 없습니다.
@RestController
public class HealthController {

    @GetMapping("/api/health")
    public Map<String, String> health(HttpServletResponse response) {
        // 중간 프록시나 브라우저가 예전 응답을 돌려주면 서버를 깨우지 못하므로 캐시를 막습니다.
        response.setHeader("Cache-Control", "no-store");
        return Map.of("status", "UP");
    }
}
