package com.example.backend.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

// 서버를 띄우지 않고 가짜 요청 객체로 사용자 IP를 고르는 규칙만 확인합니다.
class ClientIpResolverTests {

    private final ClientIpResolver resolver = new ClientIpResolver("CF-Connecting-IP");

    @Test
    void usesTheConfiguredHeaderBeforeTheProxyAddress() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.5");
        request.addHeader("CF-Connecting-IP", " 2001:db8::1 ");
        assertEquals("2001:db8::1", resolver.resolve(request));
    }

    @Test
    void fallsBackToTheConnectionAddressWhenTheHeaderIsMissingOrMalformed() {
        var missing = new MockHttpServletRequest();
        missing.setRemoteAddr("127.0.0.1");
        assertEquals("127.0.0.1", resolver.resolve(missing));

        // IP에 쓰이지 않는 문자나 지나치게 긴 값은 믿지 않습니다.
        for (String value : new String[] { "", "not-an-ip", "1.2.3.4, 5.6.7.8", "1".repeat(100) }) {
            var malformed = new MockHttpServletRequest();
            malformed.setRemoteAddr("127.0.0.1");
            malformed.addHeader("CF-Connecting-IP", value);
            assertEquals("127.0.0.1", resolver.resolve(malformed));
        }
    }

    @Test
    void emptySettingIgnoresHeadersSoDirectlyExposedServersCannotBeSpoofed() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.9");
        request.addHeader("CF-Connecting-IP", "203.0.113.1");
        assertEquals("192.0.2.9", new ClientIpResolver(" ").resolve(request));
    }
}
