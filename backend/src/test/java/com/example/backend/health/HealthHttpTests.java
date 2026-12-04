package com.example.backend.health;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.json.JsonMapper;

// 실제 서버를 띄워 프런트엔드가 부르는 주소 그대로 상태 확인이 동작하는지 검증합니다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HealthHttpTests {

    @LocalServerPort
    int port;

    @Autowired
    JsonMapper json;

    @Test
    // 인증 없이 200과 UP 상태를 돌려주고, 캐시된 응답이 쓰이지 않도록 no-store를 붙입니다.
    void healthReturnsUpWithoutCaching() throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/health"))
            .GET()
            .build();
        var response = HttpClient.newHttpClient().send(
            request,
            HttpResponse.BodyHandlers.ofString()
        );

        assertEquals(200, response.statusCode());
        assertEquals("UP", json.readTree(response.body()).get("status").asString());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(null));
    }
}
