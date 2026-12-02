package com.accsaber.backend.service.application;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.application.AuthorizationRequest;
import com.accsaber.backend.model.dto.response.application.AuthorizedApplicationResponse;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.repository.application.ApplicationGrantRepository;
import com.accsaber.backend.repository.application.ApplicationRepository;

import com.accsaber.backend.service.webhook.WebhookSubscriptions;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ApplicationAuthorizationService {

    private final ApplicationRepository applicationRepository;
    private final ApplicationGrantRepository grantRepository;
    private final AuthorizationCodes codes;
    private final ApplicationRevocations revocations;
    private final WebhookSubscriptions webhooks;
    private final ApplicationMapper mapper;

    @Transactional(readOnly = true)
    public String authorize(Long userId, AuthorizationRequest request) {
        if (request.scopes().stream().anyMatch(ApplicationScope::applicationOnly)) {
            throw new ValidationException("scopes", "A player cannot grant one of these scopes");
        }
        Application application = applicationRepository.requireActive(request.applicationId());
        if (!application.getRedirectUris().contains(request.redirectUri())) {
            throw new ValidationException("redirectUri", "This redirect URI is not registered for the application");
        }
        return codes.issue(new AuthorizationCodes.Pending(application.getId(), userId, request.scopes(),
                request.redirectUri(), request.codeChallenge()));
    }

    @Transactional(readOnly = true)
    public List<AuthorizedApplicationResponse> findAuthorized(Long userId) {
        return grantRepository.findAuthorized(userId).stream().map(mapper::toAuthorized).toList();
    }

    @Transactional
    public void revoke(Long userId, UUID applicationId) {
        if (grantRepository.deleteGrant(applicationId, userId) == 0) {
            throw new ResourceNotFoundException("Application", applicationId);
        }
        revocations.revoke(applicationId, userId);
        webhooks.invalidate();
    }
}
