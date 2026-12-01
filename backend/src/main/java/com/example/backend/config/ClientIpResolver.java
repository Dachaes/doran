package com.example.backend.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 요청을 보낸 사용자의 IP를 찾습니다. IP별 방 생성 제한에 사용합니다.
 *
 * 배포 서버(Render)는 사용자와 앱 사이에 Cloudflare와 Render 프록시를 둡니다.
 * 그래서 앱이 직접 보는 접속 주소(getRemoteAddr)는 사용자 IP가 아니라 프록시 IP이고,
 * 이 값만 쓰면 모든 사용자가 같은 IP로 묶여 50개 제한을 함께 쓰게 됩니다.
 * Cloudflare는 실제 사용자 IP를 CF-Connecting-IP 헤더에 넣으므로 설정된 헤더를 먼저 읽습니다.
 *
 * X-Forwarded-For는 사용자가 보낸 값 뒤에 프록시가 덧붙이는 방식이라 앞부분을 꾸밀 수 있어 사용하지 않습니다.
 * 헤더가 없거나(로컬 개발) 형식이 이상하면 접속 주소로 대신합니다.
 */
@Component
public class ClientIpResolver {

    // IPv4(예: 203.0.113.7)와 IPv6(예: 2001:db8::1)에 쓰이는 문자만 허용합니다.
    // 아주 긴 문자열이나 다른 문자가 들어오면 헤더를 믿지 않고 접속 주소를 씁니다.
    private static final String IP_PATTERN = "[0-9A-Fa-f:.]{2,45}";

    private final String header;

    // 설정이 빈 값이면 헤더를 읽지 않습니다. 프록시 없이 직접 공개하는 서버는 빈 값으로 두어야 합니다.
    public ClientIpResolver(@Value("${app.client-ip-header:CF-Connecting-IP}") String header) {
        this.header = header.strip();
    }

    public String resolve(HttpServletRequest request) {
        if (!header.isEmpty()) {
            String value = request.getHeader(header);
            if (value != null && value.strip().matches(IP_PATTERN)) {
                return value.strip();
            }
        }
        return request.getRemoteAddr();
    }
}
