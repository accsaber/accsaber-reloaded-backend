package com.accsaber.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.Base64;
import java.util.EnumSet;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.HandlerExceptionResolver;

import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.service.staff.JwtService;

class RateLimitFilterTest {

    private static final JwtService JWT = new JwtService(Base64.getEncoder().encodeToString(new byte[32]), 3600L,
            3600L, 3600L);

    private final RateLimitFilter filter = new RateLimitFilter(JWT, 400, "",
            "127.0.0.0/8,172.16.0.0/12,173.245.48.0/20,2606:4700::/32", mock(HandlerExceptionResolver.class));

    @Test
    void cloudflareHeaderIsHonouredFromACloudflareEdge() {
        assertThat(filter.resolveClientIp(request("173.245.48.10", "203.0.113.7"))).isEqualTo("203.0.113.7");
        assertThat(filter.resolveClientIp(request("2606:4700:0:0:0:0:0:1", "203.0.113.7"))).isEqualTo("203.0.113.7");
    }

    @Test
    void cloudflareHeaderIsHonouredFromTheDockerNetwork() {
        assertThat(filter.resolveClientIp(request("172.18.0.5", "203.0.113.7"))).isEqualTo("203.0.113.7");
    }

    @Test
    void cloudflareHeaderIsIgnoredFromAnUntrustedClient() {
        assertThat(filter.resolveClientIp(request("198.51.100.20", "203.0.113.7"))).isEqualTo("198.51.100.20");
    }

    @Test
    void aHostnameRemoteAddressIsNeverTrusted() {
        assertThat(filter.resolveClientIp(request("evil.example", "203.0.113.7"))).isEqualTo("evil.example");
    }

    @Test
    void withoutTheHeaderTheRemoteAddressIsUsed() {
        assertThat(filter.resolveClientIp(request("173.245.48.10", null))).isEqualTo("173.245.48.10");
    }

    @Test
    void anApplicationActingAsItselfIsCountedPerApplicationAndAPlayerTokenPerAddress() {
        UUID application = UUID.randomUUID();
        MockHttpServletRequest asItself = request("198.51.100.20", null);
        asItself.addHeader("Authorization", "Bearer " + JWT.generateApplicationAccessToken(null, application,
                EnumSet.of(ApplicationScope.SUPPORTERS_MANAGE)));
        MockHttpServletRequest forAPlayer = request("198.51.100.20", null);
        forAPlayer.addHeader("Authorization", "Bearer " + JWT.generateApplicationAccessToken(7L, application,
                EnumSet.of(ApplicationScope.IDENTIFY)));
        MockHttpServletRequest forged = request("198.51.100.20", null);
        forged.addHeader("Authorization", "Bearer not-a-token");

        assertThat(filter.bucketKey(asItself)).isEqualTo("app:" + application);
        assertThat(filter.bucketKey(forAPlayer)).isEqualTo("198.51.100.20");
        assertThat(filter.bucketKey(forged)).isEqualTo("198.51.100.20");
    }

    private static MockHttpServletRequest request(String remoteAddr, String cfConnectingIp) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/maps");
        request.setRemoteAddr(remoteAddr);
        if (cfConnectingIp != null) {
            request.addHeader("CF-Connecting-IP", cfConnectingIp);
        }
        return request;
    }
}
