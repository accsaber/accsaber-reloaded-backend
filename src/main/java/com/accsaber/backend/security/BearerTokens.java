package com.accsaber.backend.security;

import org.springframework.http.HttpHeaders;

import com.accsaber.backend.service.staff.JwtService;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class BearerTokens {

    private static final String ATTRIBUTE = BearerTokens.class.getName();
    private static final String PREFIX = "Bearer ";

    private BearerTokens() {
    }

    public static JwtService.VerifiedToken resolve(HttpServletRequest request, JwtService jwtService) {
        Object cached = request.getAttribute(ATTRIBUTE);
        if (cached != null) {
            return cached instanceof JwtService.VerifiedToken token ? token : null;
        }
        JwtService.VerifiedToken token = verify(request.getHeader(HttpHeaders.AUTHORIZATION), jwtService);
        request.setAttribute(ATTRIBUTE, token != null ? token : Boolean.FALSE);
        return token;
    }

    private static JwtService.VerifiedToken verify(String header, JwtService jwtService) {
        if (header == null || !header.startsWith(PREFIX)) {
            return null;
        }
        try {
            return jwtService.verify(header.substring(PREFIX.length()));
        } catch (JwtException e) {
            log.warn("Invalid JWT token: {}", e.getMessage());
            return null;
        }
    }
}
