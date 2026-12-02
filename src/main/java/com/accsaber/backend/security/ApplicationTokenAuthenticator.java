package com.accsaber.backend.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.application.ApplicationRevocations;
import com.accsaber.backend.service.player.DuplicateUserService;
import com.accsaber.backend.service.staff.JwtService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class ApplicationTokenAuthenticator {

    @Qualifier("requestMappingHandlerMapping")
    private final HandlerMapping handlerMapping;
    private final ApplicationRevocations revocations;
    private final UserRepository userRepository;
    private final DuplicateUserService duplicateUserService;

    public Authentication authenticate(JwtService.VerifiedToken token, HttpServletRequest request,
            HttpServletResponse response) {
        ApplicationScope required = requiredScope(request);
        if (required == null) {
            return null;
        }
        Long userId = token.subject() == null ? null : duplicateUserService.resolvePrimaryUserId(token.playerId());
        if (revocations.isRevoked(token.applicationId(), userId, token.issuedAt())) {
            return null;
        }
        if (!ApplicationScope.parse(token.scope()).contains(required)) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE,
                    "Bearer error=\"insufficient_scope\", scope=\"" + required.wire() + "\"");
            return null;
        }
        if (userId == null) {
            return new ApplicationAuthentication(token.applicationId());
        }
        return userRepository.findByIdAndActiveTrue(userId)
                .map(user -> PlayerUserDetails.forApplication(user, token.applicationId()))
                .<Authentication>map(player -> new UsernamePasswordAuthenticationToken(player, null,
                        player.getAuthorities()))
                .orElse(null);
    }

    private ApplicationScope requiredScope(HttpServletRequest request) {
        try {
            if (!ServletRequestPathUtils.hasParsedRequestPath(request)) {
                ServletRequestPathUtils.parseAndCache(request);
            }
            HandlerExecutionChain chain = handlerMapping.getHandler(request);
            if (chain == null || !(chain.getHandler() instanceof HandlerMethod method)) {
                return null;
            }
            RequiresScope annotation = method.getMethodAnnotation(RequiresScope.class);
            return annotation == null ? null : annotation.value();
        } catch (Exception e) {
            return null;
        }
    }
}
